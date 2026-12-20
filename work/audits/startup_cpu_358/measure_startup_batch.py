#!/usr/bin/env python3
import argparse, concurrent.futures, json, os, subprocess, time
from pathlib import Path

p=argparse.ArgumentParser()
p.add_argument('--mode',required=True)
p.add_argument('--workers',type=int,default=2)
p.add_argument('--c1',action='store_true')
p.add_argument('--voidflat',action='store_true')
p.add_argument('--out',required=True)
a=p.parse_args()
props='generator-settings={"structure_overrides":[],"layers":[{"height":1,"block":"minecraft:bedrock"},{"height":2,"block":"minecraft:dirt"},{"height":1,"block":"minecraft:grass_block"}],"lakes":false,"features":false,"biome":"minecraft:plains"}\nlevel-type=minecraft\\:flat'
suites=['vs15','vs02','vs03','vs04','vs05']
def one(item):
    idx,verify=item
    port=25800+idx
    out=f'/tmp/batch-{a.mode}-{verify}.json'
    log=f'/tmp/batch-{a.mode}-{verify}.log'
    run=f'/tmp/batch-{a.mode}-{verify}-run'
    cmd=['/tmp/measure_startup_cpu2.py','--verify',verify,'--run-dir',run,'--out',out,'--log',log,'--port',str(port)]
    if a.voidflat:
        cmd += ['--extra-properties',props]
    env=os.environ.copy()
    if a.c1:
        env['JAVA_TOOL_OPTIONS']='-XX:TieredStopAtLevel=1 '+env.get('JAVA_TOOL_OPTIONS','')
    r=subprocess.run(cmd,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,env=env)
    try:
        j=json.load(open(out))
    except Exception:
        return {'verify':verify,'error':True,'returncode':r.returncode}
    j['returncode']=r.returncode
    import re
    try:
        matches=list(re.finditer(r'verification end:? pass=(\d+) fail=(\d+)',open(log,errors='replace').read()))
        if matches:
            j['pass_count']=int(matches[-1].group(1)); j['fail_count']=int(matches[-1].group(2))
    except Exception:
        pass
    return j
start=time.monotonic()
with concurrent.futures.ThreadPoolExecutor(max_workers=a.workers) as ex:
    results=list(ex.map(one,enumerate(suites)))
wall=time.monotonic()-start
summary={'mode':a.mode,'workers':a.workers,'wall_seconds':round(wall,3),'cpu_seconds':round(sum(x.get('cpu_seconds',0) for x in results),2),'all_found':all(x.get('found_verification_end') for x in results),'all_pass':all(x.get('fail_count')==0 for x in results),'results':results}
Path(a.out).write_text(json.dumps(summary,ensure_ascii=False,indent=2,sort_keys=True)+'\n')
print(json.dumps({k:v for k,v in summary.items() if k!='results'},sort_keys=True))
