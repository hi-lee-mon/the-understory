#!/usr/bin/env python3
"""build-security workflowのtrigger/concurrency境界を静的に固定する。"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
WORKFLOW_PATH = ROOT / '.github/workflows/build-security.yml'
EXPECTED_TYPES = ['opened', 'reopened', 'synchronize', 'ready_for_review']
EXPECTED_PR_TYPES = 'types: [' + ', '.join(EXPECTED_TYPES) + ']'
EXPECTED_GROUP = '  group: build-security-${{ github.event_name }}-${{ github.ref }}'
EXPECTED_CANCEL = "  cancel-in-progress: ${{ github.ref != 'refs/heads/main' }}"


def pull_request_entries(text):
    lines = text.splitlines()
    try:
        start = lines.index('  pull_request:')
    except ValueError:
        return None
    entries = []
    for line in lines[start + 1:]:
        if line.startswith('  ') and not line.startswith('    ') and line.strip():
            break
        stripped = line.strip()
        if stripped and not stripped.startswith('#'):
            entries.append(stripped)
    return entries


def parse_pull_request_types(entries):
    if entries is None:
        return None, 'pull_request triggerがありません'
    if not entries:
        return None, 'pull_request triggerのtypesがありません'
    inline = re.fullmatch(r'types:\s*\[(.*)\]', entries[0])
    if inline:
        if len(entries) != 1:
            return None, 'pull_request triggerへtypes以外の項目があります'
        values = [value.strip() for value in inline.group(1).split(',') if value.strip()]
        return set(values), None
    if entries[0] != 'types:':
        return None, 'pull_request triggerの最初の項目がtypesではありません'
    values = []
    extras = []
    for entry in entries[1:]:
        if entry.startswith('- '):
            values.append(entry[2:].strip())
        else:
            extras.append(entry)
    if extras:
        return None, 'pull_request triggerへtypes以外の項目があります'
    return set(values), None


def validate_workflow_text(text):
    errors = []
    if text.splitlines().count('  pull_request:') != 1:
        errors.append('pull_request triggerが1件ではありません')
    values, parse_error = parse_pull_request_types(pull_request_entries(text))
    if parse_error:
        errors.append(parse_error)
    elif values != set(EXPECTED_TYPES):
        errors.append('pull_request triggerがopened/reopened/synchronize/ready_for_reviewだけへ限定されていません')
    if EXPECTED_GROUP not in text:
        errors.append('concurrency groupへevent名が入っていません')
    if EXPECTED_CANCEL not in text:
        errors.append('main pushでcancel-in-progressを無効化する境界がありません')
    if '  cancel-in-progress: true' in text:
        errors.append('main pushもcancelする無条件cancel-in-progressへ戻っています')
    return errors


def check():
    errors = validate_workflow_text(WORKFLOW_PATH.read_text())
    if errors:
        for error in errors:
            print(f'workflow CI concurrency check FAIL: {error}', file=sys.stderr)
        return 1
    print('workflow CI concurrency check passed: closed PR実行を抑止し、main push検証をcancelしない')
    return 0


def selftest():
    valid = '\n'.join([
        'on:',
        '  push:',
        '    branches: [main]',
        '  pull_request:',
        '    # merge/closeでは新規runを起こさない。',
        '    ' + EXPECTED_PR_TYPES,
        '  schedule:',
        'concurrency:',
        EXPECTED_GROUP,
        EXPECTED_CANCEL,
    ])
    cases = []

    def expect(name, ok, errors):
        cases.append((name, ok, errors))

    expect('正常fixture', True, validate_workflow_text(valid))
    bare_pr = valid.replace('    # merge/closeでは新規runを起こさない。\n    ' + EXPECTED_PR_TYPES, '')
    expect('pull_request types欠落', False, validate_workflow_text(bare_pr))
    closed = valid.replace('types: [opened, reopened, synchronize, ready_for_review]', 'types: [opened, reopened, synchronize, ready_for_review, closed]')
    expect('closed trigger復帰', False, validate_workflow_text(closed))
    no_event = valid.replace(EXPECTED_GROUP, '  group: build-security-${{ github.ref }}')
    expect('event未分離', False, validate_workflow_text(no_event))
    cancel_true = valid.replace(EXPECTED_CANCEL, '  cancel-in-progress: true')
    expect('main cancellation復帰', False, validate_workflow_text(cancel_true))
    no_cancel = valid.replace(EXPECTED_CANCEL, '')
    expect('cancel境界欠落', False, validate_workflow_text(no_cancel))
    multiline = valid.replace('    ' + EXPECTED_PR_TYPES, '    types:\n' + '\n'.join('      - ' + value for value in EXPECTED_TYPES))
    expect('multiline types正常fixture', True, validate_workflow_text(multiline))
    reordered = valid.replace(EXPECTED_PR_TYPES, 'types: [synchronize, opened, ready_for_review, reopened]')
    expect('inline順序違い正常fixture', True, validate_workflow_text(reordered))
    extra_key = valid.replace('    ' + EXPECTED_PR_TYPES, '    ' + EXPECTED_PR_TYPES + '\n    branches: [main]')
    expect('pull_request余分項目', False, validate_workflow_text(extra_key))

    failed = []
    for name, expect_ok, errors in cases:
        actual_ok = not errors
        if actual_ok != expect_ok:
            failed.append(name)
        else:
            print(f'PASS: {name}')
    if failed:
        print('workflow CI concurrency selftest FAILED: ' + ','.join(failed), file=sys.stderr)
        return 1
    print('workflow CI concurrency selftest passed: trigger/concurrency退化を検出できる')
    return 0


def main():
    if len(sys.argv) != 2 or sys.argv[1] not in {'check', 'selftest'}:
        print('使い方: check_workflow_ci_concurrency.py check|selftest', file=sys.stderr)
        return 2
    return check() if sys.argv[1] == 'check' else selftest()


if __name__ == '__main__':
    sys.exit(main())
