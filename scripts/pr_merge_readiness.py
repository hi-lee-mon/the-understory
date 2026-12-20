#!/usr/bin/env python3
"""Check whether a GitHub PR is ready to merge.

The checker treats a green `Devin Review` status as review evidence only when its
description shows that analysis actually ran.  A skipped review is not evidence.
"""

from __future__ import annotations

import argparse
import json
import subprocess
import sys
from typing import Any

from check_pr_review_evidence import analyze as analyze_review_evidence, has_review_record_marker
from classify_change_risk import classify_paths

REVIEW_SKIP_MARKERS = (
    "full review skipped",
    "trial expired",
    "no credits remaining",
)
REVIEW_WAIVER_MARKERS = (
    "レビュー豁免",
    "ユーザー承認",
)


def repo_owner_name() -> tuple[str, str]:
    result = subprocess.run(
        ["gh", "repo", "view", "--json", "nameWithOwner", "--jq", ".nameWithOwner"],
        check=False,
        text=True,
        capture_output=True,
    )
    if result.returncode != 0:
        raise RuntimeError(result.stderr.strip() or "gh repo view failed")
    owner, separator, name = result.stdout.strip().partition("/")
    if not separator or not owner or not name:
        raise RuntimeError(f"unexpected repository name: {result.stdout.strip()}")
    return owner, name


