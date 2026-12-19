#!/usr/bin/env python3
"""レビューchecklistのcheckbox本文と更新記録IDが相互に揃っているか検査する。"""

from __future__ import annotations

import argparse
import sys
from collections import Counter

from review_checklist_ids import (
    CHECKLIST,
    ITEM_RE,
    UPDATE_HEADING,
    checklist_body_items,
    item_sort_key,
    malformed_ranges_in_text,
    update_record_ids,
    update_record_rows,
)

SYNC_PREFIXES = "CDEU"
ALLOWED_RECORD_ONLY_IDS = frozenset()
ALLOWED_BODY_ONLY_IDS = frozenset()


def check_text(text: str) -> list[str]:
    """問題を日本語で返す。空listならPASS。"""
    violations: list[str] = []
    body_items = checklist_body_items(text)
    body_ids = [item.item_id for item in body_items]
    body_id_set = frozenset(body_ids)
    rows = update_record_rows(text)

    if not any(line.strip() == UPDATE_HEADING for line in text.splitlines()):
        violations.append("更新記録sectionがありません")
        return violations
    if not rows:
        violations.append("更新記録表がありません")
        return violations

    in_update_section = False
    for line_number, line in enumerate(text.splitlines(), start=1):
        if line.strip() == UPDATE_HEADING:
            in_update_section = True
            continue
        if in_update_section:
            match = ITEM_RE.match(line)
            if match:
                violations.append(f"{line_number}行目: {match.group(1)}は更新記録sectionの後にあるcheckbox項目です")

    for item_id, count in sorted(Counter(body_ids).items(), key=lambda pair: item_sort_key(pair[0])):
        if count > 1:
            violations.append(f"{item_id}: checkbox本文で重複しています")

    for row in rows:
        if row.column_count != 3:
            violations.append(f"{row.line_number}行目: 更新記録の列数が3ではありません")
        if not row.ids:
            violations.append(f"{row.line_number}行目: 更新記録の項目名からIDを読めません")
        for problem in malformed_ranges_in_text(row.first_cell):
            violations.append(f"{row.line_number}行目: {problem}")

    record_ids = update_record_ids(rows, SYNC_PREFIXES)
    missing = sorted(
        (
            item_id
            for item_id in record_ids
            if item_id not in body_id_set and item_id not in ALLOWED_RECORD_ONLY_IDS
        ),
        key=item_sort_key,
    )
    for item_id in missing:
        violations.append(f"{item_id}: 更新記録にありますがcheckbox本文にありません")

    body_only = sorted(
        (
            item_id
            for item_id in body_id_set
            if item_id[0] in SYNC_PREFIXES
            and item_id not in record_ids
            and item_id not in ALLOWED_BODY_ONLY_IDS
        ),
        key=item_sort_key,
    )
    for item_id in body_only:
        violations.append(f"{item_id}: checkbox本文にありますが更新記録にありません")
    return violations


def run_check() -> int:
    violations = check_text(CHECKLIST.read_text(encoding="utf-8"))
    if violations:
        print("review checklist sync FAILED:", file=sys.stderr)
        for violation in violations:
            print(f"- {violation}", file=sys.stderr)
        return 1
    print("review checklist sync OK")
    return 0


BASE_CHECKLIST = """# checklist

## D. 構造

- [ ] **D1 基盤はあるか**：x
- [ ] **D2 二件目はあるか**：x
- [ ] **D3 三件目はあるか**：x
- [ ] **D4 四件目はあるか**：x

## 更新記録

| 項目 | 由来 | 追加 |
|---|---|---|
| D1 基盤 | origin | 2026-01-01 |
| D2〜D4 範囲 | origin | 2026-01-01 |
"""


def expect_case(name: str, text: str, expected: str | None) -> list[str]:
    violations = check_text(text)
    failures: list[str] = []
    if expected is None and violations:
        failures.append(f"{name}: PASS予定なのに失敗: {violations[0]}")
    if expected is not None and not any(expected in violation for violation in violations):
        failures.append(f"{name}: {expected} を検出できません: {violations}")
    return failures


