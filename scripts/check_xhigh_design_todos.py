#!/usr/bin/env python3
"""x-high設計TODOの索引・status・完了証拠を検査する。"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
QUEUE = ROOT / "work/todo/xhigh_queue.md"
INDEX = ROOT / "work/todo/xhigh_design_delegation.md"
TODO_DIR = ROOT / "work/todo"
CONTROL_PATHS = {"work/todo/xhigh_design_delegation.md", "work/todo/xhigh_queue.md"}
INDEX_ENTRY_RE = re.compile(r"^-\s+Issue\s+#(\d+):\s+`(work/todo/xhigh_[^`]+\.md)`\s*$")
STATUS_RE = re.compile(r"^>?\s*XHIGH_DESIGN_STATUS:\s*([^`\s]+)?\s*$")
COMPLETED_AT_RE = re.compile(r"^>?\s*XHIGH_DESIGN_COMPLETED_AT:\s*(.*)$")
EVIDENCE_RE = re.compile(r"^>?\s*XHIGH_DESIGN_EVIDENCE:\s*(.*)$")
QUEUE_ENTRY_RE = re.compile(r"^(\d+)\.\s+Issue\s+#(\d+):\s+`(work/todo/xhigh_[^`]+\.md)`")
REQUIRED_BOOTSTRAP_LINES = (
    "あなたがx-highセッションとしてこのファイルを渡された場合は、次の手順で先頭INCOMPLETEを1件だけ完了して停止してください。",
    "2. queueを実行する前に、現在branchがmainで未commit変更がないことを確認し、`git fetch origin main` と `git pull --ff-only origin main` で最新化する。最新化できない場合は `queue-status` を信用せず、その旨を報告して停止する。",
    "3. `python3 scripts/check_xhigh_design_todos.py queue-status` を実行し、推奨順の最初のINCOMPLETEを1件だけ選ぶ。INCOMPLETEがなければ設計を開始せず、その旨を報告して停止する。",
    "4. 選んだTODOファイルだけを設計の起点にする。読む順番・禁止事項・停止ゲート・完了条件はそのTODOへ従い、実装はしない。TODOが継続ブランチを指定する場合は、設計へ入る前にそのブランチへmainを取り込み、古い実装参照で判断しない。merge衝突が設計判断を必要とする場合は最初の設計論点として記録して解消し、解消できない場合は `COMPLETE` にせず停止する。",
    "7. TODOが別ブランチを指定する場合は、その指示へ従ってよい。完了または中断の変更をcommit/pushし、未commit変更がないならmainへ戻す。未commit変更がある場合は無理に戻さず、次回queue再開前にmainへ戻す必要があると報告する。別ブランチの完了はmainへ入るまでqueue上は未完了なので、PR/mergeが必要なことを報告へ書く。",
    "8. 1件の設計完了または中断報告をしたら停止する。次のTODOへ自動で進まない。",
)
REQUIRED_BOOTSTRAP_TEXT = "\n".join(REQUIRED_BOOTSTRAP_LINES)
REQUIRED_PROMPT_LINES = (
    "このリポジトリで work/todo/xhigh_queue.md だけを起点に、x-high設計queueの先頭INCOMPLETEを1件だけ設計完了してください。",
    "実装はしないでください。queue内の「x-highがこのファイルを渡された場合の起動手順」と、選んだTODOファイル内の指示に従ってください。",
    "完了時はTODOの XHIGH_DESIGN_STATUS を COMPLETE にし、完了日・証拠を記録し、元Issueへ設計完了コメントを残してください。最初の実装Issueが必要なら起票し、不要ならclose条件を満たす理由をTODOと元Issueへ明記してください。handoff更新とgenerate/check/selftestも行ってください。",
    "完了後は次のTODOへ進まず停止してください。完了できない場合は COMPLETE にせず、何が足りないかと次の再開手順をTODOへ追記してください。",
)
REQUIRED_PROMPT_TEXT = "\n".join(REQUIRED_PROMPT_LINES)

ALLOWED_STATUS = {"INCOMPLETE", "COMPLETE"}


def parse_index_entries(text: str) -> tuple[list[tuple[int, str]], list[str]]:
    entries: list[tuple[int, str]] = []
    violations: list[str] = []
    seen_issues: set[int] = set()
    seen_paths: set[str] = set()
    for line_number, line in enumerate(text.splitlines(), start=1):
        match = INDEX_ENTRY_RE.match(line)
        if not match:
            continue
        issue = int(match.group(1))
        path = match.group(2)
        if issue in seen_issues:
            violations.append(f"{line_number}行目: Issue #{issue}の索引行が重複しています")
        if path in seen_paths:
            violations.append(f"{line_number}行目: {path}の索引行が重複しています")
        seen_issues.add(issue)
        seen_paths.add(path)
        entries.append((issue, path))
    return entries, violations


def header_fields(text: str) -> dict[str, list[str]]:
    fields = {"status": [], "completed_at": [], "evidence": []}
    for line in text.splitlines()[:30]:
        if match := STATUS_RE.match(line):
            fields["status"].append((match.group(1) or "").strip())
        if match := COMPLETED_AT_RE.match(line):
            fields["completed_at"].append(match.group(1).strip())
        if match := EVIDENCE_RE.match(line):
            fields["evidence"].append(match.group(1).strip())
    return fields


def todo_status(text: str) -> str:
    fields = header_fields(text)
    statuses = fields["status"]
    if len(statuses) != 1 or statuses[0] not in ALLOWED_STATUS:
        return "INVALID_STATUS"
    return statuses[0]


def parse_queue_entries(text: str) -> tuple[list[tuple[int, int, str]], list[str]]:
    entries: list[tuple[int, int, str]] = []
    violations: list[str] = []
    seen_orders: set[int] = set()
    seen_issues: set[int] = set()
    seen_paths: set[str] = set()
    for line_number, line in enumerate(text.splitlines(), start=1):
        match = QUEUE_ENTRY_RE.match(line)
        if not match:
            continue
        order = int(match.group(1))
        issue = int(match.group(2))
        path = match.group(3)
        if order in seen_orders:
            violations.append(f"{line_number}行目: queue番号{order}が重複しています")
        if issue in seen_issues:
            violations.append(f"{line_number}行目: Issue #{issue}のqueue行が重複しています")
        if path in seen_paths:
            violations.append(f"{line_number}行目: {path}のqueue行が重複しています")
        seen_orders.add(order)
        seen_issues.add(issue)
        seen_paths.add(path)
        entries.append((order, issue, path))
    return entries, violations


def validate_queue_text(queue_text: str, indexed_paths: set[str], disk_paths: set[str]) -> list[str]:
    entries, violations = parse_queue_entries(queue_text)
    if not entries:
        violations.append("x-high queueにTODO行がありません")
        return violations
    queue_paths = {path for _, _, path in entries}
    design_paths = disk_paths - CONTROL_PATHS
    for path in sorted(indexed_paths - queue_paths):
        violations.append(f"{path}: x-high queueへ登録されていません")
    for path in sorted(queue_paths - indexed_paths):
        violations.append(f"{path}: x-high queueだけにあり、委譲索引へありません")
    for path in sorted(queue_paths - design_paths):
        violations.append(f"{path}: x-high queueの参照先が存在しません")
    entry_orders = [order for order, _, _ in entries]
    orders = sorted(entry_orders)
    if orders != list(range(1, len(entries) + 1)):
        violations.append("x-high queue番号は1から連番である必要があります")
    elif entry_orders != orders:
        violations.append("x-high queue行は番号順に並べてください")
    for needle in ("コピー用prompt", "単独で1本ずつ", "並列"):
        if needle not in queue_text:
            violations.append(f"x-high queueに必須案内がありません: {needle}")
    for line in REQUIRED_BOOTSTRAP_LINES:
        if line not in queue_text:
            violations.append("x-high queueのx-high向け起動手順が欠けています")
            break
    for line in REQUIRED_PROMPT_LINES:
        if line not in queue_text:
            violations.append("x-high queueのコピー用prompt本文が欠けています")
            break
    return violations


def validate_todo_text(path: str, text: str) -> list[str]:
    violations: list[str] = []
    fields = header_fields(text)
    statuses = fields["status"]
    if len(statuses) != 1:
        violations.append(f"{path}: XHIGH_DESIGN_STATUSが先頭30行に1件だけ必要です")
    elif statuses[0] not in ALLOWED_STATUS:
        violations.append(f"{path}: XHIGH_DESIGN_STATUSはINCOMPLETE/COMPLETEである必要があります")
    if len(fields["completed_at"]) != 1:
        violations.append(f"{path}: XHIGH_DESIGN_COMPLETED_ATが先頭30行に1件だけ必要です")
    if len(fields["evidence"]) != 1:
        violations.append(f"{path}: XHIGH_DESIGN_EVIDENCEが先頭30行に1件だけ必要です")
    if statuses and statuses[0] == "COMPLETE":
        if fields["completed_at"] and not fields["completed_at"][0]:
            violations.append(f"{path}: COMPLETEなのに完了日が空です")
        if fields["evidence"] and not fields["evidence"][0]:
            violations.append(f"{path}: COMPLETEなのに証拠が空です")
    if "停止ゲート" not in text[:5000]:
        violations.append(f"{path}: 停止ゲートの説明がありません")
    return violations


def validate(index_text: str, todo_texts: dict[str, str], disk_paths: set[str]) -> list[str]:
    violations: list[str] = []
    entries, index_violations = parse_index_entries(index_text)
    violations.extend(index_violations)
    if not entries:
        violations.append("x-high設計TODOの索引行がありません")
        return violations

    indexed_paths = {path for _, path in entries}
    actual_paths = {path for path in disk_paths if path not in CONTROL_PATHS}
    for issue, path in entries:
        if path not in actual_paths:
            violations.append(f"Issue #{issue}: 索引先 {path} が存在しません")
    for path in sorted(actual_paths - indexed_paths):
        violations.append(f"{path}: x-high設計TODOが索引へ登録されていません")
    for path in sorted(actual_paths & indexed_paths):
        text = todo_texts.get(path)
        if text is None:
            violations.append(f"{path}: TODO本文を読めません")
            continue
        violations.extend(validate_todo_text(path, text))
    return violations


def run_check() -> int:
    if not INDEX.exists():
        print("x-high design todo check FAILED: 索引がありません", file=sys.stderr)
        return 1
    disk_paths = {
        path.relative_to(ROOT).as_posix()
        for path in TODO_DIR.glob("xhigh_*.md")
        if path.is_file()
    }
    todo_texts = {
        path: (ROOT / path).read_text(encoding="utf-8")
        for path in disk_paths
    }
    violations = validate(INDEX.read_text(encoding="utf-8"), todo_texts, disk_paths)
    entries, _ = parse_index_entries(INDEX.read_text(encoding="utf-8"))
    indexed_paths = {path for _, path in entries}
    if not QUEUE.exists():
        violations.append("work/todo/xhigh_queue.md がありません")
    else:
        violations.extend(validate_queue_text(QUEUE.read_text(encoding="utf-8"), indexed_paths, disk_paths))
    if violations:
        print("x-high design todo check FAILED:", file=sys.stderr)
        for violation in violations:
            print(f"- {violation}", file=sys.stderr)
        return 1
    print(f"x-high design todo check passed: {len(disk_paths - CONTROL_PATHS)} todo(s)")
    return 0


def run_queue_status() -> int:
    if not QUEUE.exists():
        print("x-high queue status FAILED: queueがありません", file=sys.stderr)
        return 1
    queue_text = QUEUE.read_text(encoding="utf-8")
    disk_paths = {
        path.relative_to(ROOT).as_posix()
        for path in TODO_DIR.glob("xhigh_*.md")
        if path.is_file()
    }
    index_entries, _ = parse_index_entries(INDEX.read_text(encoding="utf-8")) if INDEX.exists() else ([], [])
    indexed_paths = {path for _, path in index_entries}
    violations = validate_queue_text(queue_text, indexed_paths, disk_paths)
    if violations:
        for violation in violations:
            print(f"x-high queue status FAILED: {violation}", file=sys.stderr)
        return 1
    entries, _ = parse_queue_entries(queue_text)
    incomplete = 0
    complete = 0
    invalid = 0
    for order, issue, path in sorted(entries):
        todo_path = ROOT / path
        status = "MISSING"
        if todo_path.exists():
            status = todo_status(todo_path.read_text(encoding="utf-8"))
        if status == "COMPLETE":
            complete += 1
        elif status == "INCOMPLETE":
            incomplete += 1
        else:
            invalid += 1
        print(f"{order}. {status} Issue #{issue} {path}")
    print(f"x-high queue status: INCOMPLETE {incomplete} / COMPLETE {complete} / INVALID {invalid}")
    return 1 if invalid else 0


VALID_INDEX = """# index

