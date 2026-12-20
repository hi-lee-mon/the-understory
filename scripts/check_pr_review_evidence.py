#!/usr/bin/env python3
"""Validate that a standard-change PR body carries real review evidence."""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
WORKFLOW_PATH = ROOT / ".github" / "workflows" / "pr-review-evidence.yml"

REVIEW_RECORD_MARKERS = (
    "独立レビュー記録",
    "実装レビュー記録",
)
REVIEW_WAIVER_MARKERS = (
    "レビュー豁免",
    "ユーザー承認",
)
EVIDENCE_TOKENS = (
    "checklist",
    "review_context",
    "検証",
    "回帰",
    "gate",
    "残リスク",
    "指摘",
)
HTML_COMMENT_RE = re.compile(r"<!--.*?-->", re.DOTALL)
MIN_EVIDENCE_CHARS = 60
MIN_EVIDENCE_TOKEN_KINDS = 2


def strip_html_comments(text: str) -> str:
    return HTML_COMMENT_RE.sub("", text)


def has_review_record_marker(text: str) -> bool:
    clean = strip_html_comments(text or "")
    return any(marker in clean for marker in REVIEW_RECORD_MARKERS)


def evidence_segment(body: str, marker: str) -> str:
    index = body.find(marker)
    if index < 0:
        return ""
    lines = body[index + len(marker):].splitlines()
    selected: list[str] = []
    for offset, line in enumerate(lines):
        if offset > 0 and re.match(r"^#{2,6}\s", line):
            break
        selected.append(line)
    return "\n".join(selected)


def evidence_token_kinds(text: str) -> list[str]:
    lowered = text.lower()
    return [token for token in EVIDENCE_TOKENS if token.lower() in lowered]


def analyze(body: str, mode: str) -> tuple[bool, list[str]]:
    if mode not in {"fast-only", "standard"}:
        return False, [f"未知の変更分類です: {mode}"]
    if mode == "fast-only":
        return True, ["fast-only変更のためレビュー証跡は必須ではありません"]

    clean = strip_html_comments(body or "")
    if all(marker in clean for marker in REVIEW_WAIVER_MARKERS):
        return True, ["ユーザー承認によるレビュー豁免が記録されています"]

    failures: list[str] = []
    for marker in REVIEW_RECORD_MARKERS:
        if marker not in clean:
            continue
        segment = evidence_segment(clean, marker)
        compact_len = len(re.sub(r"\s+", "", segment))
        kinds = evidence_token_kinds(segment)
        if compact_len >= MIN_EVIDENCE_CHARS and len(kinds) >= MIN_EVIDENCE_TOKEN_KINDS:
            return True, [f"{marker}に実質的な証跡があります: {', '.join(kinds)}"]
        if compact_len < MIN_EVIDENCE_CHARS:
            failures.append(f"{marker}はありますが、記録本文が短すぎます。checklist・検証/回帰/gate・残リスクを具体的に書いてください")
        else:
            failures.append(f"{marker}はありますが、証拠語が不足しています: {kinds or 'なし'}。checklist/review_context/検証/回帰/gate/残リスク/指摘のうち2種類以上を含めてください")
    if failures:
        return False, failures
    return False, ["standard変更ですが、独立レビュー記録/実装レビュー記録/ユーザー承認によるレビュー豁免がありません"]


def validate_workflow_text(text: str) -> list[str]:
    errors: list[str] = []
    required = [
        "on:\n  pull_request:\n    types: [opened, synchronize, reopened, edited]",
        "permissions:\n  contents: read",
        "group: pr-review-evidence-${{ github.event.pull_request.number }}",
        "cancel-in-progress: true",
        "uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1",
        "fetch-depth: 0",
        "UNDERSTORY_PR_BASE: ${{ github.event.pull_request.base.sha }}",
        "python3 scripts/classify_change_risk.py --git-base",
        "python3 scripts/check_pr_review_evidence.py check --mode",
        "--event-path \"$GITHUB_EVENT_PATH\"",
    ]
    for needle in required:
        if needle not in text:
            errors.append(f"必須要素がありません: {needle.splitlines()[0]}")
    if "pull_request_target" in text:
        errors.append("pull_request_targetは使えません")
    if "pull-requests: write" in text:
        errors.append("pull-requests write権限は不要です")
    if re.search(r"\$\{\{\s*github\.event\.pull_request\.body\s*\}\}", text):
        errors.append("PR本文をworkflowへ直接埋め込まずevent payloadファイルから読んでください")
    return errors


