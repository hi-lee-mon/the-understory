#!/usr/bin/env python3
"""Classify a change set as fast-only or standard for verification gating."""

from __future__ import annotations

import argparse
import subprocess
import sys
from pathlib import Path


SAFE_EXACT_PATHS = {
    "AGENTS.md",
    "README.md",
    "STATE.md",
}

# These areas are validated by the fast gate or are prose/evidence only.  They do
# not affect Java compilation, runtime resources, verification contracts, or CI
# behavior.  Keep this list deliberately narrow: when in doubt, run standard.
SAFE_FAST_ONLY_PREFIXES = (
    "docs/",
    "work/audits/",
    "work/canon/",
    "work/design/",
    "work/handoff/",
    "work/scrum/",
    "work/shader_matrix/",
    "work/ui_specimen/",
    ".github/ISSUE_TEMPLATE/",
)


def is_fast_only_path(path: str) -> bool:
    return path in SAFE_EXACT_PATHS or path.startswith(SAFE_FAST_ONLY_PREFIXES)


def classify_paths(paths: list[str]) -> tuple[str, list[str]]:
    """Return (mode, standard-triggering paths)."""
    standard_paths = [path for path in paths if not is_fast_only_path(path)]
    if not paths or standard_paths:
        return "standard", standard_paths
    return "fast-only", []


def parse_name_status(output: str) -> list[str]:
    """Parse git diff --name-status, keeping both sides of renames/copies."""
    paths: list[str] = []
    for line in output.splitlines():
        if not line.strip():
            continue
        parts = line.split("\t")
        status = parts[0]
        if status.startswith(("R", "C")) and len(parts) >= 3:
            paths.extend(parts[1:3])
        elif len(parts) >= 2:
            paths.append(parts[1])
        else:
            paths.append(line)
    return paths


def diff_paths(base: str) -> list[str]:
    result = subprocess.run(
        ["git", "diff", "--name-status", f"{base}...HEAD"],
        check=False,
        text=True,
        capture_output=True,
    )
    if result.returncode != 0:
        raise RuntimeError(result.stderr.strip() or f"git diff failed for base {base}")
    return parse_name_status(result.stdout)


def selftest() -> int:
    cases = [
        ("docs-only", ["docs/42_risk_register.md", "work/handoff/nodes/HG-0002-current-phase.md", "STATE.md"], "fast-only"),
        ("implementation", ["docs/42_risk_register.md", "mod/src/main/java/com/understory/TheUnderstory.java"], "standard"),
        ("generated resource", ["mod/src/main/resources/data/understory/x.json"], "standard"),
        ("script", ["scripts/check_content_definitions.py"], "standard"),
        ("workflow", [".github/workflows/build-security.yml"], "standard"),
        ("schema contract", ["work/schema/content_registry_contract.json"], "standard"),
        ("measurement contract", ["work/measurement/event_catalog.json"], "standard"),
        ("issue template", [".github/ISSUE_TEMPLATE/design.md"], "fast-only"),
        ("scrum docs", ["work/scrum/README.md", "work/scrum/review_checklist.md"], "fast-only"),
        ("unknown root", ["gradle.properties"], "standard"),
        ("empty diff", [], "standard"),
    ]
    failures: list[str] = []
    rename_paths = parse_name_status("R100\tmod/src/main/java/Foo.java\tdocs/Foo.md\nM\tdocs/42_risk_register.md\n")
    if "mod/src/main/java/Foo.java" not in rename_paths or "docs/Foo.md" not in rename_paths:
        failures.append("rename parser must keep both source and destination paths")
    rename_mode, _rename_standard = classify_paths(rename_paths)
    if rename_mode != "standard":
        failures.append("rename from runtime code to docs must remain standard")
    malformed_mode, _malformed_standard = classify_paths(parse_name_status("malformed"))
    if malformed_mode != "standard":
        failures.append("malformed diff output must remain standard")
    for label, paths, expected in cases:
        mode, _standard_paths = classify_paths(paths)
        if mode != expected:
            failures.append(f"{label}: expected {expected}, got {mode}")
    if failures:
        for failure in failures:
            print(f"selftest failed: {failure}")
        return 1
    print("change risk classifier selftest passed")
    return 0


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--git-base", help="diff this git ref against HEAD using three-dot diff")
    source.add_argument("--paths-file", help="read newline-separated paths; use - for stdin")
    source.add_argument("--selftest", action="store_true", help="run classifier selftest")
    parser.add_argument("--verbose", action="store_true", help="print standard-triggering paths to stderr")
    args = parser.parse_args(argv)

    if args.selftest:
        return selftest()

    if args.git_base:
        try:
            paths = diff_paths(args.git_base)
        except RuntimeError as exc:
            print(f"error: {exc}", file=sys.stderr)
            return 2
    else:
        if args.paths_file == "-":
            raw = sys.stdin.read()
        else:
            raw = Path(args.paths_file).read_text(encoding="utf-8")
        paths = [line.strip() for line in raw.splitlines() if line.strip()]

    mode, standard_paths = classify_paths(paths)
    if args.verbose and standard_paths:
        print("standard-triggering paths:", file=sys.stderr)
        for path in standard_paths:
            print(f"  {path}", file=sys.stderr)
    print(mode)
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
