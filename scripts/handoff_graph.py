#!/usr/bin/env python3
"""Generate and validate the handoff graph.

The node Markdown files are the source of truth. STATE.md and
work/handoff/INDEX.md are generated views.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from dataclasses import dataclass
from datetime import date, datetime
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
NODES_DIR = ROOT / "work" / "handoff" / "nodes"
INDEX_PATH = ROOT / "work" / "handoff" / "INDEX.md"
STATE_PATH = ROOT / "STATE.md"

NODE_ID_RE = re.compile(r"^HG-\d{4}$")
FILENAME_RE = re.compile(r"^(HG-\d{4})-[a-z0-9-]+\.md$")

REQUIRED_STRING_FIELDS = ("id", "title", "type", "status", "canonicality", "truth", "updated", "summary")
VALID_TYPES = {
    "orientation",
    "phase",
    "workflow",
    "workstream",
    "decision",
    "issue",
    "implementation",
    "verification",
    "risk",
    "audit",
    "handoff",
    "archive",
    "canon",
    "release",
}
VALID_STATUSES = {"active", "pending", "blocked", "completed", "archived", "superseded"}
VALID_CANONICALITY = {"canon", "operational", "evidence", "ephemeral"}
VALID_TRUTH = {"node", "docs", "github", "external"}
VALID_RELS = {
    "part_of",
    "depends_on",
    "implements",
    "verifies",
    "supersedes",
    "archived_from",
    "tracks",
    "references",
    "blocks",
    "next",
}
QUICK_SECTIONS = ("現在有効な前提", "残リスク", "次の行動")
QUICK_LINE_LIMIT = 180
SETTLED_STATUSES = {"completed", "archived", "superseded"}
PRIORITY_TYPES = {"workflow", "workstream", "implementation", "verification", "audit", "release", "decision"}


def is_actionable_node(node: "Node") -> bool:
    return (
        node.get("type") in PRIORITY_TYPES
        and node.get("status") in {"active", "pending", "blocked"}
        and node.get("standing") is not True
    )


@dataclass
class Node:
    path: Path
    meta: dict
    body: str

    @property
    def rel_path(self) -> str:
        return self.path.relative_to(ROOT).as_posix()

    def get(self, key, default=None):
        return self.meta.get(key, default)


def parse_date(value: str) -> date | None:
    try:
        return datetime.strptime(value, "%Y-%m-%d").date()
    except (TypeError, ValueError):
        return None


def parse_node(path: Path) -> tuple[Node | None, list[str]]:
    errors: list[str] = []
    text = path.read_text(encoding="utf-8")
    lines = text.splitlines()
    if len(lines) < 3 or lines[0].strip() != "---":
        return None, [f"{path}: missing opening JSON frontmatter delimiter"]
    try:
        end = lines[1:].index("---") + 1
    except ValueError:
        return None, [f"{path}: missing closing JSON frontmatter delimiter"]
    raw_meta = "\n".join(lines[1:end])
    try:
        meta = json.loads(raw_meta)
    except json.JSONDecodeError as exc:
        return None, [f"{path}: invalid JSON frontmatter: {exc}"]
    if not isinstance(meta, dict):
        return None, [f"{path}: frontmatter must be a JSON object"]
    body = "\n".join(lines[end + 1 :]).strip() + "\n"
    return Node(path=path, meta=meta, body=body), errors


def lines_outside_code_fences(lines: list[str]) -> list[str]:
    """Markdown lines outside triple-backtick/tilde fences, enough for heading scans."""
    visible: list[str] = []
    in_fence = False
    fence_marker = ""
    for line in lines:
        stripped = line.lstrip()
        marker = ""
        if stripped.startswith("```"):
            marker = "```"
        elif stripped.startswith("~~~"):
            marker = "~~~"
        if marker:
            if not in_fence:
                in_fence = True
                fence_marker = marker
            elif marker == fence_marker:
                in_fence = False
                fence_marker = ""
            continue
        if not in_fence:
            visible.append(line)
    return visible


def extract_quick_sections(body: str) -> dict[str, list[str]] | None:
    """Return the fixed quick-read sections when they are exactly at the body head."""
    lines = body.splitlines()
    cursor = 0
    while cursor < len(lines) and not lines[cursor].strip():
        cursor += 1
    if cursor >= len(lines) or not lines[cursor].startswith("# "):
        return None
    cursor += 1
    sections: dict[str, list[str]] = {}
    for expected in QUICK_SECTIONS:
        while cursor < len(lines) and not lines[cursor].strip():
            cursor += 1
        if cursor >= len(lines) or lines[cursor] != f"## {expected}":
            return None
        cursor += 1
        content: list[str] = []
        while cursor < len(lines) and not lines[cursor].startswith("## "):
            content.append(lines[cursor])
            cursor += 1
        sections[expected] = content
    return sections


def validate_quick_sections(node: Node) -> list[str]:
    rel = node.rel_path
    if not node.body.strip():
        return []
    sections = extract_quick_sections(node.body)
    expected = " -> ".join(f"## {name}" for name in QUICK_SECTIONS)
    if sections is None:
        return [f"{rel}: Markdown body must start with {expected} immediately after the title"]
    errors: list[str] = []
    body_lines = lines_outside_code_fences(node.body.splitlines())
    for section in QUICK_SECTIONS:
        count = sum(1 for line in body_lines if line == f"## {section}")
        if count != 1:
            errors.append(f"{rel}: `{section}` must appear exactly once")
    for section, lines in sections.items():
        meaningful = [line for line in lines if line.strip()]
        if not any(line.startswith("- ") and line[2:].strip() for line in meaningful):
            errors.append(f"{rel}: `{section}` must contain at least one non-empty bullet")
        for line in meaningful:
            if not line.startswith("- ") or not line[2:].strip():
                errors.append(f"{rel}: `{section}` must contain non-empty bullets only; use details sections below for prose")
                break
    return errors


def quick_line_length_errors(node: Node) -> list[str]:
    """Quick-read bullets are for restart decisions, not completion logs."""
    if node.get("type") == "archive":
        return []
    sections = extract_quick_sections(node.body)
    if sections is None:
        return []
    errors: list[str] = []
    for section, lines in sections.items():
        for line in lines:
            if not line.startswith("- "):
                continue
            content = line[2:].strip()
            if len(content) > QUICK_LINE_LIMIT:
                errors.append(
                    f"{node.rel_path}: `{section}` bullet must be at most {QUICK_LINE_LIMIT} characters "
                    f"({len(content)}); move details below the quick sections"
                )
    return errors


def validate_node(node: Node) -> list[str]:
    errors: list[str] = []
    meta = node.meta
    rel = node.rel_path

    for field in REQUIRED_STRING_FIELDS:
        if not isinstance(meta.get(field), str) or not meta.get(field):
            errors.append(f"{rel}: required string field `{field}` is missing or empty")

    node_id = meta.get("id", "")
    if not isinstance(node_id, str) or not NODE_ID_RE.match(node_id):
        errors.append(f"{rel}: id must match HG-0000")
    filename_match = FILENAME_RE.match(node.path.name)
    if not filename_match:
        errors.append(f"{rel}: filename must be `<id>-<slug>.md`")
    elif node_id and filename_match.group(1) != node_id:
        errors.append(f"{rel}: filename id `{filename_match.group(1)}` does not match frontmatter id `{node_id}`")

    for field, valid in (
        ("type", VALID_TYPES),
        ("status", VALID_STATUSES),
        ("canonicality", VALID_CANONICALITY),
        ("truth", VALID_TRUTH),
    ):
        if meta.get(field) not in valid:
            errors.append(f"{rel}: `{field}` must be one of {sorted(valid)}")

    if parse_date(meta.get("updated", "")) is None:
        errors.append(f"{rel}: `updated` must be YYYY-MM-DD")
    if "review_after" in meta and parse_date(meta.get("review_after", "")) is None:
        errors.append(f"{rel}: `review_after` must be YYYY-MM-DD")

    summary = meta.get("summary", "")
    if isinstance(summary, str):
        if len(summary) > 220:
            errors.append(f"{rel}: summary must be at most 220 characters")
        if "\n" in summary:
            errors.append(f"{rel}: summary must be one line")

    if "priority" in meta and not isinstance(meta["priority"], int):
        errors.append(f"{rel}: `priority` must be an integer when present")

    if "standing" in meta and not isinstance(meta["standing"], bool):
        errors.append(f"{rel}: `standing` must be a boolean when present")

    if "external_blocker" in meta:
        external_blocker = meta["external_blocker"]
        if not isinstance(external_blocker, str) or not external_blocker.strip():
            errors.append(f"{rel}: `external_blocker` must be a non-empty string when present")
        if meta.get("status") != "blocked":
            errors.append(f"{rel}: `external_blocker` is only valid on blocked nodes")

    for list_field in ("issues", "prs"):
        if list_field in meta:
            value = meta[list_field]
            if not isinstance(value, list) or not all(isinstance(item, int) for item in value):
                errors.append(f"{rel}: `{list_field}` must be a list of integers")

    if "refs" in meta:
        value = meta["refs"]
        if not isinstance(value, list) or not all(isinstance(item, str) and item for item in value):
            errors.append(f"{rel}: `refs` must be a list of non-empty strings")

    links = meta.get("links", [])
    if not isinstance(links, list):
        errors.append(f"{rel}: `links` must be a list")
    else:
        seen_links = set()
        for index, link in enumerate(links):
            prefix = f"{rel}: links[{index}]"
            if not isinstance(link, dict):
                errors.append(f"{prefix} must be an object")
                continue
            if link.get("rel") not in VALID_RELS:
                errors.append(f"{prefix}.rel must be one of {sorted(VALID_RELS)}")
            target = link.get("target")
            if not isinstance(target, str) or not NODE_ID_RE.match(target):
                errors.append(f"{prefix}.target must be a node id")
            elif target == node_id:
                errors.append(f"{prefix} must not link to itself")
            key = (link.get("rel"), target)
            if key in seen_links:
                errors.append(f"{prefix} duplicates rel/target")
            seen_links.add(key)

    if not node.body.strip():
        errors.append(f"{rel}: Markdown body must not be empty")
    errors.extend(validate_quick_sections(node))
    errors.extend(quick_line_length_errors(node))

    return errors


def load_nodes() -> tuple[dict[str, Node], list[str]]:
    errors: list[str] = []
    nodes: dict[str, Node] = {}
    if not NODES_DIR.exists():
        return {}, [f"{NODES_DIR}: nodes directory does not exist"]
    for path in sorted(NODES_DIR.glob("HG-*.md")):
        node, parse_errors = parse_node(path)
        errors.extend(parse_errors)
        if node is None:
            continue
        node_id = node.meta.get("id")
        if isinstance(node_id, str) and node_id:
            if node_id in nodes:
                errors.append(f"{node.rel_path}: duplicate node id `{node_id}` also used by {nodes[node_id].rel_path}")
            else:
                nodes[node_id] = node
        errors.extend(validate_node(node))

    for node in nodes.values():
        for link in node.get("links", []):
            target = link.get("target")
            if isinstance(target, str) and NODE_ID_RE.match(target) and target not in nodes:
                errors.append(f"{node.rel_path}: missing link target `{target}`")
    errors.extend(stale_next_errors(nodes))
    errors.extend(blocked_dependency_errors(nodes))

    extra_files = [p for p in sorted(NODES_DIR.glob("*.md")) if not FILENAME_RE.match(p.name)]
    for path in extra_files:
        errors.append(f"{path.relative_to(ROOT)}: node filename must match HG-0000-slug.md")

    return nodes, errors


def blocked_dependency_errors(nodes: dict[str, Node]) -> list[str]:
    """A blocked node must name either an unresolved depends_on or an external blocker."""
    errors: list[str] = []
    for node in nodes.values():
        if node.get("status") != "blocked":
            continue
        dependency_ids = [link.get("target") for link in node.get("links", []) if link.get("rel") == "depends_on"]
        unresolved = []
        for target_id in dependency_ids:
            target = nodes.get(target_id)
            if target is not None and target.get("status") not in SETTLED_STATUSES:
                unresolved.append(target_id)
        if unresolved:
            continue
        external_blocker = node.get("external_blocker")
        if isinstance(external_blocker, str) and external_blocker.strip():
            continue
        if dependency_ids:
            errors.append(
                f"{node.rel_path}: blocked node has no unresolved depends_on targets; "
                "unblock it or record external_blocker"
            )
        else:
            errors.append(
                f"{node.rel_path}: blocked node has neither depends_on nor external_blocker; "
                "record why it is blocked"
            )
    return errors


def stale_next_errors(nodes: dict[str, Node]) -> list[str]:
    """`next` on an actionable node must not point at a settled node."""
    errors: list[str] = []
    settled = {"completed", "archived", "superseded"}
    actionable = {"active", "pending", "blocked"}
    for node in nodes.values():
        if node.get("status") not in actionable:
            continue
        for link in node.get("links", []):
            if link.get("rel") != "next":
                continue
            target = nodes.get(link.get("target"))
            if target is not None and target.get("status") in settled:
                errors.append(
                    f"{node.rel_path}: actionable node `next` points to settled node `{target.get('id')}`"
                )
    return errors


def graph_warnings(nodes: dict[str, Node]) -> list[str]:
    warnings: list[str] = []
    incoming = {node_id: 0 for node_id in nodes}
    outgoing = {node_id: 0 for node_id in nodes}
    for node in nodes.values():
        for link in node.get("links", []):
            target = link.get("target")
            if target in nodes:
                incoming[target] += 1
                outgoing[node.get("id")] += 1
    today = date.today()
    for node in nodes.values():
        node_id = node.get("id")
        if incoming[node_id] == 0 and outgoing[node_id] == 0 and node.get("type") != "orientation":
            warnings.append(f"{node.rel_path}: orphan node (no incoming or outgoing graph links)")
        review_after = parse_date(node.get("review_after", ""))
        if node.get("status") in {"active", "pending", "blocked"} and review_after and review_after < today:
            warnings.append(f"{node.rel_path}: review_after {review_after} is overdue")
    return warnings


def esc(value) -> str:
    return str(value).replace("|", "\\|").replace("\n", " ")


def node_link(node: Node, *, from_index: bool = False) -> str:
    href = f"nodes/{node.path.name}" if from_index else node.rel_path
    return f"[{node.get('id')}]({href})"


def refs_text(node: Node) -> str:
    parts: list[str] = []
    if node.get("issues"):
        parts.append("Issue " + "/".join(f"#{n}" for n in node.get("issues", [])))
    if node.get("prs"):
        parts.append("PR " + "/".join(f"#{n}" for n in node.get("prs", [])))
    return "、".join(parts)


def links_text(node: Node) -> str:
    return " ".join(f"{link.get('rel')}→{link.get('target')}" for link in node.get("links", []))


def sorted_nodes(nodes: dict[str, Node]) -> list[Node]:
    return sorted(nodes.values(), key=lambda n: (n.get("priority", 9999), n.get("id")))


def generate_index(nodes: dict[str, Node]) -> str:
    lines = [
        "# Handoff Graph Index",
        "",
        "<!-- GENERATED FILE: do not edit directly. Edit work/handoff/nodes/ and run `python3 scripts/handoff_graph.py generate`. -->",
        "",
        "正本は `work/handoff/nodes/`。この索引は必要なノードを選ぶための生成ビュー。個別nodeの再開判断は `python3 scripts/handoff_graph.py brief HG-0108` で固定3項目だけを先に読む。",
        "",
    ]
    statuses = ("active", "pending", "blocked", "completed", "archived", "superseded")
    labels = {
        "active": "Active",
        "pending": "Pending",
        "blocked": "Blocked",
        "completed": "Completed",
        "archived": "Archive",
        "superseded": "Superseded",
    }
    for status in statuses:
        group = [n for n in sorted_nodes(nodes) if n.get("status") == status]
        if not group:
            continue
        lines.extend([
            f"## {labels[status]}",
            "",
            "| ID | type | priority | summary | refs | links |",
            "|---|---|---:|---:|---|---|",
        ])
        for node in group:
            lines.append(
                f"| {node_link(node, from_index=True)} | {esc(node.get('type'))} | {node.get('priority', '')} | {esc(node.get('summary'))} | {esc(refs_text(node))} | {esc(links_text(node))} |"
            )
        lines.append("")
    return "\n".join(lines).rstrip() + "\n"


def generate_state(nodes: dict[str, Node]) -> str:
    def by_type_status(type_name: str, statuses: set[str]) -> list[Node]:
        return [n for n in sorted_nodes(nodes) if n.get("type") == type_name and n.get("status") in statuses]

    latest = max((parse_date(n.get("updated")) for n in nodes.values() if parse_date(n.get("updated"))), default=date.today())
    lines = [
        "# STATE.md — 引き継ぎブリーフ（生成ビュー）",
        "",
        "<!-- GENERATED FILE: do not edit directly. Edit or add a node in work/handoff/nodes/ and run `python3 scripts/handoff_graph.py generate`. -->",
        "",
        f"最終更新：{latest.isoformat()}",
        "",
        "## 使い方",
        "- 正本は `work/handoff/nodes/` のノード群。STATE.md は読みやすい生成ビュー。",
        "- セッション開始時はこのファイルを読み、担当範囲に関係するノードだけを `work/handoff/INDEX.md` から辿る。node詳細を開く前に `python3 scripts/handoff_graph.py brief HG-0108` で固定3項目を読める。",
        "- セッション終了時はノードを追加/更新し、`python3 scripts/handoff_graph.py generate` を実行してSTATEと索引を再生成し、`check`/`selftest` を通す。",
        "",
        "## 現在のフェーズ",
    ]

    phase_nodes = by_type_status("phase", {"active"})
    if phase_nodes:
        for node in phase_nodes:
            lines.append(f"- {node_link(node)} {esc(node.get('summary'))}")
    else:
        lines.append("- 未設定")

    lines.extend(["", "## プロジェクト概要"])
    orientation = by_type_status("orientation", {"active", "completed"})
    if orientation:
        for node in orientation[:3]:
            lines.append(f"- {node_link(node)} {esc(node.get('summary'))}")
    else:
        lines.append("- 未設定")

    standing = [
        n
        for n in sorted_nodes(nodes)
        if n.get("standing") is True and n.get("status") == "active"
    ]
    if standing:
        lines.extend(["", "## 常時参照"])
        for node in standing:
            lines.append(f"- {node_link(node)} {esc(node.get('summary'))}")

    actionable = [n for n in sorted_nodes(nodes) if is_actionable_node(n)]

    def format_node(node: Node) -> str:
        refs = refs_text(node)
        suffix = f"（{refs}）" if refs else ""
        return f"{node_link(node)} {esc(node.get('summary'))}{suffix}"

    active_now = [n for n in actionable if n.get("status") == "active"]
    pending = [n for n in actionable if n.get("status") == "pending"]
    blocked = [n for n in actionable if n.get("status") == "blocked"]

    lines.extend(["", "## 現在の作業"])
    if active_now:
        for node in active_now:
            lines.append(f"- {format_node(node)}")
    else:
        lines.append("- なし")

    lines.extend(["", "## 次に進める順序"])
    if pending:
        for index, node in enumerate(pending[:12], 1):
            lines.append(f"{index}. {format_node(node)}")
    else:
        lines.append("1. 未設定")

    parked = pending[12:]
    if parked:
        lines.extend(["", "## 保留・低優先"])
        for node in parked:
            lines.append(f"- {format_node(node)}")

    if blocked:
        lines.extend(["", "## 未決事項・ブロック中"])
        for node in blocked:
            lines.append(f"- {format_node(node)}")

    lines.extend(["", "## 直近の変更"])
    completed = sorted(
        [n for n in nodes.values() if n.get("status") == "completed"],
        key=lambda n: (n.get("updated", ""), n.get("id")),
        reverse=True,
    )
    if completed:
        for node in completed[:10]:
            refs = refs_text(node)
            suffix = f"（{refs}）" if refs else ""
            lines.append(f"- {node_link(node)} {esc(node.get('summary'))}{suffix}")
    else:
        lines.append("- なし")

    archives = [n for n in sorted_nodes(nodes) if n.get("type") == "archive"]
    if archives:
        lines.extend(["", "## 大きい履歴アーカイブ"])
        for node in archives:
            lines.append(f"- {node_link(node)} {esc(node.get('summary'))}")

    lines.extend([
        "",
        "## 検証",
        "- 構造検証：`python3 scripts/handoff_graph.py validate`",
        "- 生成物一致：`python3 scripts/handoff_graph.py check`",
        "- 先頭3項目selftest：`python3 scripts/handoff_graph.py selftest`",
    ])
    return "\n".join(lines).rstrip() + "\n"


def markdown_link_errors(path: Path) -> list[str]:
    if not path.exists():
        return [f"{path.relative_to(ROOT)}: file does not exist"]
    errors: list[str] = []
    text = path.read_text(encoding="utf-8")
    for href in re.findall(r"\[[^\]]+\]\(([^)]+)\)", text):
        if "://" in href or href.startswith("#") or href.startswith("mailto:"):
            continue
        target = href.split("#", 1)[0]
        if not target:
            continue
        if not (path.parent / target).exists():
            errors.append(f"{path.relative_to(ROOT)}: broken markdown link `{href}`")
    return errors


def write_or_check(path: Path, content: str, check: bool) -> bool:
    if check:
        current = path.read_text(encoding="utf-8") if path.exists() else ""
        return current == content
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")
    return True



def format_brief(node: Node) -> str:
    sections = extract_quick_sections(node.body) or {name: [] for name in QUICK_SECTIONS}
    refs = refs_text(node)
    lines = [
        f"# {node.get('id')} {node.get('title')}",
        "",
        f"- status: {node.get('status')} / type: {node.get('type')} / updated: {node.get('updated')}",
        f"- summary: {node.get('summary')}",
        f"- node: {node.rel_path}",
    ]
    if refs:
        lines.append(f"- issue_pr: {refs}")
    detail_refs = node.get("refs", [])
    if detail_refs:
        lines.append(f"- detail_refs: {', '.join(detail_refs)}")
    graph_links = links_text(node)
    if graph_links:
        lines.append(f"- links: {graph_links}")
    for section in QUICK_SECTIONS:
        lines.extend(["", f"## {section}"])
        content = [line for line in sections.get(section, []) if line.strip()]
        lines.extend(content or ["- （未記入）"])
    return "\n".join(lines).rstrip()


def command_brief(args: list[str]) -> int:
    nodes, errors = load_nodes()
    if errors:
        for error in errors:
            print(f"error: {error}")
        return 1
    selected: list[Node] = []
    seen: set[str] = set()
    for token in args:
        matches: list[Node]
        if token in VALID_STATUSES:
            matches = [n for n in sorted_nodes(nodes) if n.get("status") == token]
        elif token == "actionable":
            matches = [n for n in sorted_nodes(nodes) if is_actionable_node(n)]
        elif token in nodes:
            matches = [nodes[token]]
        else:
            print(f"error: unknown node id or selector `{token}`")
            return 2
        for node in matches:
            node_id = node.get("id")
            if node_id not in seen:
                selected.append(node)
                seen.add(node_id)
    if not selected:
        print("error: specify at least one node id, or active/pending/blocked/actionable")
        return 2
    print("\n\n---\n\n".join(format_brief(node) for node in selected))
    return 0


def _selftest_node(body: str) -> Node:
    return Node(
        path=ROOT / "work" / "handoff" / "nodes" / "HG-9999-test.md",
        meta={
            "id": "HG-9999",
            "title": "selftest",
            "type": "implementation",
            "status": "active",
            "canonicality": "operational",
            "truth": "node",
            "updated": "2026-12-15",
            "summary": "selftest node",
            "refs": ["docs/example.md"],
        },
        body=body,
    )


def command_selftest() -> int:
    valid_body = """# selftest

