#!/usr/bin/env python3
"""Measure recurring development-process signals.

Networked collection uses the GitHub CLI.  The selftest exercises only pure
classification and parsing logic, so it can run in the fast gate.
"""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
import tempfile
from pathlib import Path
from typing import Any

from handoff_graph import QUICK_LINE_LIMIT, extract_quick_sections, parse_node
from pr_merge_readiness import repo_owner_name

ROOT = Path(__file__).resolve().parents[1]
NODES_DIR = ROOT / "work" / "handoff" / "nodes"

CLOSEOUT_RE = re.compile(r"closeout|引き継ぎ|リスク台帳|リスク受入", re.IGNORECASE)
DESIGN_RE = re.compile(r"設計|Issue分割|split", re.IGNORECASE)
IMPROVEMENT_RE = re.compile(r"改善|improvement", re.IGNORECASE)
SKIP_REVIEW_MARKERS = (
    "full review skipped",
    "trial expired",
    "no credits remaining",
)


def classify_pr(title: str, body: str = "") -> str:
    """Classify a PR for trend measurement.

    The order matters: a closeout often references the implementation it closes,
    while implementation PRs may mention design or handoff in their bodies.
    """
    combined = f"{title}\n{body}"
    if CLOSEOUT_RE.search(title):
        return "closeout"
    if IMPROVEMENT_RE.search(title):
        return "improvement"
    if DESIGN_RE.search(title):
        return "design"
    if re.search(r"(HG-|S\d-|VS-|Issue #|実装|修正|追加|導入)", title):
        return "implementation"
    if CLOSEOUT_RE.search(combined):
        return "closeout"
    return "other"


def devin_review_state(pr: dict[str, Any]) -> str:
    """Return actual/skipped/missing/other for the latest Devin Review status."""
    commit_nodes = pr.get("commits", {}).get("nodes", [])
    if not commit_nodes:
        return "missing"
    contexts = commit_nodes[0].get("commit", {}).get("statusCheckRollup", {})
    if contexts is None:
        nodes = []
    else:
        nodes = contexts.get("contexts", {}).get("nodes", [])
    reviews = [
        item
        for item in nodes
        if item.get("__typename") == "StatusContext" and item.get("context") == "Devin Review"
    ]
    if not reviews:
        return "missing"
    latest = max(
        enumerate(reviews),
        key=lambda pair: (pair[1].get("createdAt") or "", pair[0]),
    )[1]
    if latest.get("state") != "SUCCESS":
        return "other"
    description = (latest.get("description") or "").lower()
    if not description.strip():
        return "other"
    if any(marker in description for marker in SKIP_REVIEW_MARKERS):
        return "skipped"
    return "actual"


def quick_violations_in_text(text: str, limit: int = QUICK_LINE_LIMIT) -> list[tuple[str, int, str]]:
    sections = extract_quick_sections(text)
    if sections is None:
        return []
    violations: list[tuple[str, int, str]] = []
    for section, lines in sections.items():
        for line in lines:
            if not line.startswith("- "):
                continue
            content = line[2:].strip()
            if len(content) > limit:
                violations.append((section, len(content), content[:80]))
    return violations


def scan_quick_violations(nodes_dir: Path = NODES_DIR, limit: int = QUICK_LINE_LIMIT) -> dict[str, list[tuple[str, int, str]]]:
    results: dict[str, list[tuple[str, int, str]]] = {}
    for path in sorted(nodes_dir.glob("HG-*.md")):
        node, errors = parse_node(path)
        if node is None or errors:
            continue
        if node.get("type") == "archive":
            continue
        violations = quick_violations_in_text(node.body, limit)
        if violations:
            results[path.name] = violations
    return results


