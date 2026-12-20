#!/usr/bin/env python3
"""公開jarのbyte再現性を検査する。

fast gateではGradle設定とgate接続を静的に見る。standard gateでは現在のworking treeで
jarを作り、jar出力だけを削除して再packし、SHA-256が変わらないことを確認する。
"""

from __future__ import annotations

import argparse
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

from release_evidence_common import (
    REPRODUCIBLE_BUILD_COMMAND,
    expected_jar_name,
    reproducible_build_lines,
    find_built_jar,
    parse_gradle_properties,
    read_text,
    require_versions,
    sha256_file,
)

ROOT = Path(__file__).resolve().parents[1]
BUILD_GRADLE = Path("mod/build.gradle")
GATE_SCRIPT = Path("scripts/run-verification-gate.sh")
CREATE_EVIDENCE = Path("scripts/create_release_evidence.py")
REQUIRED_ARCHIVE_SNIPPETS = (
    "tasks.withType(AbstractArchiveTask).configureEach",
    "preserveFileTimestamps = false",
    "reproducibleFileOrder = true",
)
REQUIRED_GATE_SNIPPETS = (
    "python3 scripts/check_reproducible_build.py check",
    "python3 scripts/check_reproducible_build.py selftest",
    "python3 scripts/check_reproducible_build.py verify-built-jar",
)
REQUIRED_EVIDENCE_SNIPPETS = (
    'f"verify_reproducible_build={REPRODUCIBLE_BUILD_COMMAND}"',
    "REPRODUCIBLE_BUILD_COMMAND",
)


def strip_hash_comments(text: str) -> str:
    """shell/python風の `#` コメントを除いた検査用テキストを返す。"""
    stripped_lines: list[str] = []
    for line in text.splitlines(keepends=True):
        newline = ""
        body = line
        if body.endswith("\n"):
            newline = "\n"
            body = body[:-1]
        in_single = False
        in_double = False
        cut = len(body)
        for index, char in enumerate(body):
            if char == "'" and not in_double:
                in_single = not in_single
            elif char == '"' and not in_single and (index == 0 or body[index - 1] != "\\"):
                in_double = not in_double
            elif char == "#" and not in_single and not in_double and (index == 0 or body[index - 1].isspace()):
                cut = index
                break
        stripped_lines.append(body[:cut] + newline)
    return "".join(stripped_lines)


def static_check(root: Path = ROOT) -> list[str]:
    violations: list[str] = []
    build_gradle = root / BUILD_GRADLE
    if not build_gradle.is_file():
        violations.append(f"{BUILD_GRADLE}がありません")
    else:
        text = read_text(build_gradle)
        for snippet in REQUIRED_ARCHIVE_SNIPPETS:
            if snippet not in text:
                violations.append(f"archive reproducibility設定がありません: {snippet}")

    gate = root / GATE_SCRIPT
    if not gate.is_file():
        violations.append(f"{GATE_SCRIPT}がありません")
    else:
        text = strip_hash_comments(read_text(gate))
        for snippet in REQUIRED_GATE_SNIPPETS:
            if snippet not in text:
                violations.append(f"verification gateへ接続されていません: {snippet}")

    create_evidence = root / CREATE_EVIDENCE
    if not create_evidence.is_file():
        violations.append(f"{CREATE_EVIDENCE}がありません")
    else:
        create_text = strip_hash_comments(read_text(create_evidence))
        for snippet in REQUIRED_EVIDENCE_SNIPPETS:
            if snippet not in create_text:
                violations.append(f"release evidenceの検証手順へreproducible build確認がありません: {snippet}")
    return violations


def run_gradle_jar(root: Path) -> tuple[bool, str]:
    command = [str(root / "scripts/gradle-run.sh"), "jar"]
    try:
        result = subprocess.run(
            command,
            cwd=root,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            timeout=180,
        )
    except subprocess.TimeoutExpired as exc:
        output = exc.stdout if isinstance(exc.stdout, str) else ""
        return False, f"jar buildが180秒以内に完了しませんでした\n{output[-2000:]}"
    except OSError as exc:
        return False, f"jar buildを起動できませんでした: {exc}"
    if result.returncode != 0:
        return False, f"jar buildに失敗しました: exit={result.returncode}\n{result.stdout[-2000:]}"
    return True, ""


def rebuild_and_compare(root: Path = ROOT) -> tuple[str, str, list[str]]:
    violations: list[str] = []
    (root / "mod/build/reproducible-build.txt").unlink(missing_ok=True)
    ok, error = run_gradle_jar(root)
    if not ok:
        return "", "", [error]
    jar, violations = find_built_jar(root)
    if jar is None:
        return "", "", violations

    first_sha = sha256_file(jar)
    with tempfile.TemporaryDirectory(prefix="understory-repro-jar-") as temp:
        backup = Path(temp) / jar.name
        shutil.copy2(jar, backup)
        jar.unlink()
        ok, error = run_gradle_jar(root)
        if not ok or not jar.is_file():
            shutil.copy2(backup, jar)
            if ok:
                error = "jar再buildは成功を返しましたが出力jarがありません"
            violations.append(error)
            return first_sha, "", violations

    second_sha = sha256_file(jar)
    if first_sha != second_sha:
        violations.append(f"同一sourceから再buildしたjarのSHA-256が一致しません: {first_sha} != {second_sha}")
    return first_sha, second_sha, violations


