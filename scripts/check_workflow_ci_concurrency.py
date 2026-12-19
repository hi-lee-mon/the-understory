#!/usr/bin/env python3
"""build-security workflowのconcurrency境界を静的に固定する。"""
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
WORKFLOW_PATH = ROOT / '.github/workflows/build-security.yml'
EXPECTED_GROUP = '  group: build-security-${{ github.event_name }}-${{ github.ref }}'
EXPECTED_CANCEL = "  cancel-in-progress: ${{ github.ref != 'refs/heads/main' }}"


def validate_workflow_text(text):
    errors = []
    if EXPECTED_GROUP not in text:
        errors.append('concurrency groupへevent名が入っていません')
    if EXPECTED_CANCEL not in text:
        errors.append('main pushでcancel-in-progressを無効化する境界がありません')
    if '  cancel-in-progress: true' in text:
        errors.append('main pushもcancelする無条件cancel-in-progressへ戻っています')
    step_name = '      - name: Log workflow concurrency context'
    for needle in [
        step_name,
        'workflow event=${{ github.event_name }} ref=${{ github.ref }} run_id=${{ github.run_id }} attempt=${{ github.run_attempt }}',
        'concurrency group=build-security-${{ github.event_name }}-${{ github.ref }}',
    ]:
        if needle not in text:
            errors.append(f'workflow concurrency診断ログがありません: {needle}')
    step_index = text.find(step_name)
    checkout_index = text.find('      - name: Checkout')
    if step_index >= 0 and checkout_index >= 0 and step_index > checkout_index:
        errors.append('workflow concurrency診断ログがCheckoutより後ろにあります')
    return errors


def check():
    errors = validate_workflow_text(WORKFLOW_PATH.read_text())
    if errors:
        for error in errors:
            print(f'workflow CI concurrency check FAIL: {error}', file=sys.stderr)
        return 1
    print('workflow CI concurrency check passed: event分離・main検証保持・診断ログを確認')
    return 0


def selftest():
    valid = '\n'.join([
        'concurrency:',
        EXPECTED_GROUP,
        EXPECTED_CANCEL,
        '    steps:',
        '      - name: Log workflow concurrency context',
        '        shell: bash',
        '        run: |',
        '          echo "workflow event=${{ github.event_name }} ref=${{ github.ref }} run_id=${{ github.run_id }} attempt=${{ github.run_attempt }}"',
        '          echo "concurrency group=build-security-${{ github.event_name }}-${{ github.ref }}"',
        '',
        '      - name: Checkout',
    ])
    cases = []

    def expect(name, ok, errors):
        cases.append((name, ok, errors))

    expect('正常fixture', True, validate_workflow_text(valid))
    no_event = valid.replace(EXPECTED_GROUP, '  group: build-security-${{ github.ref }}')
    expect('event未分離', False, validate_workflow_text(no_event))
    cancel_true = valid.replace(EXPECTED_CANCEL, '  cancel-in-progress: true')
    expect('main cancellation復帰', False, validate_workflow_text(cancel_true))
    no_cancel = valid.replace(EXPECTED_CANCEL, '')
    expect('cancel境界欠落', False, validate_workflow_text(no_cancel))
    no_log = valid.replace('      - name: Log workflow concurrency context', '      - name: Checkout')
    expect('診断step欠落', False, validate_workflow_text(no_log))
    no_ref = valid.replace(' ref=${{ github.ref }}', '')
    expect('診断ref欠落', False, validate_workflow_text(no_ref))
    reordered = valid.replace('      - name: Log workflow concurrency context\n        shell: bash\n        run: |\n          echo "workflow event=${{ github.event_name }} ref=${{ github.ref }} run_id=${{ github.run_id }} attempt=${{ github.run_attempt }}"\n          echo "concurrency group=build-security-${{ github.event_name }}-${{ github.ref }}"\n\n      - name: Checkout', '      - name: Checkout\n      - name: Log workflow concurrency context\n        shell: bash\n        run: |\n          echo "workflow event=${{ github.event_name }} ref=${{ github.ref }} run_id=${{ github.run_id }} attempt=${{ github.run_attempt }}"\n          echo "concurrency group=build-security-${{ github.event_name }}-${{ github.ref }}"')
    expect('診断step順序退化', False, validate_workflow_text(reordered))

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
    print('workflow CI concurrency selftest passed: concurrency/診断ログ退化を検出できる')
    return 0


def main():
    if len(sys.argv) != 2 or sys.argv[1] not in {'check', 'selftest'}:
        print('使い方: check_workflow_ci_concurrency.py check|selftest', file=sys.stderr)
        return 2
    return check() if sys.argv[1] == 'check' else selftest()


if __name__ == '__main__':
    sys.exit(main())
