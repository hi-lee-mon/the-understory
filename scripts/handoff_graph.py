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

    extra_files = [p for p in sorted(NODES_DIR.glob("*.md")) if not FILENAME_RE.match(p.name)]
    for path in extra_files:
        errors.append(f"{path.relative_to(ROOT)}: node filename must match HG-0000-slug.md")

    return nodes, errors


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
        "正本は `work/handoff/nodes/`。この索引は必要なノードを選ぶための生成ビュー。",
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
        "- セッション開始時はこのファイルを読み、担当範囲に関係するノードだけを `work/handoff/INDEX.md` から辿る。",
        "- セッション終了時はノードを追加/更新し、`python3 scripts/handoff_graph.py generate` を実行してSTATEと索引を再生成する。",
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

    priority_types = {"workflow", "workstream", "implementation", "verification", "audit", "release", "decision"}
    actionable = [
        n
        for n in sorted_nodes(nodes)
        if n.get("type") in priority_types
        and n.get("status") in {"active", "pending", "blocked"}
        and n.get("standing") is not True
    ]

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
    args = parser.parse_args(argv)

    if args.command in (None, "validate"):
        return command_validate()
    if args.command == "generate":
        return command_generate(check=False)
    if args.command == "check":
        if command_validate() != 0:
            return 1
        return command_generate(check=True)
    parser.error(f"unknown command {args.command}")
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