def graphql_prs(sample: int) -> list[dict[str, Any]]:
    query = """
query($owner:String!, $name:String!, $pageSize:Int!, $after:String) {
  repository(owner:$owner, name:$name) {
    pullRequests(first:$pageSize, after:$after, orderBy:{field:CREATED_AT, direction:DESC}, states:MERGED) {
      pageInfo { hasNextPage endCursor }
      nodes {
        number
        title
        body
        mergedAt
        reviews(first:5) { nodes { author { login } state body } }
        commits(last:1) {
          nodes {
            commit {
              statusCheckRollup {
                contexts(first:100) {
                  nodes {
                    __typename
                    ... on StatusContext { context state description createdAt }
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}
"""
    if sample <= 0:
        return []
    owner, name = repo_owner_name()
    collected: list[dict[str, Any]] = []
    after: str | None = None
    while len(collected) < sample:
        page_size = min(100, sample - len(collected))
        command = [
            "gh",
            "api",
            "graphql",
            "-f",
            f"query={query}",
            "-F",
            f"owner={owner}",
            "-F",
            f"name={name}",
            "-F",
            f"pageSize={page_size}",
        ]
        if after is not None:
            command.extend(["-f", f"after={after}"])
        result = subprocess.run(command, check=False, text=True, capture_output=True)
        if result.returncode != 0:
            raise RuntimeError(result.stderr.strip() or "gh api graphql failed")
        payload = json.loads(result.stdout)
        if payload.get("errors"):
            raise RuntimeError(str(payload["errors"]))
        connection = payload["data"]["repository"]["pullRequests"]
        nodes = connection["nodes"]
        collected.extend(nodes)
        page_info = connection["pageInfo"]
        if not nodes or not page_info["hasNextPage"]:
            break
        after = page_info["endCursor"]
    return collected[:sample]


def summarize_prs(prs: list[dict[str, Any]]) -> dict[str, Any]:
    total = len(prs)
    closeout = 0
    design = 0
    improvement = 0
    implementation = 0
    other = 0
    review_counts = {"actual": 0, "skipped": 0, "missing": 0, "other": 0}
    human_reviewed = 0
    for pr in prs:
        kind = classify_pr(pr.get("title") or "", pr.get("body") or "")
        if kind == "closeout":
            closeout += 1
        elif kind == "design":
            design += 1
        elif kind == "improvement":
            improvement += 1
        elif kind == "implementation":
            implementation += 1
        else:
            other += 1
        review_counts[devin_review_state(pr)] += 1
        reviews = pr.get("reviews", {}).get("nodes", [])
        if reviews:
            human_reviewed += 1
    return {
        "total": total,
        "closeout": closeout,
        "design": design,
        "improvement": improvement,
        "implementation": implementation,
        "other": other,
        "closeout_ratio": closeout / total if total else 0,
        "devin_review": review_counts,
        "github_review_present": human_reviewed,
    }


def percent(value: float) -> str:
    return f"{value * 100:.1f}%"


def markdown_report(summary: dict[str, Any], quick: dict[str, list[tuple[str, int, str]]]) -> str:
    quick_lines = sum(len(items) for items in quick.values())
    lines = [
        "## プロセスメトリクス",
        "",
        f"- merged PR sample: {summary['total']}件",
        f"- closeout/handoff系: {summary['closeout']}件（{percent(summary['closeout_ratio'])}）",
        f"- implementation: {summary['implementation']}件 / design: {summary['design']}件 / improvement: {summary['improvement']}件 / other: {summary['other']}件",
        f"- Devin Review実施: {summary['devin_review']['actual']}件 / skip緑: {summary['devin_review']['skipped']}件 / missing: {summary['devin_review']['missing']}件 / other: {summary['devin_review']['other']}件",
        f"- GitHubレビュー記録あり: {summary['github_review_present']}件",
        f"- handoff quick行{QUICK_LINE_LIMIT}字超: {quick_lines}行 / {len(quick)}ノード",
    ]
    if quick:
        lines.extend(["", "### quick行長違反"])
        for name, violations in quick.items():
            lines.append(f"- {name}: " + ", ".join(f"{section} {length}字" for section, length, _ in violations[:5]))
    return "\n".join(lines)