def workflow_check() -> int:
    errors = validate_workflow_text(WORKFLOW_PATH.read_text())
    if errors:
        for error in errors:
            print(f"PR review evidence workflow check FAIL: {error}", file=sys.stderr)
        return 1
    print("PR review evidence workflow check passed")
    return 0


def body_from_event(path: str) -> str:
    try:
        with open(path, encoding="utf-8") as handle:
            event = json.load(handle)
    except OSError as exc:
        raise ValueError(f"event payloadファイルを読めません: {exc}") from exc
    except json.JSONDecodeError as exc:
        raise ValueError(f"event payloadファイルがJSONではありません: {exc.lineno}行{exc.colno}列") from exc
    pull_request = event.get("pull_request") if isinstance(event, dict) else None
    if not isinstance(pull_request, dict):
        return ""
    body = pull_request.get("body")
    return body if isinstance(body, str) else ""


def read_body(args: argparse.Namespace) -> str:
    if args.body_file:
        with open(args.body_file, encoding="utf-8") as handle:
            return handle.read()
    if args.body_env:
        return os.environ.get(args.body_env, "")
    if args.event_path:
        return body_from_event(args.event_path)
    return sys.stdin.read()


def check(args: argparse.Namespace) -> int:
    try:
        body = read_body(args)
    except ValueError as exc:
        print(f"FAIL: {exc}", file=sys.stderr)
        print("PR review evidence check failed", file=sys.stderr)
        return 1
    ok, reasons = analyze(body, args.mode)
    for reason in reasons:
        print(("PASS: " if ok else "FAIL: ") + reason)
    if ok:
        print("PR review evidence check passed")
        return 0
    print("PR review evidence check failed", file=sys.stderr)
    return 1