def run_selftest() -> int:
    failures: list[str] = []

    failures.extend(expect_case("valid fixture", BASE_CHECKLIST, None))

    missing_direct = BASE_CHECKLIST.replace("- [ ] **D2 二件目はあるか**：x\n", "")
    failures.extend(expect_case("direct missing id", missing_direct, "D2"))

    missing_range_middle = BASE_CHECKLIST.replace("- [ ] **D3 三件目はあるか**：x\n", "")
    failures.extend(expect_case("range middle missing id", missing_range_middle, "D3"))

    japanese_range = BASE_CHECKLIST.replace(
        "| D2〜D4 範囲 | origin | 2026-01-01 |",
        "| D2〜D4の本文復元 | origin | 2026-01-01 |",
    ).replace("- [ ] **D3 三件目はあるか**：x\n", "")
    failures.extend(expect_case("Japanese suffix after range end", japanese_range, "D3"))

    japanese_direct = BASE_CHECKLIST.replace(
        "| D1 基盤 | origin | 2026-01-01 |",
        "| D1の基盤 | origin | 2026-01-01 |",
    ).replace("- [ ] **D1 基盤はあるか**：x\n", "")
    failures.extend(expect_case("Japanese suffix after direct id", japanese_direct, "D1"))

    ascii_range = BASE_CHECKLIST.replace(
        "| D2〜D4 範囲 | origin | 2026-01-01 |",
        "| D2-D4 範囲 | origin | 2026-01-01 |",
    ).replace("- [ ] **D3 三件目はあるか**：x\n", "")
    failures.extend(expect_case("ASCII hyphen range middle missing id", ascii_range, "D3"))

    combined = BASE_CHECKLIST.replace(
        "| D2〜D4 範囲 | origin | 2026-01-01 |",
        "| D2 二件目、D3 三件目、D4 四件目 | origin | 2026-01-01 |",
    ).replace("- [ ] **D3 三件目はあるか**：x\n", "")
    failures.extend(expect_case("combined missing id", combined, "D3"))

    mixed_row = BASE_CHECKLIST.replace(
        "- [ ] **D1 基盤はあるか**：x\n",
        "- [ ] **C1 複合一件目**：x\n- [ ] **C2 複合二件目**：x\n- [ ] **D1 基盤はあるか**：x\n",
    ).replace(
        "| D2〜D4 範囲 | origin | 2026-01-01 |",
        "| D2〜D3・C1/C2、D4 複合 | origin | 2026-01-01 |",
    ).replace("- [ ] **C2 複合二件目**：x\n", "")
    failures.extend(expect_case("mixed range slash comma row", mixed_row, "C2"))

    cross_prefix_range = BASE_CHECKLIST.replace(
        "- [ ] **D4 四件目はあるか**：x\n",
        "- [ ] **D4 四件目はあるか**：x\n- [ ] **E3 端点だけの項目**：x\n",
    ).replace(
        "| D2〜D4 範囲 | origin | 2026-01-01 |",
        "| D2〜D4 範囲 | origin | 2026-01-01 |\n| D2〜E3 不正な範囲 | origin | 2026-01-01 |",
    )
    failures.extend(expect_case("cross-prefix range", cross_prefix_range, "prefix"))

    descending_range = BASE_CHECKLIST.replace(
        "| D2〜D4 範囲 | origin | 2026-01-01 |",
        "| D2〜D4 範囲 | origin | 2026-01-01 |\n| D3〜D2 逆順の範囲 | origin | 2026-01-01 |",
    )
    failures.extend(expect_case("descending range", descending_range, "開始が終了より大きい"))

    ui_missing = BASE_CHECKLIST.replace(
        "| D2〜D4 範囲 | origin | 2026-01-01 |",
        "| D2〜D4 範囲 | origin | 2026-01-01 |\n| U1 UI本文欠落 | origin | 2026-01-01 |",
    )
    failures.extend(expect_case("UI missing id", ui_missing, "U1"))

    reverse_only = BASE_CHECKLIST.replace(
        "- [ ] **D4 四件目はあるか**：x\n",
        "- [ ] **D4 四件目はあるか**：x\n- [ ] **D9 本文だけの項目**：x\n",
    )
    failures.extend(expect_case("body-only item", reverse_only, "D9"))

    escaped_pipe = BASE_CHECKLIST.replace(
        "| D1 基盤 | origin | 2026-01-01 |",
        "| D1 基盤 | origin \\| still one cell | 2026-01-01 |",
    )
    failures.extend(expect_case("escaped pipe stays inside a cell", escaped_pipe, None))

    malformed = BASE_CHECKLIST.replace(
        "| D1 基盤 | origin | 2026-01-01 |",
        "| D1 基盤 | origin |",
    )
    failures.extend(expect_case("malformed update row", malformed, "列数"))

    no_id = BASE_CHECKLIST.replace(
        "| D2〜D4 範囲 | origin | 2026-01-01 |",
        "| D2〜D4 範囲 | origin | 2026-01-01 |\n| 基盤 | origin | 2026-01-01 |",
    )
    failures.extend(expect_case("row without id", no_id, "IDを読めません"))

    duplicated = BASE_CHECKLIST.replace(
        "- [ ] **D2 二件目はあるか**：x\n",
        "- [ ] **D2 二件目はあるか**：x\n- [ ] **D2 重複はあるか**：x\n",
    )
    failures.extend(expect_case("duplicate body id", duplicated, "重複"))

    post_update_item = BASE_CHECKLIST + "\n- [ ] **D5 後置項目**：x\n"
    failures.extend(expect_case("checkbox item after update record", post_update_item, "更新記録sectionの後"))

    without_update_section = BASE_CHECKLIST.split("## 更新記録", 1)[0]
    failures.extend(expect_case("missing update section", without_update_section, "更新記録section"))

    without_update_table = BASE_CHECKLIST.split("| 項目 |", 1)[0]
    failures.extend(expect_case("missing update table", without_update_table, "更新記録表"))

    if failures:
        print("review checklist sync selftest FAILED:", file=sys.stderr)
        for failure in failures:
            print(f"- {failure}", file=sys.stderr)
        return 1
    print("review checklist sync selftest OK")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=("check", "selftest"), nargs="?", default="check")
    args = parser.parse_args()
    return run_selftest() if args.mode == "selftest" else run_check()


if __name__ == "__main__":
    raise SystemExit(main())