- Issue #1: `work/todo/xhigh_sample_1.md`
"""

VALID_TODO = """# sample

> XHIGH_DESIGN_STATUS: INCOMPLETE
> XHIGH_DESIGN_COMPLETED_AT:
> XHIGH_DESIGN_EVIDENCE:

## 0.0 他エージェント向け停止ゲート
"""


def expect_case(name: str, index: str, todos: dict[str, str], paths: set[str], expected: str | None) -> list[str]:
    violations = validate(index, todos, paths)
    failures: list[str] = []
    if expected is None and violations:
        failures.append(f"{name}: PASS予定なのに失敗: {violations[0]}")
    if expected is not None and not any(expected in violation for violation in violations):
        failures.append(f"{name}: {expected} を検出できません: {violations}")
    return failures


def run_selftest() -> int:
    failures: list[str] = []
    path = "work/todo/xhigh_sample_1.md"
    paths = {path, "work/todo/xhigh_design_delegation.md"}
    todos = {path: VALID_TODO}

    failures.extend(expect_case("valid fixture", VALID_INDEX, todos, paths, None))
    failures.extend(expect_case(
        "dangling reference",
        VALID_INDEX,
        {},
        {"work/todo/xhigh_design_delegation.md"},
        "存在しません",
    ))
    failures.extend(expect_case(
        "unindexed todo",
        VALID_INDEX,
        {**todos, "work/todo/xhigh_extra_2.md": VALID_TODO},
        paths | {"work/todo/xhigh_extra_2.md"},
        "索引へ登録されていません",
    ))
    failures.extend(expect_case(
        "missing status",
        VALID_INDEX,
        {path: VALID_TODO.replace("> XHIGH_DESIGN_STATUS: INCOMPLETE\n", "")},
        paths,
        "XHIGH_DESIGN_STATUS",
    ))
    bad_status = VALID_TODO.replace("INCOMPLETE", "MAYBE")
    failures.extend(expect_case("invalid status", VALID_INDEX, {path: bad_status}, paths, "INCOMPLETE/COMPLETE"))
    complete_without_evidence = VALID_TODO.replace("INCOMPLETE", "COMPLETE").replace(
        "XHIGH_DESIGN_COMPLETED_AT:", "XHIGH_DESIGN_COMPLETED_AT: 2026-01-01"
    )
    complete_without_date = VALID_TODO.replace("INCOMPLETE", "COMPLETE").replace(
        "XHIGH_DESIGN_EVIDENCE:", "XHIGH_DESIGN_EVIDENCE: issue-comment"
    )
    failures.extend(expect_case(
        "complete without evidence",
        VALID_INDEX,
        {path: complete_without_evidence},
        paths,
        "証拠が空です",
    ))
    failures.extend(expect_case(
        "complete without completed date",
        VALID_INDEX,
        {path: complete_without_date},
        paths,
        "完了日が空です",
    ))
    failures.extend(expect_case(
        "missing stop gate",
        VALID_INDEX,
        {path: VALID_TODO.replace("停止ゲート", "確認欄")},
        paths,
        "停止ゲート",
    ))
    duplicate_index = VALID_INDEX + "- Issue #1: `work/todo/xhigh_sample_1.md`\n"
    failures.extend(expect_case("duplicate index", duplicate_index, todos, paths, "重複"))

    valid_queue = "コピー用prompt 単独で1本ずつ 並列\n" + REQUIRED_BOOTSTRAP_TEXT + "\n" + REQUIRED_PROMPT_TEXT + "\n1. Issue #1: `work/todo/xhigh_sample_1.md` — sample\n"
    queue_violations = validate_queue_text(valid_queue, {path}, paths)
    if queue_violations:
        failures.append(f"valid queue fixture: {queue_violations}")
    queue_missing = "# empty\n"
    if not any("TODO行がありません" in violation for violation in validate_queue_text(queue_missing, {path}, paths)):
        failures.append("empty queueを検出できません")
    queue_without_prompt = valid_queue.replace(REQUIRED_PROMPT_LINES[0] + "\n", "")
    if not any("コピー用prompt本文" in violation for violation in validate_queue_text(queue_without_prompt, {path}, paths)):
        failures.append("queueのprompt本文欠落を検出できません")
    queue_without_bootstrap = valid_queue.replace(REQUIRED_BOOTSTRAP_LINES[0] + "\n", "")
    if not any("起動手順" in violation for violation in validate_queue_text(queue_without_bootstrap, {path}, paths)):
        failures.append("queueの起動手順欠落を検出できません")
    queue_without_branch_freshness = valid_queue.replace(REQUIRED_BOOTSTRAP_LINES[3] + "\n", "")
    if not any("起動手順" in violation for violation in validate_queue_text(queue_without_branch_freshness, {path}, paths)):
        failures.append("queueの継続ブランチ追従手順欠落を検出できません")
    queue_without_guidance = "1. Issue #1: `work/todo/xhigh_sample_1.md` — sample\n"
    if not any("必須案内" in violation for violation in validate_queue_text(queue_without_guidance, {path}, paths)):
        failures.append("queue必須案内欠落を検出できません")
    queue_duplicate = valid_queue + "2. Issue #1: `work/todo/xhigh_sample_1.md` — duplicate\n"
    if not any("重複" in violation for violation in validate_queue_text(queue_duplicate, {path}, paths)):
        failures.append("queue重複を検出できません")
    queue_gap = valid_queue + "3. Issue #2: `work/todo/xhigh_sample_2.md` — gap\n"
    if not any("連番" in violation for violation in validate_queue_text(queue_gap, {path, "work/todo/xhigh_sample_2.md"}, paths | {"work/todo/xhigh_sample_2.md"})):
        failures.append("queue連番欠落を検出できません")

    duplicate_status = VALID_TODO.replace(
        "> XHIGH_DESIGN_COMPLETED_AT:",
        "> XHIGH_DESIGN_STATUS: COMPLETE\n> XHIGH_DESIGN_COMPLETED_AT:",
        1,
    )
    if todo_status(duplicate_status) != "INVALID_STATUS":
        failures.append("重複statusをqueue-status用判定で検出できません")

    second_path = "work/todo/xhigh_sample_2.md"
    queue_out_of_order = "コピー用prompt 単独で1本ずつ 並列\n" + REQUIRED_BOOTSTRAP_TEXT + "\n" + REQUIRED_PROMPT_TEXT + "\n2. Issue #2: `work/todo/xhigh_sample_2.md` — second\n1. Issue #1: `work/todo/xhigh_sample_1.md` — first\n"
    if not any("番号順" in violation for violation in validate_queue_text(queue_out_of_order, {path, second_path}, paths | {second_path})):
        failures.append("queue行の番号順乱れを検出できません")
    if failures:
        print("x-high design todo selftest FAILED:", file=sys.stderr)
        for failure in failures:
            print(f"- {failure}", file=sys.stderr)
        return 1
    print("x-high design todo selftest passed")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=("check", "selftest", "queue-status"))
    args = parser.parse_args()
    if args.command == "check":
        return run_check()
    if args.command == "queue-status":
        return run_queue_status()
    return run_selftest()


if __name__ == "__main__":
    raise SystemExit(main())