def selftest() -> int:
    failures: list[str] = []

    def expect(label: str, body: str, mode: str, expected: bool) -> None:
        actual, reasons = analyze(body, mode)
        if actual != expected:
            failures.append(f"{label}: expected={expected} actual={actual} reasons={reasons}")
        else:
            print(f"PASS: {label}")

    substantive = "## レビュー\n独立レビュー記録: checklist C8/D134を確認し、review_contextでprocess領域を適用。fast gateと対象回帰を検証し、残リスクはquota依存だけです。"
    expect("fast-onlyは証跡なしで通る", "", "fast-only", True)
    expect("standardは証跡なしで落ちる", "", "standard", False)
    expect("markerだけでは落ちる", "独立レビュー記録:", "standard", False)
    expect("実質的な独立レビュー記録は通る", substantive, "standard", True)
    expect("実装レビュー記録も通る", substantive.replace("独立レビュー記録", "実装レビュー記録"), "standard", True)
    expect("ユーザー承認の豁免は通る", "レビュー豁免: ユーザー承認済み", "standard", True)
    expect("HTMLコメントだけの証跡は落ちる", "独立レビュー記録: <!-- checklist 検証 gate 残リスク -->", "standard", False)
    expect("証拠語1種類だけでは落ちる", "独立レビュー記録: checklistだけを長めに確認した記録をここへ書く。確認した。確認した。確認した。", "standard", False)
    expect("後続headingの検証語で空証跡を誤認しない", "独立レビュー記録:\n\n## 検証\nfast gateを実行し、対象回帰も長めに確認した。\n\n## 残リスク\nなし", "standard", False)
    expect("marker後の複数行証跡は通る", "独立レビュー記録:\n- checklist C8/D134を確認し、review_contextのprocess領域を適用\n- fast gateと対象回帰を検証し、残リスクはquota依存だけと記録", "standard", True)
    expect("空の独立記録より後の実装記録を見る", "独立レビュー記録: なし\n\n実装レビュー記録: checklist C8/D134を確認し、review_contextでprocess領域を適用。fast gateと対象回帰を検証し、残リスクはquota依存だけです。", "standard", True)
    expect("未知の変更分類は落ちる", substantive, "unknown", False)

    with tempfile.TemporaryDirectory() as tmpdir:
        event_path = Path(tmpdir) / "event.json"
        event_path.write_text(json.dumps({"pull_request": {"body": "複数行\n本文"}}, ensure_ascii=False), encoding="utf-8")
        if body_from_event(str(event_path)) != "複数行\n本文":
            failures.append("event payloadのUnicode/複数行本文を読めません")
        else:
            print("PASS: event payloadのUnicode/複数行本文")
        event_path.write_text(json.dumps({"pull_request": {}}, ensure_ascii=False), encoding="utf-8")
        if body_from_event(str(event_path)) != "":
            failures.append("event payload body欠損を空本文にできません")
        else:
            print("PASS: event payload body欠損は空本文")
        event_path.write_text("not json", encoding="utf-8")
        try:
            body_from_event(str(event_path))
        except ValueError:
            print("PASS: 壊れたevent payloadは日本語FAILへ変換できる")
        else:
            failures.append("壊れたevent payloadを検出できません")

    valid_workflow = "\n".join([
        "on:",
        "  pull_request:",
        "    types: [opened, synchronize, reopened, edited]",
        "permissions:",
        "  contents: read",
        "concurrency:",
        "  group: pr-review-evidence-${{ github.event.pull_request.number }}",
        "  cancel-in-progress: true",
        "steps:",
        "  - uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1",
        "    with:",
        "      fetch-depth: 0",
        "  - env:",
        "      UNDERSTORY_PR_BASE: ${{ github.event.pull_request.base.sha }}",
        "    run: |",
        "      python3 scripts/classify_change_risk.py --git-base x",
        "      python3 scripts/check_pr_review_evidence.py check --mode x --event-path \"$GITHUB_EVENT_PATH\"",
    ])
    if validate_workflow_text(valid_workflow):
        failures.append("workflow正常fixtureが通りません")
    else:
        print("PASS: workflow正常fixture")
    if not validate_workflow_text(valid_workflow.replace("reopened, edited", "reopened")):
        failures.append("workflow edited欠落を検出できません")
    else:
        print("PASS: workflow edited欠落を検出")
    if not validate_workflow_text(valid_workflow.replace("pull_request:", "pull_request_target:")):
        failures.append("workflow pull_request_targetを検出できません")
    else:
        print("PASS: workflow pull_request_targetを検出")
    if not validate_workflow_text(valid_workflow + "\n# ${{ github.event.pull_request.body  }}"):
        failures.append("workflow本文直接参照を検出できません")
    else:
        print("PASS: workflow本文直接参照を検出")

    if failures:
        for failure in failures:
            print(f"selftest FAIL: {failure}", file=sys.stderr)
        return 1
    print("PR review evidence selftest passed: evidence validation and workflow wiring degradation are verified")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    subparsers = parser.add_subparsers(dest="command", required=True)
    check_parser = subparsers.add_parser("check")
    check_parser.add_argument("--mode", required=True, choices=["fast-only", "standard"])
    check_parser.add_argument("--body-file")
    check_parser.add_argument("--body-env")
    check_parser.add_argument("--event-path")
    subparsers.add_parser("workflow-check")
    subparsers.add_parser("selftest")
    args = parser.parse_args()
    if args.command == "selftest":
        return selftest()
    if args.command == "workflow-check":
        return workflow_check()
    return check(args)


if __name__ == "__main__":
    sys.exit(main())