def write_report(root: Path, first_sha: str, second_sha: str) -> Path:
    props = parse_gradle_properties(root)
    mod_version, minecraft_version, _violations = require_versions(props)
    jar_name = expected_jar_name(mod_version, minecraft_version)
    report = root / "mod/build/reproducible-build.txt"
    report.parent.mkdir(parents=True, exist_ok=True)
    values = {
        "jar_name": jar_name,
        "first_sha256": first_sha,
        "rebuilt_sha256": second_sha,
        "result": "match" if first_sha == second_sha else "mismatch",
        "command": REPRODUCIBLE_BUILD_COMMAND,
    }
    report.write_text("\n".join(reproducible_build_lines(values)) + "\n", encoding="utf-8")
    return report


def print_check() -> int:
    violations = static_check()
    if violations:
        for violation in violations:
            print(f"reproducible build check FAIL: {violation}", file=sys.stderr)
        return 1
    print("reproducible build check passed")
    return 0


def print_verify() -> int:
    first_sha, second_sha, violations = rebuild_and_compare()
    if first_sha and second_sha:
        write_report(ROOT, first_sha, second_sha)
    if violations:
        for violation in violations:
            print(f"reproducible build verify FAIL: {violation}", file=sys.stderr)
        return 1
    print(f"reproducible build verify passed: SHA-256一致 {first_sha}")
    return 0


def make_fixture(root: Path, archive_text: str | None = None, gate_text: str | None = None, evidence_text: str | None = None) -> None:
    (root / "mod").mkdir(parents=True, exist_ok=True)
    (root / "scripts").mkdir(exist_ok=True)
    archive_text = archive_text if archive_text is not None else "\n".join(REQUIRED_ARCHIVE_SNIPPETS) + "\n"
    gate_text = gate_text if gate_text is not None else "\n".join(REQUIRED_GATE_SNIPPETS) + "\n"
    evidence_text = evidence_text if evidence_text is not None else "\n".join(REQUIRED_EVIDENCE_SNIPPETS) + "\n"
    (root / BUILD_GRADLE).write_text(archive_text, encoding="utf-8")
    (root / GATE_SCRIPT).write_text(gate_text, encoding="utf-8")
    (root / CREATE_EVIDENCE).write_text(evidence_text, encoding="utf-8")


def selftest() -> int:
    failures: list[str] = []
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        make_fixture(root)
        if static_check(root):
            failures.append(f"valid fixtureがpassしませんでした: {static_check(root)}")

        make_fixture(root, archive_text="preserveFileTimestamps = false\n")
        if not any("reproducibleFileOrder" in violation for violation in static_check(root)):
            failures.append("reproducibleFileOrder欠落を検出できませんでした")

        make_fixture(root, gate_text="python3 scripts/check_reproducible_build.py check\n")
        missing = static_check(root)
        if not any("verify-built-jar" in violation for violation in missing):
            failures.append("standard gate接続欠落を検出できませんでした")

        make_fixture(root, evidence_text="# no command\n")
        if not any("release evidence" in violation for violation in static_check(root)):
            failures.append("release evidence手順欠落を検出できませんでした")

        make_fixture(root, evidence_text='# f"verify_reproducible_build={REPRODUCIBLE_BUILD_COMMAND}"\nREPRODUCIBLE_BUILD_COMMAND\n')
        if not any("verify_reproducible_build" in violation for violation in static_check(root)):
            failures.append("release evidence手順のcomment-only fixtureを検出できませんでした")

    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        stale_report = root / "mod/build/reproducible-build.txt"
        stale_report.parent.mkdir(parents=True)
        stale_report.write_text("result=match\n", encoding="utf-8")
        first, second, violations = rebuild_and_compare(root)
        if not violations or first or second:
            failures.append(f"jar不在fixtureがfailしませんでした: first={first} second={second} violations={violations}")
        if stale_report.exists():
            failures.append("失敗した再現性確認で古いreportが残っています")

    if failures:
        for failure in failures:
            print(f"reproducible build selftest FAIL: {failure}", file=sys.stderr)
        return 1
    print("reproducible build selftest passed: archive settings, gate wiring, evidence handoff, missing-jar failure, and stale-report cleanup are verified")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=["check", "selftest", "verify-built-jar"])
    args = parser.parse_args()
    if args.command == "check":
        return print_check()
    if args.command == "selftest":
        return selftest()
    return print_verify()


if __name__ == "__main__":
    raise SystemExit(main())
