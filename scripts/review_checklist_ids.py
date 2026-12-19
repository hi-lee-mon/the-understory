#!/usr/bin/env python3
"""review_checklist.md のcheckbox本文と更新記録IDを読む共通部品。"""

from __future__ import annotations

import re
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CHECKLIST = ROOT / "work" / "scrum" / "review_checklist.md"

ITEM_RE = re.compile(r"^- \[ \] \*\*([CDEU]\d+[a-z]?)\s*([^*]+)\*\*")
ID_RE = re.compile(r"(?<![A-Za-z0-9])([CDEU]\d+[a-z]?)(?![A-Za-z0-9])")
RANGE_RE = re.compile(r"(?<![A-Za-z0-9])([CDEU])(\d+)[〜~–—-](?:\1)?(\d+)(?![A-Za-z0-9])")
RANGE_LIKE_RE = re.compile(r"(?<![A-Za-z0-9])([CDEU])(\d+)[〜~–—-]([CDEU])?(\d+)(?![A-Za-z0-9])")
UPDATE_HEADING = "## 更新記録"


@dataclass(frozen=True)
class BodyItem:
    line_number: int
    item_id: str
    title: str
    line: str


@dataclass(frozen=True)
class UpdateRecordRow:
    line_number: int
    first_cell: str
    origin: str
    added: str
    ids: frozenset[str]
    column_count: int


def item_sort_key(item_id: str) -> tuple[int, int, str]:
    match = re.fullmatch(r"([CDEU])(\d+)([a-z]?)", item_id)
    if not match:
        return (99, 9999, item_id)
    prefix_order = {"C": 0, "D": 1, "E": 2, "U": 3}
    return (prefix_order[match.group(1)], int(match.group(2)), match.group(3))


def expand_ids_in_text(text: str) -> frozenset[str]:
    ids = set(ID_RE.findall(text))
    for match in RANGE_RE.finditer(text):
        prefix = match.group(1)
        start = int(match.group(2))
        end = int(match.group(3))
        if start <= end:
            ids.update(f"{prefix}{number}" for number in range(start, end + 1))
    return frozenset(ids)


def malformed_ranges_in_text(text: str) -> list[str]:
    problems: list[str] = []
    for match in RANGE_LIKE_RE.finditer(text):
        prefix = match.group(1)
        start = int(match.group(2))
        end_prefix = match.group(3) or prefix
        end = int(match.group(4))
        if end_prefix != prefix:
            problems.append(f"{match.group(0)}: 範囲のprefixが揃っていません")
        elif start > end:
            problems.append(f"{match.group(0)}: 範囲の開始が終了より大きいです")
    return problems


def checklist_body_items(text: str) -> list[BodyItem]:
    items: list[BodyItem] = []
    for line_number, line in enumerate(text.splitlines(), start=1):
        if line.strip() == UPDATE_HEADING:
            break
        match = ITEM_RE.match(line)
        if match:
            items.append(BodyItem(line_number, match.group(1), match.group(2).strip(), line))
    return items


def update_record_rows(text: str) -> list[UpdateRecordRow]:
    rows: list[UpdateRecordRow] = []
    in_update_section = False
    in_table = False
    for line_number, line in enumerate(text.splitlines(), start=1):
        if line.strip() == UPDATE_HEADING:
            in_update_section = True
            continue
        if not in_update_section:
            continue
        if line.startswith("| 項目 |"):
            in_table = True
            continue
        if not in_table:
            continue
        if not line.startswith("|"):
            break
        if line.startswith("|---"):
            continue
        cells = [cell.strip() for cell in re.split(r"(?<!\\)\|", line.strip().strip("|"))]
        first_cell = cells[0] if cells else ""
        rows.append(
            UpdateRecordRow(
                line_number=line_number,
                first_cell=first_cell,
                origin=cells[1] if len(cells) > 1 else "",
                added=cells[2] if len(cells) > 2 else "",
                ids=expand_ids_in_text(first_cell),
                column_count=len(cells),
            )
        )
    return rows


def update_record_ids(rows: list[UpdateRecordRow], prefixes: str = "CDEU") -> frozenset[str]:
    return frozenset(
        item_id
        for row in rows
        for item_id in row.ids
        if item_id[0] in prefixes
    )
