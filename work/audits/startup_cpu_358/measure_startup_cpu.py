#!/usr/bin/env python3
import argparse, json, os, re, shutil, subprocess, time
from pathlib import Path

STAGES=[
 ('modlauncher_start','ModLauncher running:'),
 ('launch_target',"Launching target 'forgeserverdev'"),
 ('mixin_extras','Initializing MixinExtras'),
 ('commands','[minecraft/Commands]'),
 ('modloading','NeoForge mod loading'),
 ('resources','VanillaPackResourcesBuilder'),
 ('world_data','world data'),
 ('recipes','RecipeManager'),
 ('content','[UnderstoryContent] loaded'),
 ('server_start','Starting minecraft server version'),
 ('prepare_level','Preparing level'),
 ('prepare_region','Preparing start region'),
 ('done','Done ('),
 ('verification_first','[VS-'),
 ('verification_end','verification end'),
]

p=argparse.ArgumentParser()
p.add_argument('--verify', default='vs15')
p.add_argument('--run-dir', required=True)
p.add_argument('--out', required=True)
p.add_argument('--log', required=True)
p.add_argument('--port', type=int, default=25680)
p.add_argument('--seed', default='3147572265840194426')
p.add_argument('--world-template')
p.add_argument('--jfr')
p.add_argument('--timeout', type=float, default=180)
p.add_argument('--extra-properties', default='')
a=p.parse_args()
run_dir=Path(a.run_dir)
shutil.rmtree(run_dir, ignore_errors=True)
run_dir.mkdir(parents=True)
(run_dir/'server.properties').write_text(f'level-seed={a.seed}\nserver-port={a.port}\n' + (a.extra_properties + '\n' if a.extra_properties else ''))
if a.world_template:
    shutil.copytree(a.world_template, run_dir/'world', symlinks=True)
log_path=Path(a.log)
log_path.write_text('')
clk=os.sysconf(os.sysconf_names['SC_CLK_TCK'])
env=os.environ.copy()
env['VERIFY']=a.verify
base_opts=env.get('JAVA_TOOL_OPTIONS','')
parts=['-Dunderstory.verificationHalt=false']
if a.jfr:
    parts.append('-XX:StartFlightRecording=name=startup,settings=profile')
if base_opts:
    parts.append(base_opts)
env['JAVA_TOOL_OPTIONS']=' '.join(parts)
start=time.monotonic()
proc=subprocess.Popen(['scripts/run-server-direct.sh', str(run_dir)], stdout=log_path.open('ab'), stderr=subprocess.STDOUT, env=env, cwd='/home/ubuntu/repos/the-understory')
pid=proc.pid
thread_cpu={}
last={}
cumulative_ticks=0
stage_marks={}
seen_text=''

def read_tasks():
    global cumulative_ticks
    for task in Path(f'/proc/{pid}/task').glob('*'):
        try:
            stat=(task/'stat').read_text()
            rest=stat[stat.rfind(')')+2:].split()
            ticks=int(rest[11])+int(rest[12])
            name=(task/'comm').read_text().strip()
        except Exception:
            continue
        tid=int(task.name)
        prev=last.get(tid)
        if prev:
            dt=ticks-prev[0]
            if dt > 0:
                cumulative_ticks += dt
                # comm is truncated at 15 chars, but stable enough for aggregation.
                thread_cpu[name]=thread_cpu.get(name,0)+dt
        last[tid]=(ticks,name)

def scan_stages(final=False):
    global seen_text
    try:
        seen_text=log_path.read_text(errors='replace')
    except Exception:
        return False
    now=time.monotonic()-start
    for name,needle in STAGES:
        if name not in stage_marks and needle in seen_text:
            stage_marks[name]={'wall_seconds':round(now,3),'cpu_seconds':round(cumulative_ticks/clk,2)}
    return 'verification end' in seen_text

found=False
deadline=start+a.timeout
while proc.poll() is None:
    read_tasks()
    if scan_stages():
        found=True
        break
    if time.monotonic()>deadline: break
    time.sleep(0.05)
read_tasks()
scan_stages(final=True)
wall=time.monotonic()-start
if a.jfr and proc.poll() is None:
    subprocess.run(['jcmd',str(pid),'JFR.dump','name=startup','filename='+a.jfr], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
if proc.poll() is None:
    proc.terminate()
    try: proc.wait(timeout=0.4)
    except subprocess.TimeoutExpired:
        proc.kill(); proc.wait()
cpu_seconds=round(cumulative_ticks/clk,2)
ordered=[]
prev={'wall_seconds':0.0,'cpu_seconds':0.0}
for name,_ in STAGES:
    if name in stage_marks:
        cur=stage_marks[name]
        ordered.append({
            'stage':name,
            'wall_at':cur['wall_seconds'],
            'cpu_at':cur['cpu_seconds'],
            'wall_delta':round(cur['wall_seconds']-prev['wall_seconds'],3),
            'cpu_delta':round(cur['cpu_seconds']-prev['cpu_seconds'],2),
        })
        prev=cur
out={
 'verify':a.verify,'wall_seconds':round(wall,3),'cpu_seconds':cpu_seconds,
 'found_verification_end':found,'exit_status':proc.returncode,
 'stage_marks':ordered,
 'thread_cpu_seconds':{k:round(v/clk,2) for k,v in sorted(thread_cpu.items(), key=lambda kv:-kv[1])},
 'thread_cpu_total_seconds':round(sum(thread_cpu.values())/clk,2),
 'run_dir':str(run_dir),'log':str(log_path),'jfr':a.jfr,
 'world_template':a.world_template,
}
Path(a.out).write_text(json.dumps(out,ensure_ascii=False,indent=2,sort_keys=True)+'\n')
print(json.dumps(out,ensure_ascii=False,sort_keys=True))
