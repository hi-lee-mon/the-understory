#!/usr/bin/env python3
"""release evidence署名workflowの静的検査。"""

from __future__ import annotations

import re
import sys
from pathlib import Path

from release_evidence_common import RELEASE_RUN_ENV_KEYS, TAG_CI_RELEASE_GATES

ROOT = Path(__file__).resolve().parents[1]
WORKFLOW = ROOT / ".github/workflows/release-evidence.yml"
TAG_SCRIPT = ROOT / "scripts/check_release_tag.py"

REQUIRED_SNIPPETS = (
    "name: release-evidence",
    "tags:",
    '- "v*-mc*"',
    "workflow_dispatch:",
    "contents: read",
    "id-token: write",
    "python3 scripts/check_release_tag.py resolve",
    "python3 scripts/check_asset_provenance.py verify-regeneration",
    "scripts/gradle-run.sh build",
    "python3 scripts/check_reproducible_build.py verify-built-jar",
    "python3 scripts/check_release_package.py verify-built-jar",
    "python3 scripts/check_measurement_release_gate.py check",
    "scripts/check-production-jar-startup.sh",
    "scripts/security-audit.py",
    "sigstore/cosign-installer@881c63bd87e38389154debd8331404ce7ca8a3ab",
    "python3 scripts/create_release_evidence.py",
    'UNDERSTORY_RELEASE_SIGN: "1"',
    'UNDERSTORY_RELEASE_REQUIRE_SIGNED: "1"',
    "python3 scripts/check_release_evidence.py verify",
    "grep -q '^status=signed$'",
    "cosign verify-blob",
    "--certificate-oidc-issuer",
    "https://token.actions.githubusercontent.com",
    "--certificate-identity-regexp",
    "hi-lee-mon/the-understory",
    "actions/upload-artifact@cf430e030ddbb5b0abf93d22962f4752f3646cd9",
    "${{ steps.release-names.outputs.artifact_name }}",
    "UNDERSTORY_RELEASE_CHANNEL",
    "UNDERSTORY_RELEASE_REF",
    "UNDERSTORY_RELEASE_SERVER_URL",
    "UNDERSTORY_RELEASE_REPOSITORY",
    "UNDERSTORY_RELEASE_RUN_ID",
    "UNDERSTORY_RELEASE_RUN_ATTEMPT",
    "UNDERSTORY_RELEASE_RUN_SHA",
    "UNDERSTORY_RELEASE_RUN_REF",
    "${{ steps.release-names.outputs.evidence_dir }}/",
    "if-no-files-found: error",
)

FORBIDDEN_SNIPPETS = (
    "PRIVATE KEY",
    "cosign.key",
    "COSIGN_PASSWORD",
    "gh release create",
    "modrinth",
    "curseforge",
)


def strip_hash_comments(text: str) -> str:
    """YAML/shell風の `#` コメントを除いた検査用テキストを返す。"""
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


def validate_gate_record_alignment(create_text: str) -> list[str]:
    violations: list[str] = []
    active_text = strip_hash_comments(create_text)
    for snippet in (
        "TAG_CI_RELEASE_GATES",
        'f"tag_ci_{key}={command}"',
        "for key, _label, command in TAG_CI_RELEASE_GATES",
    ):
        if snippet not in active_text:
            violations.append(f"create_release_evidence.pyがtag CI公開gateをverification.txtへ記録しません: {snippet}")
    return violations


def validate_run_record_alignment(create_text: str) -> list[str]:
    violations: list[str] = []
    active_text = strip_hash_comments(create_text)
    for snippet in (
        *RELEASE_RUN_ENV_KEYS,
        "WORKFLOW_RUN.txt",
        "workflow_run_metadata",
        'f"workflow_run={run_display}"',
        'run_metadata["status"] != "github-actions-run"',
        "GitHub Actions run情報がないため署名を実行しません",
    ):
        if snippet not in active_text:
            violations.append(f"create_release_evidence.pyがGitHub Actions run情報を記録しません: {snippet}")
    return violations