def load_status_contexts(number: int) -> list[dict[str, Any]]:
    """Load rollup contexts through GraphQL so StatusContext descriptions are present."""
    owner, name = repo_owner_name()
    query = """
query($owner:String!, $name:String!, $number:Int!) {
  repository(owner:$owner, name:$name) {
    pullRequest(number:$number) {
      commits(last:1) {
        nodes {
          commit {
            statusCheckRollup {
              contexts(first:100) {
                nodes {
                  __typename
                  ... on StatusContext { context state description createdAt }
                  ... on CheckRun { name status conclusion startedAt completedAt }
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
    result = subprocess.run(
        [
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
            f"number={number}",
        ],
        check=False,
        text=True,
        capture_output=True,
    )
    if result.returncode != 0:
        raise RuntimeError(result.stderr.strip() or "gh api graphql failed")
    payload = json.loads(result.stdout)
    if payload.get("errors"):
        raise RuntimeError(str(payload["errors"]))
    pull_request = payload.get("data", {}).get("repository", {}).get("pullRequest")
    if pull_request is None:
        raise RuntimeError(f"PR #{number} was not found through GraphQL")
    commits = pull_request.get("commits", {}).get("nodes", [])
    if not commits:
        return []
    rollup = commits[0].get("commit", {}).get("statusCheckRollup")
    if rollup is None:
        return []
    return rollup.get("contexts", {}).get("nodes", [])


def load_file_paths(number: int) -> list[str]:
    """Load all changed paths through the paginated REST files endpoint."""
    owner, name = repo_owner_name()
    result = subprocess.run(
        [
            "gh",
            "api",
            f"repos/{owner}/{name}/pulls/{number}/files",
            "--paginate",
            "--jq",
            ".[] | [.filename, .previous_filename] | @json",
        ],
        check=False,
        text=True,
        capture_output=True,
    )
    if result.returncode != 0:
        raise RuntimeError(result.stderr.strip() or "gh api pull files failed")
    paths: list[str] = []
    for line in result.stdout.splitlines():
        if not line.strip():
            continue
        filename, previous_filename = json.loads(line)
        paths.append(filename)
        if previous_filename:
            paths.append(previous_filename)
    return paths


def load_pr(number: int) -> dict[str, Any]:
    fields = "state,title,body,author,isDraft,reviews,comments"
    result = subprocess.run(
        ["gh", "pr", "view", str(number), "--json", fields],
        check=False,
        text=True,
        capture_output=True,
    )
    if result.returncode != 0:
        raise RuntimeError(result.stderr.strip() or f"gh pr view failed for #{number}")
    pr = json.loads(result.stdout)
    pr["_status_contexts"] = load_status_contexts(number)
    pr["_file_paths"] = load_file_paths(number)
    return pr


def status_contexts(pr: dict[str, Any]) -> list[dict[str, Any]]:
    return pr.get("_status_contexts") or pr.get("statusCheckRollup") or []


def status_recency_key(item: dict[str, Any]) -> str:
    """GitHub timestamps are ISO-8601 UTC strings, so lexical ordering is chronological."""
    return item.get("completedAt") or item.get("createdAt") or item.get("startedAt") or ""


def latest_context(items: list[dict[str, Any]]) -> dict[str, Any]:
    indexed = enumerate(items)
    return max(indexed, key=lambda pair: (status_recency_key(pair[1]), pair[0]))[1]


def build_status(pr: dict[str, Any]) -> tuple[bool, str]:
    builds = [
        item
        for item in status_contexts(pr)
        if item.get("__typename") == "CheckRun" and item.get("name") == "build"
    ]
    if not builds:
        return False, "build checkがありません"
    latest = latest_context(builds)
    conclusion = latest.get("conclusion") or latest.get("status") or "UNKNOWN"
    if conclusion != "SUCCESS":
        return False, f"build checkがSUCCESSではありません: {conclusion}"
    return True, "build checkはSUCCESSです"


def is_actual_devin_review(item: dict[str, Any]) -> bool:
    if item.get("__typename") != "StatusContext" or item.get("context") != "Devin Review":
        return False
    if item.get("state") != "SUCCESS":
        return False
    description = (item.get("description") or "").lower()
    if not description.strip():
        return False
    return not any(marker in description for marker in REVIEW_SKIP_MARKERS)


def devin_review_status(pr: dict[str, Any]) -> tuple[bool, str]:
    reviews = [item for item in status_contexts(pr) if item.get("__typename") == "StatusContext" and item.get("context") == "Devin Review"]
    if not reviews:
        return False, "Devin Review statusがありません"
    latest = latest_context(reviews)
    description = latest.get("description") or ""
    if is_actual_devin_review(latest):
        return True, f"Devin Reviewが実施済みです: {description or 'descriptionなし'}"
    return False, f"Devin Reviewは実施済みとして扱えません: {description or latest.get('state', '不明')}"



def explicit_review_record(pr: dict[str, Any]) -> tuple[bool, str]:
    texts = [pr.get("body") or ""]
    texts.extend(review.get("body") or "" for review in pr.get("reviews") or [])
    texts.extend(comment.get("body") or "" for comment in pr.get("comments") or [])
    joined = "\n".join(texts)
    if all(marker in joined for marker in REVIEW_WAIVER_MARKERS):
        return True, "ユーザー承認によるレビュー豁免が記録されています"
    failure_reasons: list[str] = []
    found_marker = False
    for text in texts:
        if not has_review_record_marker(text):
            continue
        found_marker = True
        ok, reasons = analyze_review_evidence(text, "standard")
        if ok:
            return True, "実質的な独立/実装レビュー記録がPR本文またはコメントにあります"
        failure_reasons.extend(reasons)
    if found_marker:
        return False, "レビュー記録はありますが実質不足です: " + " / ".join(failure_reasons[:2])
    return False, "独立/実装レビュー記録もユーザー承認による豁免もありません"


def human_review_status(pr: dict[str, Any]) -> tuple[bool, str]:
    author = (pr.get("author") or {}).get("login")
    for review in pr.get("reviews") or []:
        reviewer = (review.get("author") or {}).get("login")
        if reviewer and reviewer != author:
            return True, f"PR author以外のレビューがあります: {reviewer}"
    return False, "PR author以外のGitHubレビューはありません"


def review_status(pr: dict[str, Any], mode: str) -> tuple[bool, list[str]]:
    if mode == "fast-only":
        return True, ["fast-only変更のため独立レビューは必須ではありません"]
    reasons: list[str] = []
    ok, reason = devin_review_status(pr)
    reasons.append(reason)
    if ok:
        return True, reasons
    ok, reason = human_review_status(pr)
    reasons.append(reason)
    if ok:
        return True, reasons
    ok, reason = explicit_review_record(pr)
    reasons.append(reason)
    if ok:
        return True, reasons
    return False, reasons


def analyze_pr(pr: dict[str, Any]) -> tuple[bool, list[str]]:
    reasons: list[str] = []
    open_state = pr.get("state") == "OPEN"
    if not open_state:
        reasons.append(f"PRがOPENではありません: {pr.get('state')}")
    not_draft = pr.get("isDraft") is not True
    if not not_draft:
        reasons.append("PRがdraftです")

    paths = pr.get("_file_paths") or [item.get("path", "") for item in pr.get("files") or []]
    mode, standard_paths = classify_paths(paths)
    reasons.append(f"変更分類: {mode}")
    if mode == "standard" and standard_paths:
        reasons.append("standard対象: " + ", ".join(standard_paths[:8]) + (" ..." if len(standard_paths) > 8 else ""))

    ready = open_state and not_draft
    ok, reason = build_status(pr)
    reasons.append(reason)
    ready = ready and ok

    ok, review_reasons = review_status(pr, mode)
    reasons.extend(review_reasons)
    ready = ready and ok
    return ready, reasons


def selftest() -> int:
    failures: list[str] = []

    def check(label: str, condition: bool) -> None:
        if not condition:
            failures.append(label)

    skipped = {
        "__typename": "StatusContext",
        "context": "Devin Review",
        "state": "SUCCESS",
        "description": "Full review skipped: trial expired and no credits remaining",
    }
    completed = dict(skipped, description="Completed analysis in 58s")
    no_findings = dict(skipped, description="No findings left on this commit")
    missing_description = dict(skipped, description=None)
    check("skipped devin review is rejected", not is_actual_devin_review(skipped))
    check("missing devin review description is rejected", not is_actual_devin_review(missing_description))
    check("completed devin review is accepted", is_actual_devin_review(completed))
    check("no-findings devin review is accepted", is_actual_devin_review(no_findings))
    older = dict(skipped, createdAt="2026-12-15T00:00:00Z", description=skipped["description"])
    newer = dict(completed, createdAt="2026-12-15T01:00:00Z")
    check("latest context prefers newer timestamp", latest_context([older, newer]) is newer)

    base_pr = {
        "state": "OPEN",
        "body": "",
        "author": {"login": "devin-ai-integration"},
        "isDraft": False,
        "files": [{"path": "mod/src/main/java/com/understory/X.java"}],
        "statusCheckRollup": [
            {"__typename": "CheckRun", "name": "build", "status": "COMPLETED", "conclusion": "SUCCESS"},
            completed,
        ],
        "reviews": [],
        "comments": [],
    }
    ready, reasons = analyze_pr(base_pr)
    check("open PR with successful build and actual review is ready", ready)

    failing = json.loads(json.dumps(base_pr))
    failing["statusCheckRollup"][0]["conclusion"] = "FAILURE"
    ready, reasons = analyze_pr(failing)
    check("failing build is not ready", not ready)

    skipped_pr = json.loads(json.dumps(base_pr))
    skipped_pr["statusCheckRollup"][1] = skipped
    ready, reasons = analyze_pr(skipped_pr)
    check("skipped devin review alone is not ready", not ready)

    empty_substituted = json.loads(json.dumps(skipped_pr))
    empty_substituted["body"] = "## レビュー\n独立レビュー記録:"
    ready, reasons = analyze_pr(empty_substituted)
    check("empty review substitute record is not ready", not ready)

    substituted = json.loads(json.dumps(skipped_pr))
    substituted["body"] = "## レビュー\n独立レビュー記録: checklist C8/D134を確認し、review_contextでprocess領域を適用。fast gateと対象回帰を検証し、残リスクはquota依存だけです。"
    ready, reasons = analyze_pr(substituted)
    check("explicit review substitute record is ready", ready)

    docs_only = json.loads(json.dumps(skipped_pr))
    docs_only["files"] = [{"path": "docs/42_risk_register.md"}, {"path": "work/handoff/nodes/HG-0002-current-phase.md"}]
    ready, reasons = analyze_pr(docs_only)
    check("docs-only fast-only PR does not require independent review", ready)

    merged = json.loads(json.dumps(base_pr))
    merged["state"] = "MERGED"
    ready, reasons = analyze_pr(merged)
    check("merged PR is not ready", not ready)
    check("merged PR still reports build evidence", any("build checkはSUCCESS" in reason for reason in reasons))

    draft = json.loads(json.dumps(base_pr))
    draft["isDraft"] = True
    ready, reasons = analyze_pr(draft)
    check("draft PR is not ready", not ready)

    if failures:
        for failure in failures:
            print(f"selftest failed: {failure}")
        return 1
    print("pr merge readiness selftest passed")
    return 0


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pr", nargs="?", type=int, help="GitHub PR number")
    parser.add_argument("--selftest", action="store_true", help="run readiness checker selftest")
    args = parser.parse_args(argv)

    if args.selftest:
        return selftest()
    if args.pr is None:
        parser.error("PR number is required unless --selftest is used")

    try:
        pr = load_pr(args.pr)
    except (RuntimeError, json.JSONDecodeError) as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 2
    ready, reasons = analyze_pr(pr)
    for reason in reasons:
        print(f"- {reason}")
    if ready:
        print(f"PR #{args.pr} merge readiness: PASS")
        return 0
    print(f"PR #{args.pr} merge readiness: FAIL")
    return 1


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
