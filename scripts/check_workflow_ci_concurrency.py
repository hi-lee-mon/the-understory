#!/usr/bin/env python3
"""build-security workflowのtrigger/concurrency境界を静的に固定する。"""
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
WORKFLOW_PATH = ROOT / '.github/workflows/build-security.yml'
EXPECTED_PR_TYPES = 'types: [opened, reopened, synchronize, ready_for_review]'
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


def validate_workflow_text(text):
    errors = []
    entries = pull_request_entries(text)
    if entries != [EXPECTED_PR_TYPES]:
        errors.append('pull_request triggerがopened/reopened/synchronize/ready_for_reviewだけへ限定されていません')
    elif 'closed' in entries[0]:
        errors.append('pull_request triggerへclosedが復帰しています')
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