def validate_reproducible_record_alignment(create_text: str) -> list[str]:
    violations: list[str] = []
    active_text = strip_hash_comments(create_text)
    for snippet in (
        "REPRODUCIBLE_BUILD.txt",
        "reproducible_build_report",
        "reproducible_build_result",
        "reproducible_build_first_sha256",
        "reproducible_build_rebuilt_sha256",
        "reproducible_build_unavailable",
        "reproducible build reportが不正なため署名を実行しません",
    ):
        if snippet not in active_text:
            violations.append(f"create_release_evidence.pyがreproducible build結果を記録しません: {snippet}")
    return violations


def validate_text(text: str) -> list[str]:
    violations: list[str] = []
    active_text = strip_hash_comments(text)
    for snippet in REQUIRED_SNIPPETS:
        if snippet not in active_text:
            violations.append(f"release evidence workflowに必要な記述がありません: {snippet}")
    for snippet in FORBIDDEN_SNIPPETS:
        if snippet in text:
            violations.append(f"release evidence workflowへ公開操作または秘密情報らしき記述があります: {snippet}")
    order_names = (
        "scripts/gradle-run.sh build",
        "python3 scripts/check_reproducible_build.py verify-built-jar",
        "python3 scripts/check_release_package.py verify-built-jar",
        "python3 scripts/check_measurement_release_gate.py check",
        "scripts/check-production-jar-startup.sh",
        "scripts/security-audit.py",
        "python3 scripts/create_release_evidence.py",
    )
    positions = [active_text.find(snippet) for snippet in order_names]
    if all(position >= 0 for position in positions) and positions != sorted(positions):
        violations.append("build→jar再現性→release package→measurement gate→built jar smoke→OSV→署名evidence生成のstep順が不正です")
    uses = re.findall(r"^\s*uses:\s*([^\s#]+)", text, flags=re.MULTILINE)
    if not uses:
        violations.append("release evidence workflowにuses stepがありません")
    for use in uses:
        if "@" not in use:
            violations.append(f"外部Actionがpinされていません: {use}")
            continue
        _name, ref = use.rsplit("@", 1)
        if not re.fullmatch(r"[0-9a-f]{40}", ref):
            violations.append(f"外部Actionがcommit SHA pinではありません: {use}")
    lines = text.splitlines()
    job_permissions: dict[str, str] | None = None
    for index, line in enumerate(lines):
        if line.strip() != "signed-release-evidence:":
            continue
        permissions: dict[str, str] = {}
        in_job_permissions = False
        for candidate in lines[index + 1:]:
            if candidate.startswith("    steps:"):
                break
            if candidate == "    permissions:":
                in_job_permissions = True
                continue
            if in_job_permissions:
                if candidate.strip().startswith("#"):
                    continue
                if candidate.startswith("      ") and ":" in candidate:
                    key, value = candidate.strip().split(":", 1)
                    permissions[key] = value.strip()
                    continue
                if candidate.strip():
                    break
        job_permissions = permissions
        break
    if job_permissions is None:
        violations.append("job permissionsがありません")
    else:
        if job_permissions.get("contents") != "read" or job_permissions.get("id-token") != "write":
            violations.append(f"job permissionsが最小構成ではありません: {job_permissions}")
        unexpected = sorted(set(job_permissions) - {"contents", "id-token"})
        if unexpected:
            violations.append(f"job permissionsへ余分な権限があります: {unexpected}")
    return violations


