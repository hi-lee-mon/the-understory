#!/usr/bin/env python3
"""release tagとgradle.propertiesのversion一致を検査する。"""

from __future__ import annotations

import argparse
import re
import sys
import tempfile
from pathlib import Path

from release_evidence_common import expected_jar_name, evidence_dir_for, parse_gradle_properties

TAG_PATTERN = re.compile(r"^v[0-9]+\.[0-9]+\.[0-9]+-mc[0-9]+\.[0-9]+\.[0-9]+$")


def expected_release_names(root: Path) -> tuple[str, str, str, list[str]]:
    props = parse_gradle_properties(root)
    mod_version = props.get("mod_version", "")
    minecraft_version = props.get("minecraft_version", "")
    violations: list[str] = []
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", mod_version or ""):
        violations.append(f"mod_versionがsemver形ではありません: {mod_version}")
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", minecraft_version or ""):
        violations.append(f"minecraft_versionがsemver形ではありません: {minecraft_version}")
    if violations:
        return "", "", "", violations
    tag = f"v{mod_version}-mc{minecraft_version}"
    jar_name = expected_jar_name(mod_version, minecraft_version)
    evidence_dir = evidence_dir_for(root, jar_name).relative_to(root).as_posix()
    return tag, jar_name, evidence_dir, []


def validate_tag(root: Path, ref: str) -> tuple[dict[str, str], list[str]]:
    tag, jar_name, evidence_dir, violations = expected_release_names(root)
    if violations:
        return {}, violations
    if ref:
        prefix = "refs/tags/"
        if not ref.startswith(prefix):
            violations.append(f"tag refではありません: {ref}")
        else:
            actual = ref.removeprefix(prefix)
            if not TAG_PATTERN.fullmatch(actual):
                violations.append(f"tag名がrelease命名形ではありません: {actual}")
            if actual != tag:
                violations.append(f"tagとversionが一致しません: {actual} != {tag}")
    artifact_prefix = "release-evidence" if ref else "manual-validation-release-evidence"
    return {
        "expected_tag": tag,
        "jar_name": jar_name,
        "evidence_dir": evidence_dir,
        "artifact_name": f"{artifact_prefix}-{jar_name}",
        "release_channel": "tag" if ref else "manual-validation",
    }, violations


def resolve(args: argparse.Namespace) -> int:
    values, violations = validate_tag(Path.cwd(), args.ref or "")
    if violations:
        for violation in violations:
            print(f"release tag check FAIL: {violation}", file=sys.stderr)
        return 1
    for key, value in values.items():
        print(f"{key}={value}")
    return 0


def check(root: Path = Path.cwd()) -> list[str]:
    script = root / "scripts/check_release_tag.py"
    violations: list[str] = []
    if not script.is_file():
        violations.append("scripts/check_release_tag.pyがありません")
    workflow = root / ".github/workflows/release-evidence.yml"
    if workflow.is_file():
        text = workflow.read_text(encoding="utf-8")
        if "python3 scripts/check_release_tag.py resolve" not in text:
            violations.append("release evidence workflowがcheck_release_tag.pyを使っていません")
    return violations


def selftest() -> int:
    failures: list[str] = []

    def write_props(root: Path) -> None:
        (root / "mod").mkdir(parents=True)
        (root / "mod/gradle.properties").write_text("mod_version=0.2.0\nminecraft_version=1.21.1\n", encoding="utf-8")

    def expect(name: str, root: Path, ref: str, should_pass: bool, expected: str = "") -> None:
        _values, violations = validate_tag(root, ref)
        passed = not violations
        if passed != should_pass:
            failures.append(f"{name}の結果が期待と違います: {violations}")
        elif expected and not any(expected in violation for violation in violations):
            failures.append(f"{name}のfail理由が期待と違います: {violations}")

    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        write_props(root)
        expect("tag一致", root, "refs/tags/v0.2.0-mc1.21.1", True)
        expect("dispatch無ref", root, "", True)
        expect("tag不一致", root, "refs/tags/v0.2.1-mc1.21.1", False, "tagとversionが一致")
        expect("形式不正", root, "refs/tags/release-0.2.0", False, "release命名形")
        expect("branch ref", root, "refs/heads/main", False, "tag refではありません")
        tag_values, tag_violations = validate_tag(root, "refs/tags/v0.2.0-mc1.21.1")
        manual_values, manual_violations = validate_tag(root, "")
        if tag_violations or manual_violations:
            failures.append("artifact名fixtureのpositive解決に失敗しました")
        else:
            if tag_values["artifact_name"] != "release-evidence-understory-1.21.1-0.2.0.jar":
                failures.append(f"tag artifact名が違います: {tag_values['artifact_name']}")
            if manual_values["artifact_name"] != "manual-validation-release-evidence-understory-1.21.1-0.2.0.jar":
                failures.append(f"manual artifact名が違います: {manual_values['artifact_name']}")
    if failures:
        for failure in failures:
            print(f"release tag check selftest FAIL: {failure}", file=sys.stderr)
        return 1
    print("release tag check selftest passed: expected tag, exact tag match, malformed tag, branch ref, dispatch empty ref, and artifact naming are verified")
    return 0


def print_check_result() -> int:
    violations = check()
    if violations:
        for violation in violations:
            print(f"release tag check FAIL: {violation}", file=sys.stderr)
        return 1
    print("release tag check passed")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=["resolve", "check", "selftest"])
    parser.add_argument("--ref", default="")
    args = parser.parse_args()
    if args.command == "resolve":
        return resolve(args)
    if args.command == "selftest":
        return selftest()
    return print_check_result()


if __name__ == "__main__":
    raise SystemExit(main())
