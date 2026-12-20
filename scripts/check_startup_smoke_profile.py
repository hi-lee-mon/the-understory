#!/usr/bin/env python3
"""startup smokeのcontrolled-flat/C1 profile境界を静的に固定する。"""
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
FLAT_PATH = ROOT / 'work/verification/startup_smoke_controlled_flat.properties'
RUN_VS_PATH = ROOT / 'scripts/run-vs-regression.sh'
GATE_PATH = ROOT / 'scripts/run-verification-gate.sh'
EXPECTED_LAYERS = [
    {'height': 1, 'block': 'minecraft:bedrock'},
    {'height': 2, 'block': 'minecraft:dirt'},
    {'height': 1, 'block': 'minecraft:grass_block'},
]
LEAK_SCAN_PATHS = [
    'scripts/run-vs-restart-regression.sh',
    'scripts/check-production-startup.sh',
    'scripts/check-production-jar-startup.sh',
    '.github/workflows/build-security.yml',
]


def properties_map(text):
    result = {}
    for raw in text.splitlines():
        line = raw.strip()
        if not line or line.startswith('#'):
            continue
        if '=' not in line:
            raise ValueError(f'properties行に=がありません: {line}')
        key, value = line.split('=', 1)
        result[key] = value
    return result


def validate_flat_text(text):
    errors = []
    try:
        data = properties_map(text)
    except ValueError as exc:
        return [str(exc)]
    if data.get('level-type') != 'minecraft\\:flat':
        errors.append('level-typeが minecraft\\:flat ではありません')
    raw_settings = data.get('generator-settings')
    if not raw_settings:
        errors.append('generator-settingsがありません')
    else:
        try:
            settings = json.loads(raw_settings)
        except json.JSONDecodeError as exc:
            errors.append(f'generator-settingsがJSONではありません: {exc}')
        else:
            if settings.get('layers') != EXPECTED_LAYERS:
                errors.append('controlled flat layersがbedrock/dirt/grass_blockの最小地表ではありません')
            if len(settings.get('layers', [])) == 1 and settings['layers'][0].get('block') == 'minecraft:bedrock':
                errors.append('bedrock onlyのvoidflatへ退化しています')
            if settings.get('biome') != 'minecraft:plains':
                errors.append('controlled flat biomeがplainsではありません')
            if settings.get('lakes') is not False or settings.get('features') is not False:
                errors.append('controlled flatでlakes/featuresが無効ではありません')
            if settings.get('structure_overrides') != []:
                errors.append('controlled flatでstructure_overridesが空ではありません')
    return errors


def validate_run_vs_source(text):
    errors = []
    required = [
        'world_profile="${UNDERSTORY_REGRESSION_WORLD_PROFILE:-natural}"',
        'jit_profile="${UNDERSTORY_REGRESSION_JIT_PROFILE:-default}"',
        'cat "$controlled_flat_properties"',
        'java_tool_options="$java_tool_options -XX:TieredStopAtLevel=1"',
        'UNDERSTORY_REGRESSION_WORLD_PROFILE は natural または controlled-flat',
        'UNDERSTORY_REGRESSION_JIT_PROFILE は default または c1',
    ]
    for needle in required:
        if needle not in text:
            errors.append(f'run-vs-regressionに必要なprofile境界がありません: {needle}')
    return errors


def validate_gate_source(text):
    errors = []
    startup_lines = [line for line in text.splitlines() if 'startup smoke regression' in line]
    if len(startup_lines) != 1:
        return [f'startup smoke regression行が1件ではありません: {len(startup_lines)}件']
    startup = startup_lines[0]
    for needle in [
        'env UNDERSTORY_REGRESSION_WORLD_PROFILE=controlled-flat',
        'UNDERSTORY_REGRESSION_JIT_PROFILE=c1',
        'scripts/run-vs-regression.sh',
    ]:
        if needle not in startup:
            errors.append(f'standard gate startup smokeへprofile適用がありません: {needle}')
    if text.count('UNDERSTORY_REGRESSION_WORLD_PROFILE=controlled-flat') != 1:
        errors.append('controlled-flat指定がstandard startup smoke以外へ複製されています')
    if text.count('UNDERSTORY_REGRESSION_JIT_PROFILE=c1') != 1:
        errors.append('C1指定がstandard startup smoke以外へ複製されています')
    for line in text.splitlines():
        if 'scripts/run-vs-regression.sh' in line and 'startup smoke regression' not in line:
            if 'UNDERSTORY_REGRESSION_WORLD_PROFILE' in line or 'UNDERSTORY_REGRESSION_JIT_PROFILE' in line:
                errors.append(f'startup smoke以外のrun-vs-regression呼び出しへprofileが漏れています: {line.strip()}')
    if 'filter_out_values normal_vs filtered_normal startup_vs' in text:
        errors.append('controlled-flat startup smokeをnatural通常回帰coverageの代替へ使っています')
    if 'filtered_normal=("${normal_vs[@]}")' not in text:
        errors.append('full gateのnormal regressionが全件natural profile実行へ固定されていません')
    if 'understory_validate_vs_subset startup UNDERSTORY_STARTUP_SMOKE_VS "${startup_vs[@]}"' not in text:
        errors.append('standard startup smoke以外のsuiteへcontrolled-flat/C1を適用できてしまいます')
    return errors