def check() -> list[str]:
    violations: list[str] = []
    if not WORKFLOW.is_file():
        return ["release evidence workflowがありません: .github/workflows/release-evidence.yml"]
    violations.extend(validate_text(WORKFLOW.read_text(encoding="utf-8")))
    if not TAG_SCRIPT.is_file():
        violations.append("scripts/check_release_tag.pyがありません")
    gate = ROOT / "scripts/run-verification-gate.sh"
    if gate.is_file():
        gate_text = gate.read_text(encoding="utf-8")
        for snippet in (
            "python3 scripts/check_release_evidence_workflow.py check",
            "python3 scripts/check_release_evidence_workflow.py selftest",
            "python3 scripts/check_release_tag.py check",
            "python3 scripts/check_release_tag.py selftest",
        ):
            if snippet not in gate_text:
                violations.append(f"verification gateへrelease evidence workflow検査がありません: {snippet}")
    security_doc = ROOT / "docs/76_security_supply_chain.md"
    if security_doc.is_file() and ".github/workflows/release-evidence.yml" not in security_doc.read_text(encoding="utf-8"):
        violations.append("docs/76へrelease evidence署名workflowの参照がありません")
    create_script = ROOT / "scripts/create_release_evidence.py"
    if create_script.is_file():
        create_text = create_script.read_text(encoding="utf-8")
        violations.extend(validate_gate_record_alignment(create_text))
        violations.extend(validate_run_record_alignment(create_text))
        violations.extend(validate_reproducible_record_alignment(create_text))
    else:
        violations.append("scripts/create_release_evidence.pyがありません")
    release_doc = ROOT / "docs/43_release_plan.md"
    if release_doc.is_file() and ".github/workflows/release-evidence.yml" not in release_doc.read_text(encoding="utf-8"):
        violations.append("docs/43へrelease evidence署名workflowの参照がありません")
    return violations