def selftest() -> int:
    failures: list[str] = []

    def check(label: str, condition: bool) -> None:
        if not condition:
            failures.append(label)

    check("closeout title", classify_pr("HG-0110b closeout: 引き継ぎgraphとリスク受入票を記録") == "closeout")
    check("design title", classify_pr("HG-0110設計と実装Issue分割を記録する") == "design")
    check("improvement title", classify_pr("改善: 検証運用の再発防止3点をgateとルールへ組み込む") == "improvement")
    check("implementation title", classify_pr("HG-0110a: owner-privacy registryとVS-49非漏洩検査表fixture基盤") == "implementation")

    def pr_with_description(description: str) -> dict[str, Any]:
        return {
            "commits": {
                "nodes": [
                    {
                        "commit": {
                            "statusCheckRollup": {
                                "contexts": {
                                    "nodes": [
                                        {
                                            "__typename": "StatusContext",
                                            "context": "Devin Review",
                                            "state": "SUCCESS",
                                            "description": description,
                                        }
                                    ]
                                }
                            }
                        }
                    }
                ]
            }
        }

    check("skipped review detection", devin_review_state(pr_with_description("Full review skipped: trial expired and no credits remaining")) == "skipped")
    check("actual review detection", devin_review_state(pr_with_description("Completed analysis in 58s")) == "actual")
    check("no findings review is actual", devin_review_state(pr_with_description("No findings left on this commit")) == "actual")
    check("empty review description is not actual", devin_review_state(pr_with_description("")) == "other")
    check("empty commit nodes are missing", devin_review_state({"commits": {"nodes": []}}) == "missing")
    check("missing review detection", devin_review_state({"commits": {"nodes": [{"commit": {"statusCheckRollup": None}}]}}) == "missing")

    valid = """# test

## 現在有効な前提
- short

## 残リスク
- short

## 次の行動
- short
"""
    check("short quick lines pass", quick_violations_in_text(valid) == [])
    long_line = "あ" * (QUICK_LINE_LIMIT + 1)
    long_body = valid.replace("- short\n\n## 残リスク", f"- {long_line}\n\n## 残リスク", 1)
    violations = quick_violations_in_text(long_body)
    check("long quick line is detected", len(violations) == 1 and violations[0][0] == "現在有効な前提")

    with tempfile.TemporaryDirectory() as tmp:
        node_path = Path(tmp) / "HG-9999-test.md"
        frontmatter = """---
{\n  \"id\": \"HG-9999\",\n  \"title\": \"test\",\n  \"type\": \"implementation\",\n  \"status\": \"active\",\n  \"canonicality\": \"operational\",\n  \"truth\": \"node\",\n  \"updated\": \"2026-12-16\",\n  \"summary\": \"test\"\n}
---

"""
        node_path.write_text(frontmatter + long_body, encoding="utf-8")
        scanned = scan_quick_violations(Path(tmp))
        check("scan strips frontmatter before measuring quick lines", node_path.name in scanned)

    if failures:
        for failure in failures:
            print(f"selftest failed: {failure}")
        return 1
    print("process metrics selftest passed")
    return 0


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sample", type=int, default=60, help="number of recent merged PRs to inspect")
    parser.add_argument("--json", action="store_true", help="print machine-readable JSON")
    parser.add_argument("--offline", action="store_true", help="inspect only repository-local handoff metrics")
    parser.add_argument("--selftest", action="store_true", help="run pure-logic selftest")
    args = parser.parse_args(argv)

    if args.selftest:
        return selftest()

    quick = scan_quick_violations()
    if args.offline:
        summary = {
            "total": 0,
            "closeout": 0,
            "design": 0,
            "improvement": 0,
            "implementation": 0,
            "other": 0,
            "closeout_ratio": 0,
            "devin_review": {"actual": 0, "skipped": 0, "missing": 0, "other": 0},
            "github_review_present": 0,
        }
    else:
        try:
            summary = summarize_prs(graphql_prs(args.sample))
        except (RuntimeError, json.JSONDecodeError, KeyError) as exc:
            print(f"error: {exc}", file=sys.stderr)
            return 2

    if args.json:
        print(json.dumps({"prs": summary, "quick_violations": quick}, ensure_ascii=False, indent=2))
    else:
        print(markdown_report(summary, quick))
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
