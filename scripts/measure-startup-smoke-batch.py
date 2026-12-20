#!/usr/bin/env python3
"""startup smoke 5件を使い捨てserverで測り、workers batchのwall/CPU/fail数を比較する。

CPUは各java serverの/proc thread差分を50ms間隔で積算する。退出済みthreadの最終分を
取りこぼさないよう累積するが、最初のsample開始前の短い分は入らない。baselineとcandidateを
同じscript・同じworkersで測るための相対比較用であり、Gradle preflight時間は含めない。
"""
import argparse
import concurrent.futures
import json
import os
import re
import shutil
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CONTROLLED_FLAT = ROOT / 'work/verification/startup_smoke_controlled_flat.properties'
STAGES = [
    ('modlauncher_start', 'ModLauncher running:'),
    ('launch_target', "Launching target 'forgeserverdev'"),
    ('mixin_extras', 'Initializing MixinExtras'),
    ('commands', '[minecraft/Commands]'),
    ('modloading', 'NeoForge mod loading'),
    ('resources', 'VanillaPackResourcesBuilder'),
    ('world_data', 'world data'),
    ('recipes', 'RecipeManager'),
    ('content', '[UnderstoryContent] loaded'),
    ('server_start', 'Starting minecraft server version'),
    ('prepare_level', 'Preparing level'),
    ('prepare_region', 'Preparing start region'),
    ('done', 'Done ('),
    ('verification_first', '[VS-'),
    ('verification_end', 'verification end'),
]


def startup_suites():
    out = subprocess.check_output(
        ['bash', '-c', '. scripts/verification-sets.sh; printf "%s\\n" "${UNDERSTORY_STARTUP_SMOKE_VS[@]}"'],
        cwd=ROOT,
        text=True,
    )
    return [line.strip() for line in out.splitlines() if line.strip()]


def parse_args():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--world-profile', choices=['natural', 'controlled-flat'], default='natural')
    parser.add_argument('--jit-profile', choices=['default', 'c1'], default='default')
    parser.add_argument('--workers', type=int, default=2)
    parser.add_argument('--out-dir', required=True)
    parser.add_argument('--label', required=True)
    parser.add_argument('--seed', default='3147572265840194426')
    parser.add_argument('--port-base', type=int, default=25800)
    parser.add_argument('--timeout', type=float, default=180.0)
    parser.add_argument('--suites', default='')
    args = parser.parse_args()
    if args.workers < 1:
        parser.error('--workers は1以上で指定する')
    if not re.fullmatch(r'[A-Za-z0-9_.-]+', args.label):
        parser.error('--label は英数字・._-だけで指定する')
    return args


def read_flat_properties():
    lines = []
    for raw in CONTROLLED_FLAT.read_text().splitlines():
        line = raw.strip()
        if line and not line.startswith('#'):
            lines.append(line)
    return lines


def scan_pass_fail(log_path):
    try:
        matches = list(re.finditer(r'verification end:? pass=(\d+) fail=(\d+)', log_path.read_text(errors='replace')))
    except OSError:
        return {}
    if not matches:
        return {}
    return {'pass_count': int(matches[-1].group(1)), 'fail_count': int(matches[-1].group(2))}


def display_path(path):
    try:
        return str(path.relative_to(ROOT))
    except ValueError:
        return str(path)