def selftest() -> int:
    valid = "\n".join(REQUIRED_SNIPPETS) + "\n"
    valid += "      - name: Checkout\n        uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1\n"
    valid += "  signed-release-evidence:\n    permissions:\n      contents: read\n      id-token: write\n    steps:\n"
    failures: list[str] = []

    def expect(name: str, text: str, should_pass: bool, expected: str = "") -> None:
        violations = validate_text(text)
        passed = not violations
        if passed != should_pass:
            failures.append(f"{name}の結果が期待と違います: {violations}")
        elif expected and not any(expected in violation for violation in violations):
            failures.append(f"{name}のfail理由が期待と違います: {violations}")

    expect("正常fixture", valid, True)
    expect("署名必須欠落", valid.replace('UNDERSTORY_RELEASE_REQUIRE_SIGNED: "1"', ""), False, "UNDERSTORY_RELEASE_REQUIRE_SIGNED")
    expect("upload欠落", valid.replace("actions/upload-artifact@cf430e030ddbb5b0abf93d22962f4752f3646cd9", ""), False, "upload-artifact")
    expect("再現性step欠落", valid.replace("python3 scripts/check_reproducible_build.py verify-built-jar", ""), False, "check_reproducible_build")
    expect("measurement gate欠落", valid.replace("python3 scripts/check_measurement_release_gate.py check", ""), False, "check_measurement_release_gate")
    expect("OSV監査欠落", valid.replace("scripts/security-audit.py", ""), False, "security-audit")
    reordered = valid.replace("scripts/gradle-run.sh build\npython3 scripts/check_reproducible_build.py verify-built-jar", "python3 scripts/check_reproducible_build.py verify-built-jar\nscripts/gradle-run.sh build")
    expect("再現性step順不正", reordered, False, "step順")
    repro = "python3 scripts/check_reproducible_build.py verify-built-jar"
    expect("再現性stepがcommentのみ", valid.replace(repro, f"# {repro}"), False, "check_reproducible_build")
    expect("先頭commentは順序へ影響しない", f"# {repro}\n" + valid, True)
    commented_reordered = valid.replace(f"{repro}\n", f"# {repro}\n", 1).replace(
        "python3 scripts/create_release_evidence.py",
        f"python3 scripts/create_release_evidence.py\n{repro}",
        1,
    )
    expect("comment残置では順序不正を誤通過しない", commented_reordered, False, "step順")
    expect("major pin", valid.replace("actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1", "actions/checkout@v7"), False, "commit SHA pin")
    expect("秘密情報", valid + "\nCOSIGN_PASSWORD: x\n", False, "COSIGN_PASSWORD")
    expect("公開操作混入", valid + "\ngh release create x\n", False, "gh release create")
    expect("余分な権限", valid.replace("    permissions:\n      contents: read\n      id-token: write\n", "    permissions:\n      contents: write\n      id-token: write\n      packages: write\n"), False, "余分な権限")
    aligned = (
        "TAG_CI_RELEASE_GATES\n"
        'f"tag_ci_{key}={command}"\n'
        "for key, _label, command in TAG_CI_RELEASE_GATES\n"
    )
    if validate_gate_record_alignment(aligned):
        failures.append(f"gate記録alignment fixtureがpassしません: {validate_gate_record_alignment(aligned)}")
    missing_alignment = aligned.replace('f"tag_ci_{key}={command}"', "")
    if not any("tag_ci_{key}" in violation for violation in validate_gate_record_alignment(missing_alignment)):
        failures.append("gate記録alignmentのrecord生成欠落fixtureがfailしません")
    commented_alignment = aligned.replace('f"tag_ci_{key}={command}"', '# f"tag_ci_{key}={command}"')
    if not validate_gate_record_alignment(commented_alignment):
        failures.append("gate記録alignmentのcommentのみfixtureがfailしません")
    expect("run id env欠落", valid.replace("UNDERSTORY_RELEASE_RUN_ID", ""), False, "UNDERSTORY_RELEASE_RUN_ID")
    run_aligned = "\n".join((*RELEASE_RUN_ENV_KEYS, "WORKFLOW_RUN.txt", "workflow_run_metadata", 'f"workflow_run={run_display}"', 'run_metadata["status"] != "github-actions-run"', "GitHub Actions run情報がないため署名を実行しません")) + "\n"
    if validate_run_record_alignment(run_aligned):
        failures.append(f"run記録alignment fixtureがpassしません: {validate_run_record_alignment(run_aligned)}")
    missing_run_alignment = run_aligned.replace('f"workflow_run={run_display}"', "")
    if not any("workflow_run" in violation for violation in validate_run_record_alignment(missing_run_alignment)):
        failures.append("run記録alignmentのverification行欠落fixtureがfailしません")
    commented_run_alignment = run_aligned.replace('f"workflow_run={run_display}"', '# f"workflow_run={run_display}"')
    if not validate_run_record_alignment(commented_run_alignment):
        failures.append("run記録alignmentのcommentのみfixtureがfailしません")
    repro_aligned = "\n".join(("REPRODUCIBLE_BUILD.txt", "reproducible_build_report", "reproducible_build_result", "reproducible_build_first_sha256", "reproducible_build_rebuilt_sha256", "reproducible_build_unavailable", "reproducible build reportが不正なため署名を実行しません")) + "\n"
    if validate_reproducible_record_alignment(repro_aligned):
        failures.append(f"reproducible記録alignment fixtureがpassしません: {validate_reproducible_record_alignment(repro_aligned)}")
    missing_repro_alignment = repro_aligned.replace("reproducible_build_result", "")
    if not any("reproducible_build_result" in violation for violation in validate_reproducible_record_alignment(missing_repro_alignment)):
        failures.append("reproducible記録alignmentのverification行欠落fixtureがfailしません")
    commented_repro_alignment = repro_aligned.replace("reproducible_build_result", "# reproducible_build_result")
    if not validate_reproducible_record_alignment(commented_repro_alignment):
        failures.append("reproducible記録alignmentのcommentのみfixtureがfailしません")
    if failures:
        for failure in failures:
            print(f"release evidence workflow selftest FAIL: {failure}", file=sys.stderr)
        return 1
    print("release evidence workflow selftest passed: required reproducibility/measurement/osv/order/comment/signing/upload/pin/permissions/gate-record/workflow-run/reproducible-record fixtures are verified")
    return 0


def print_result(violations: list[str]) -> int:
    if violations:
        for violation in violations:
            print(f"release evidence workflow check FAIL: {violation}", file=sys.stderr)
        return 1
    print("release evidence workflow check passed: tag/OIDC/cosign/signing/artifact/pin boundary is consistent")
    return 0


def main() -> int:
    if len(sys.argv) != 2 or sys.argv[1] not in {"check", "selftest"}:
        print("使い方: python3 scripts/check_release_evidence_workflow.py [check|selftest]", file=sys.stderr)
        return 2
    if sys.argv[1] == "selftest":
        return selftest()
    return print_result(check())


if __name__ == "__main__":
    raise SystemExit(main())