def validate_no_leaks():
    errors = []
    names = ('UNDERSTORY_REGRESSION_WORLD_PROFILE', 'UNDERSTORY_REGRESSION_JIT_PROFILE')
    paths = [ROOT / relative for relative in LEAK_SCAN_PATHS]
    paths.extend(ROOT.glob('scripts/run-vs*-*measurement*.sh'))
    paths.extend(ROOT.glob('scripts/run-vs*-restart-regression.sh'))
    for path in sorted(set(paths)):
        if not path.exists():
            continue
        text = path.read_text(errors='replace')
        for name in names:
            if name in text:
                errors.append(f'{path.relative_to(ROOT)} へ {name} が漏れています')
    return errors


def check():
    errors = []
    errors.extend(validate_flat_text(FLAT_PATH.read_text()))
    errors.extend(validate_run_vs_source(RUN_VS_PATH.read_text()))
    errors.extend(validate_gate_source(GATE_PATH.read_text()))
    errors.extend(validate_no_leaks())
    if errors:
        for error in errors:
            print(f'startup smoke profile check FAIL: {error}', file=sys.stderr)
        return 1
    print('startup smoke profile check passed: default natural/default JIT、controlled flat最小地表、standard startup smoke限定適用')
    return 0


def selftest():
    valid_flat = FLAT_PATH.read_text()
    valid_vs = '\n'.join([
        'world_profile="${UNDERSTORY_REGRESSION_WORLD_PROFILE:-natural}"',
        'jit_profile="${UNDERSTORY_REGRESSION_JIT_PROFILE:-default}"',
        'cat "$controlled_flat_properties"',
        'java_tool_options="$java_tool_options -XX:TieredStopAtLevel=1"',
        'UNDERSTORY_REGRESSION_WORLD_PROFILE は natural または controlled-flat',
        'UNDERSTORY_REGRESSION_JIT_PROFILE は default または c1',
    ])
    valid_gate = 'understory_validate_vs_subset startup UNDERSTORY_STARTUP_SMOKE_VS "${startup_vs[@]}"\nrun_step "startup smoke regression (${startup_vs[*]})" env UNDERSTORY_REGRESSION_WORLD_PROFILE=controlled-flat UNDERSTORY_REGRESSION_JIT_PROFILE=c1 scripts/run-vs-regression.sh "${startup_vs[@]}"\nfiltered_normal=("${normal_vs[@]}")\nrun_step "normal regression" scripts/run-vs-regression.sh "${filtered_normal[@]}"'
    cases = []

    def expect(name, ok, errors):
        cases.append((name, ok, errors))

    expect('正常fixture', True, validate_flat_text(valid_flat) + validate_run_vs_source(valid_vs) + validate_gate_source(valid_gate))
    expect('default world変更', False, validate_run_vs_source(valid_vs.replace(':-natural', ':-controlled-flat')))
    expect('default JIT変更', False, validate_run_vs_source(valid_vs.replace(':-default', ':-c1')))
    expect('gateのenv欠落', False, validate_gate_source(valid_gate.replace('env UNDERSTORY_REGRESSION_WORLD_PROFILE=controlled-flat UNDERSTORY_REGRESSION_JIT_PROFILE=c1 ', '')))
    expect('通常回帰への漏れ', False, validate_gate_source(valid_gate.replace('run_step "normal regression" scripts/run-vs-regression.sh', 'run_step "normal regression" env UNDERSTORY_REGRESSION_JIT_PROFILE=c1 scripts/run-vs-regression.sh')))
    bedrock_only = 'level-type=minecraft\\:flat\ngenerator-settings={"structure_overrides":[],"layers":[{"height":1,"block":"minecraft:bedrock"}],"lakes":false,"features":false,"biome":"minecraft:plains"}\n'
    expect('bedrock only退化', False, validate_flat_text(bedrock_only))
    expect('grass欠落', False, validate_flat_text(valid_flat.replace('{"height":1,"block":"minecraft:grass_block"}', '')))
    expect('startup smokeをnatural coverage代替へ使う', False, validate_gate_source(valid_gate + '\nfilter_out_values normal_vs filtered_normal startup_vs'))
    expect('natural通常回帰の全件固定欠落', False, validate_gate_source(valid_gate.replace('filtered_normal=("${normal_vs[@]}")\n', '')))
    expect('startup対象subset緩和', False, validate_gate_source(valid_gate.replace('understory_validate_vs_subset startup UNDERSTORY_STARTUP_SMOKE_VS "${startup_vs[@]}"\n', '')))

    failed = []
    for name, expect_ok, errors in cases:
        actual_ok = not errors
        if actual_ok != expect_ok:
            failed.append(name)
        else:
            print(f'PASS: {name}')
    if failed:
        print('startup smoke profile selftest FAILED: ' + ','.join(failed), file=sys.stderr)
        return 1
    print('startup smoke profile selftest passed: default変更・gate漏れ・voidflat退化を検出できる')
    return 0


def main():
    if len(sys.argv) != 2 or sys.argv[1] not in {'check', 'selftest'}:
        print('使い方: check_startup_smoke_profile.py check|selftest', file=sys.stderr)
        return 2
    return check() if sys.argv[1] == 'check' else selftest()


if __name__ == '__main__':
    sys.exit(main())