def measure_suite(verify, index, args, out_dir, run_root):
    port = args.port_base + index
    run_dir = run_root / f'{args.label}-{verify}'
    log_path = run_root / f'{args.label}-{verify}.log'
    json_path = out_dir / f'{verify}.json'
    shutil.rmtree(run_dir, ignore_errors=True)
    run_dir.mkdir(parents=True)
    properties = [f'level-seed={args.seed}', f'server-port={port}']
    if args.world_profile == 'controlled-flat':
        properties.extend(read_flat_properties())
    (run_dir / 'server.properties').write_text('\n'.join(properties) + '\n')
    log_path.write_text('')

    env = os.environ.copy()
    env['VERIFY'] = verify
    parts = ['-Dunderstory.verificationHalt=false']
    if env.get('JAVA_TOOL_OPTIONS'):
        parts.append(env['JAVA_TOOL_OPTIONS'])
    if args.jit_profile == 'c1':
        parts.append('-XX:TieredStopAtLevel=1')
    env['JAVA_TOOL_OPTIONS'] = ' '.join(parts)

    clk = os.sysconf(os.sysconf_names['SC_CLK_TCK'])
    start = time.monotonic()
    with log_path.open('ab') as log_file:
        proc = subprocess.Popen(
            ['scripts/run-server-direct.sh', str(run_dir)],
            stdout=log_file,
            stderr=subprocess.STDOUT,
            env=env,
            cwd=ROOT,
        )
        pid = proc.pid
        last = {}
        thread_cpu = {}
        cumulative_ticks = 0
        stage_marks = {}

        def read_tasks():
            nonlocal cumulative_ticks
            for task in Path(f'/proc/{pid}/task').glob('*'):
                try:
                    stat = (task / 'stat').read_text()
                    rest = stat[stat.rfind(')') + 2:].split()
                    ticks = int(rest[11]) + int(rest[12])
                    name = (task / 'comm').read_text().strip()
                except Exception:
                    continue
                tid = int(task.name)
                prev = last.get(tid)
                if prev:
                    delta = ticks - prev[0]
                    if delta > 0:
                        cumulative_ticks += delta
                        thread_cpu[name] = thread_cpu.get(name, 0) + delta
                last[tid] = (ticks, name)

        def scan_stages():
            try:
                text = log_path.read_text(errors='replace')
            except OSError:
                return False
            now = time.monotonic() - start
            for name, needle in STAGES:
                if name not in stage_marks and needle in text:
                    stage_marks[name] = {
                        'wall_seconds': round(now, 3),
                        'cpu_seconds': round(cumulative_ticks / clk, 2),
                    }
            return 'verification end' in text

        found = False
        timed_out = False
        deadline = start + args.timeout
        while proc.poll() is None:
            read_tasks()
            if scan_stages():
                found = True
                break
            if time.monotonic() > deadline:
                timed_out = True
                break
            time.sleep(0.05)
        read_tasks()
        scan_stages()
        wall = time.monotonic() - start
        if proc.poll() is None:
            proc.terminate()
            try:
                proc.wait(timeout=0.5)
            except subprocess.TimeoutExpired:
                proc.kill()
                proc.wait()

    ordered = []
    prev = {'wall_seconds': 0.0, 'cpu_seconds': 0.0}
    for name, _ in STAGES:
        if name in stage_marks:
            cur = stage_marks[name]
            ordered.append({
                'stage': name,
                'wall_at': cur['wall_seconds'],
                'cpu_at': cur['cpu_seconds'],
                'wall_delta': round(cur['wall_seconds'] - prev['wall_seconds'], 3),
                'cpu_delta': round(cur['cpu_seconds'] - prev['cpu_seconds'], 2),
            })
            prev = cur

    result = {
        'verify': verify,
        'port': port,
        'wall_seconds': round(wall, 3),
        'cpu_seconds': round(cumulative_ticks / clk, 2),
        'found_verification_end': found,
        'timed_out': timed_out,
        'exit_status': proc.returncode,
        'stage_marks': ordered,
        'thread_cpu_seconds': {key: round(value / clk, 2) for key, value in sorted(thread_cpu.items(), key=lambda item: -item[1])},
        'thread_cpu_total_seconds': round(sum(thread_cpu.values()) / clk, 2),
        'run_dir': display_path(run_dir),
        'log': display_path(log_path),
    }
    result.update(scan_pass_fail(log_path))
    json_path.write_text(json.dumps(result, ensure_ascii=False, indent=2, sort_keys=True) + '\n')
    return result


def main():
    args = parse_args()
    suites = startup_suites()
    if args.suites:
        selected = [part.strip() for part in args.suites.split(',') if part.strip()]
        unknown = [part for part in selected if part not in suites]
        if unknown:
            print(f'未登録のstartup smoke suite: {unknown}', file=sys.stderr)
            return 2
        suites = selected
    if args.world_profile == 'controlled-flat' and not CONTROLLED_FLAT.is_file():
        print(f'controlled-flat propertiesがありません: {CONTROLLED_FLAT}', file=sys.stderr)
        return 2

    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    run_root = ROOT / 'mod/run-startup-measurement'
    run_root.mkdir(parents=True, exist_ok=True)

    subprocess.run(['scripts/gradle-run.sh', 'writeServerDirectLaunch'], cwd=ROOT, check=True)

    started = time.monotonic()
    def measure_suite_safe(item):
        index, verify = item
        try:
            return measure_suite(verify, index, args, out_dir, run_root)
        except Exception as exc:
            result = {
                'verify': verify,
                'error': f'{type(exc).__name__}: {exc}',
                'wall_seconds': 0.0,
                'cpu_seconds': 0.0,
                'found_verification_end': False,
            }
            (out_dir / f'{verify}.json').write_text(json.dumps(result, ensure_ascii=False, indent=2, sort_keys=True) + '\n')
            return result

    with concurrent.futures.ThreadPoolExecutor(max_workers=args.workers) as executor:
        results = list(executor.map(measure_suite_safe, enumerate(suites)))
    wall = time.monotonic() - started

    summary = {
        'label': args.label,
        'suites': suites,
        'workers': args.workers,
        'world_profile': args.world_profile,
        'jit_profile': args.jit_profile,
        'wall_seconds': round(wall, 3),
        'cpu_seconds': round(sum(result.get('cpu_seconds', 0.0) for result in results), 2),
        'all_found': all(result.get('found_verification_end') for result in results),
        'all_pass': all(result.get('found_verification_end') and result.get('fail_count') == 0 for result in results),
        'pass_count': sum(result.get('pass_count', 0) for result in results),
        'fail_count': sum(result.get('fail_count', 0) for result in results),
        'cpu_scope': 'java server process thread deltas only; Gradle preflight excluded; relative comparison用',
        'results': results,
    }
    (out_dir / 'summary.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2, sort_keys=True) + '\n')
    print(json.dumps({key: value for key, value in summary.items() if key != 'results'}, ensure_ascii=False, sort_keys=True))
    return 0 if summary['all_pass'] else 1


if __name__ == '__main__':
    sys.exit(main())