## 現在有効な前提
- premise

## 残リスク
- risk

## 次の行動
- action

## 要点

detail-only-text
"""
    failures: list[str] = []
    valid_node = _selftest_node(valid_body)
    if validate_node(valid_node):
        failures.append("valid quick sections unexpectedly fail validation")
    fenced_mention = valid_body + "\n```markdown\n## 残リスク\n- sample\n```\n"
    if validate_node(_selftest_node(fenced_mention)):
        failures.append("quick section heading inside a code fence must not count as a duplicate")
    sections = extract_quick_sections(valid_body)
    if not sections or sections["残リスク"] != ["- risk", ""]:
        failures.append("quick section extraction does not preserve the expected section content")
    brief = format_brief(valid_node)
    if "detail-only-text" in brief or "## 要点" in brief:
        failures.append("brief leaks detail sections")
    for needle in ("premise", "risk", "action", "work/handoff/nodes/HG-9999-test.md", "docs/example.md"):
        if needle not in brief:
            failures.append(f"brief misses {needle}")

    missing = valid_body.replace("## 残リスク\n- risk\n\n", "")
    wrong_order = valid_body.replace("## 残リスク", "## 次の行動", 1).replace("## 次の行動\n- action", "## 残リスク\n- action", 1)
    empty = valid_body.replace("- risk\n", "")
    prose_before = valid_body.replace("## 現在有効な前提", "前置き\n\n## 現在有効な前提", 1)
    prose_inside = valid_body.replace("- risk", "- risk\n箇条書きでない説明", 1)
    empty_extra_bullet = valid_body.replace("- risk", "- risk\n- ", 1)
    duplicate_section = valid_body + "\n## 残リスク\n- duplicated\n"
    missing_title = valid_body.replace("# selftest\n\n", "", 1)
    stale_source = _selftest_node(valid_body)
    stale_source.meta["links"] = [{"rel": "next", "target": "HG-9998"}]
    stale_target = _selftest_node(valid_body)
    stale_target.meta = dict(stale_target.meta, id="HG-9998", status="completed")
    stale_target.path = ROOT / "work" / "handoff" / "nodes" / "HG-9998-test.md"
    if not stale_next_errors({"HG-9999": stale_source, "HG-9998": stale_target}):
        failures.append("actionable next pointing to completed node does not fail validation")
    stale_source.meta["status"] = "completed"
    if stale_next_errors({"HG-9999": stale_source, "HG-9998": stale_target}):
        failures.append("historical next chain on completed nodes must remain valid")
    actionable_probe = _selftest_node(valid_body)
    if not is_actionable_node(actionable_probe):
        failures.append("active implementation node must be actionable")
    actionable_probe.meta["standing"] = True
    if is_actionable_node(actionable_probe):
        failures.append("standing reference node must not be actionable")
    actionable_probe.meta["standing"] = False
    actionable_probe.meta["status"] = "completed"
    if is_actionable_node(actionable_probe):
        failures.append("completed node must not be actionable")

    long_line = "あ" * 181
    long_quick = valid_body.replace("- premise", f"- {long_line}", 1)
    if not validate_node(_selftest_node(long_quick)):
        failures.append("quick bullet over 180 characters does not fail validation")
    archived_long = _selftest_node(long_quick)
    archived_long.meta["type"] = "archive"
    if validate_node(archived_long):
        failures.append("archive node must be exempt from quick line length validation")

    settled_target = _selftest_node(valid_body)
    settled_target.meta = dict(settled_target.meta, id="HG-9998", status="completed")
    settled_target.path = ROOT / "work" / "handoff" / "nodes" / "HG-9998-test.md"
    blocked_node = _selftest_node(valid_body)
    blocked_node.meta["status"] = "blocked"
    blocked_node.meta["links"] = [{"rel": "depends_on", "target": "HG-9998"}]
    if not blocked_dependency_errors({"HG-9999": blocked_node, "HG-9998": settled_target}):
        failures.append("blocked node whose depends_on targets are settled does not fail validation")
    blocked_node.meta["external_blocker"] = "ユーザー承認待ち"
    if blocked_dependency_errors({"HG-9999": blocked_node, "HG-9998": settled_target}):
        failures.append("blocked node with an explicit external blocker must remain valid")
    del blocked_node.meta["external_blocker"]
    blocked_node.meta["links"] = []
    if not blocked_dependency_errors({"HG-9999": blocked_node}):
        failures.append("blocked node without dependency or external blocker does not fail validation")
    blocked_node.meta["status"] = "pending"
    blocked_node.meta["external_blocker"] = "ユーザー承認待ち"
    if not validate_node(blocked_node):
        failures.append("external_blocker on a non-blocked node does not fail validation")

    for label, body in (
        ("missing title", missing_title),
        ("missing quick section", missing),
        ("wrong quick section order", wrong_order),
        ("empty quick section", empty),
        ("prose before quick sections", prose_before),
        ("non-bullet quick section", prose_inside),
        ("empty extra bullet", empty_extra_bullet),
        ("duplicate quick section", duplicate_section),
    ):
        errors = validate_node(_selftest_node(body))
        if not any("現在有効な前提" in error or "残リスク" in error or "次の行動" in error for error in errors):
            failures.append(f"{label} does not fail validation")

    if failures:
        for failure in failures:
            print(f"selftest failed: {failure}")
        return 1
    print("handoff graph selftest passed: quick section order/content/length validation, brief extraction, actionable selection, stale actionable-next detection, and blocked dependency validation are verified")
    return 0


def command_validate() -> int:
    nodes, errors = load_nodes()
    warnings = graph_warnings(nodes)
    for warning in warnings:
        print(f"warning: {warning}")
    for error in errors:
        print(f"error: {error}")
    if errors:
        print(f"handoff graph validation failed: {len(errors)} error(s), {len(warnings)} warning(s)")
        return 1
    print(f"handoff graph validation passed: {len(nodes)} node(s), {len(warnings)} warning(s)")
    return 0


def command_generate(check: bool = False) -> int:
    nodes, errors = load_nodes()
    if errors:
        for error in errors:
            print(f"error: {error}")
        print("handoff graph generation aborted: fix validation errors first")
        return 1
    warnings = graph_warnings(nodes)
    for warning in warnings:
        print(f"warning: {warning}")
    index = generate_index(nodes)
    state = generate_state(nodes)
    if check:
        mismatches = []
        if not write_or_check(INDEX_PATH, index, check=True):
            mismatches.append(str(INDEX_PATH.relative_to(ROOT)))
        if not write_or_check(STATE_PATH, state, check=True):
            mismatches.append(str(STATE_PATH.relative_to(ROOT)))
        if mismatches:
            print("generated files are stale: " + ", ".join(mismatches))
            print("run `python3 scripts/handoff_graph.py generate`")
            return 1
        link_errors = markdown_link_errors(INDEX_PATH) + markdown_link_errors(STATE_PATH)
        for error in link_errors:
            print(f"error: {error}")
        if link_errors:
            return 1
        print("generated files are up to date")
        return 0
    write_or_check(INDEX_PATH, index, check=False)
    write_or_check(STATE_PATH, state, check=False)
    link_errors = markdown_link_errors(INDEX_PATH) + markdown_link_errors(STATE_PATH)
    for error in link_errors:
        print(f"error: {error}")
    if link_errors:
        return 1
    print(f"generated {INDEX_PATH.relative_to(ROOT)} and {STATE_PATH.relative_to(ROOT)} from {len(nodes)} node(s)")
    return 0


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    subparsers = parser.add_subparsers(dest="command")
    subparsers.add_parser("validate", help="validate node metadata and graph links")
    subparsers.add_parser("generate", help="regenerate INDEX.md and STATE.md")
    subparsers.add_parser("check", help="validate and fail when generated files are stale")
    subparsers.add_parser("selftest", help="verify quick-section validation and brief extraction")
    brief_parser = subparsers.add_parser("brief", help="print only summary and quick-read sections for selected nodes")
    brief_parser.add_argument("selectors", nargs="+", help="node ids, status names, or actionable")
    args = parser.parse_args(argv)

    if args.command in (None, "validate"):
        return command_validate()
    if args.command == "generate":
        return command_generate(check=False)
    if args.command == "check":
        if command_validate() != 0:
            return 1
        return command_generate(check=True)
    if args.command == "selftest":
        return command_selftest()
    if args.command == "brief":
        return command_brief(args.selectors)
    parser.error(f"unknown command {args.command}")
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
