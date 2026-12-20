#!/usr/bin/env python3
"""release evidenceの静的運用と生成物を検査する。"""

from __future__ import annotations

import json
import re
import subprocess
import sys
import tempfile
from pathlib import Path

import create_release_evidence
from release_evidence_common import (
    EVIDENCE_ROOT,
    REQUIRED_EVIDENCE_FILES,
    REPRODUCIBLE_BUILD_COMMAND,
    REPRODUCIBLE_BUILD_KEYS,
    TAG_CI_RELEASE_GATES,
    reproducible_build_lines,
    ROOT,
    evidence_dir_for,
    find_built_jar,
    parse_signature_status,
    read_text,
    sha256_file,
)


def git_tracked_build_files(root: Path) -> tuple[list[str], str | None]:
    result = subprocess.run(
        ["git", "-C", str(root), "ls-files", "mod/build"],
        check=False,
        text=True,
        capture_output=True,
    )
    if result.returncode != 0:
        return [], result.stderr.strip() or "git ls-files failed"
    return [line for line in result.stdout.splitlines() if line], None


def static_check(root: Path = ROOT, *, inspect_git: bool = True) -> list[str]:
    violations: list[str] = []
    create_script = root / "scripts/create_release_evidence.py"
    check_script = root / "scripts/check_release_evidence.py"
    common_script = root / "scripts/release_evidence_common.py"
    for path in (create_script, check_script, common_script):
        if not path.is_file():
            violations.append(f"release evidence scriptがありません: {path.relative_to(root)}")
    gitignore = root / "mod/.gitignore"
    if not gitignore.is_file():
        violations.append("mod/.gitignoreがありません")
    elif not any(line.strip() == "build/" for line in read_text(gitignore).splitlines()):
        violations.append("mod/.gitignoreがbuild/を除外していません")
    gate = root / "scripts/run-verification-gate.sh"
    if not gate.is_file():
        violations.append("run-verification-gate.shがありません")
    else:
        gate_text = read_text(gate)
        for snippet in (
            "python3 scripts/check_release_evidence.py check",
            "python3 scripts/check_release_evidence.py selftest",
            "python3 scripts/create_release_evidence.py",
            "python3 scripts/check_release_evidence.py verify",
        ):
            if snippet not in gate_text:
                violations.append(f"verification gateへrelease evidence工程がありません: {snippet}")
    security_doc = root / "docs/76_security_supply_chain.md"
    if not security_doc.is_file():
        violations.append("docs/76_security_supply_chain.mdがありません")
    else:
        security_text = read_text(security_doc)
        for snippet in ("scripts/create_release_evidence.py", "cosign keyless", "checksum証跡"):
            if snippet not in security_text:
                violations.append(f"docs/76へrelease evidence運用がありません: {snippet}")
    release_doc = root / "docs/43_release_plan.md"
    if not release_doc.is_file():
        violations.append("docs/43_release_plan.mdがありません")
    elif "scripts/create_release_evidence.py" not in read_text(release_doc):
        violations.append("docs/43 §3.4へrelease evidence生成の参照がありません")
    if inspect_git:
        tracked, git_error = git_tracked_build_files(root)
        if git_error is not None:
            violations.append(f"mod/build配下のtracked混入を確認できません: {git_error}")
        elif tracked:
            violations.append(f"mod/build配下がgit管理へ混入しています: {tracked}")
    return violations


def validate_workflow_run(target: Path, evidence_text: str, verification_text: str, signature_state: str) -> list[str]:
    violations: list[str] = []
    run_path = target / "WORKFLOW_RUN.txt"
    if not run_path.is_file():
        return violations
    values = parse_signature_status(read_text(run_path))
    state = values.get("status", "")
    if state == "local-no-actions-run":
        unexpected = sorted(set(values) - {"status"})
        if unexpected:
            violations.append(f"local-no-actions-runなのにrun情報があります: {unexpected}")
        expected_display = state
    elif state == "github-actions-run":
        required = ("server_url", "repository", "run_id", "run_attempt", "run_sha", "run_ref", "run_url")
        missing = [key for key in required if not values.get(key)]
        if missing:
            violations.append(f"WORKFLOW_RUN.txtに必要情報がありません: {missing}")
            expected_display = state
        else:
            server_url = values["server_url"].rstrip("/")
            repository = values["repository"]
            run_id = values["run_id"]
            run_attempt = values["run_attempt"]
            expected_url = f"{server_url}/{repository}/actions/runs/{run_id}/attempts/{run_attempt}"
            if values["run_url"] != expected_url:
                violations.append(f"WORKFLOW_RUN.txtのrun_urlがrun id/attemptと一致しません: {values['run_url']} != {expected_url}")
            if server_url != "https://github.com" or repository != "hi-lee-mon/the-understory":
                violations.append(f"WORKFLOW_RUN.txtのrepository境界が不正です: {server_url}/{repository}")
            if not run_id.isdigit() or not run_attempt.isdigit():
                violations.append("WORKFLOW_RUN.txtのrun id/attemptが数字ではありません")
            if not re.fullmatch(r"[0-9a-f]{40}", values["run_sha"]):
                violations.append("WORKFLOW_RUN.txtのrun_shaが40桁hexではありません")
            if not values["run_ref"]:
                violations.append("WORKFLOW_RUN.txtのrun_refがありません")
            elif re.search(r"\s", values["run_ref"]):
                violations.append("WORKFLOW_RUN.txtのrun_refへ空白があります")
            if any(re.search(r"[\r\n]", values[key]) for key in ("server_url", "repository", "run_id", "run_attempt", "run_sha", "run_url")):
                violations.append("WORKFLOW_RUN.txtのrun情報へ改行があります")
            expected_display = values["run_url"]
    elif state == "invalid-incomplete":
        violations.append("WORKFLOW_RUN.txtがinvalid-incompleteです。公開物に使えません")
        expected_display = state
    else:
        violations.append(f"WORKFLOW_RUN.txtのstatusが不正です: {state}")
        expected_display = ""

    if expected_display:
        verification_values = parse_signature_status(verification_text)
        if verification_values.get("workflow_run") != expected_display:
            violations.append(f"verification.txtとWORKFLOW_RUN.txtが一致しません: workflow_run={expected_display}")
        evidence_lines = evidence_text.splitlines()
        if state == "github-actions-run" and not missing:
            expected_evidence_lines = (
                f"- run: {values['run_url']}",
                f"- run_id: `{values['run_id']}`",
                f"- run_attempt: `{values['run_attempt']}`",
                f"- run_sha: `{values['run_sha']}`",
                f"- run_ref: `{values['run_ref']}`",
            )
        if state == "github-actions-run" and not missing:
            missing_lines = [line for line in expected_evidence_lines if line not in evidence_lines]
        else:
            expected_prefix = f"- status: `{state}`"
            missing_lines = [] if any(candidate.startswith(expected_prefix) for candidate in evidence_lines) else [expected_prefix]
        if missing_lines:
            violations.append(f"release-evidence.mdとWORKFLOW_RUN.txtが一致しません: {missing_lines}")
    if "## GitHub Actions run" not in evidence_text:
        violations.append("release-evidence.mdにGitHub Actions run節がありません")
    if signature_state == "signed" and state != "github-actions-run":
        violations.append("signed evidenceにGitHub Actions run情報がありません")
    return violations


def validate_reproducible_build(target: Path, evidence_text: str, verification_text: str, jar_name: str, copy_digest: str) -> list[str]:
    violations: list[str] = []
    report_path = target / "REPRODUCIBLE_BUILD.txt"
    if not report_path.is_file():
        return violations
    report_text = read_text(report_path)
    values = parse_signature_status(report_text)
    required = REPRODUCIBLE_BUILD_KEYS
    missing = [key for key in required if not values.get(key)]
    if missing:
        violations.append(f"REPRODUCIBLE_BUILD.txtに必要情報がありません: {missing}")
    unexpected = sorted(set(values) - set(required))
    if unexpected:
        violations.append(f"REPRODUCIBLE_BUILD.txtへ未知のkeyがあります: {unexpected}")
    if not missing and not unexpected:
        expected_lines = reproducible_build_lines(values)
        if report_text.splitlines() != expected_lines:
            violations.append("REPRODUCIBLE_BUILD.txtが正規のkey順/行形式ではありません")
    if values.get("jar_name") and values["jar_name"] != jar_name:
        violations.append(f"REPRODUCIBLE_BUILD.txtのjar名が一致しません: {values['jar_name']} != {jar_name}")
    for key in ("first_sha256", "rebuilt_sha256"):
        if values.get(key) and not re.fullmatch(r"[0-9a-f]{64}", values[key]):
            violations.append(f"REPRODUCIBLE_BUILD.txtの{key}が64桁hexではありません")
    if values.get("result") and values["result"] != "match":
        violations.append(f"REPRODUCIBLE_BUILD.txtのresultがmatchではありません: {values['result']}")
    if values.get("first_sha256") and values.get("rebuilt_sha256") and values["first_sha256"] != values["rebuilt_sha256"]:
        violations.append("REPRODUCIBLE_BUILD.txtのfirst/rebuilt SHAが一致しません")
    if values.get("first_sha256") and values["first_sha256"] != copy_digest:
        violations.append("REPRODUCIBLE_BUILD.txtがevidence jarと一致しません")
    if values.get("command") and values["command"] != REPRODUCIBLE_BUILD_COMMAND:
        violations.append(f"REPRODUCIBLE_BUILD.txtのcommandが一致しません: {values['command']}")

    verification_values = parse_signature_status(verification_text)
    expected_verification = {
        "reproducible_build_result": values.get("result", ""),
        "reproducible_build_first_sha256": values.get("first_sha256", ""),
        "reproducible_build_rebuilt_sha256": values.get("rebuilt_sha256", ""),
    }
    for key, expected in expected_verification.items():
        if verification_values.get(key) != expected:
            violations.append(f"verification.txtとREPRODUCIBLE_BUILD.txtが一致しません: {key}={expected}")
    evidence_lines = evidence_text.splitlines()
    expected_evidence_lines = (
        f"- result: `{values.get('result', '')}`",
        f"- first_sha256: `{values.get('first_sha256', '')}`",
        f"- rebuilt_sha256: `{values.get('rebuilt_sha256', '')}`",
    )
    missing_lines = [line for line in expected_evidence_lines if line not in evidence_lines]
    if missing_lines:
        violations.append(f"release-evidence.mdとREPRODUCIBLE_BUILD.txtが一致しません: {missing_lines}")
    if "## jar byte再現性" not in evidence_text:
        violations.append("release-evidence.mdにjar byte再現性節がありません")
    return violations


def verify_evidence(root: Path = ROOT) -> list[str]:
    violations: list[str] = []
    jar, jar_violations = find_built_jar(root)
    violations.extend(jar_violations)
    if jar is None:
        return violations
    target = evidence_dir_for(root, jar.name)
    if not target.is_dir():
        return violations + [f"release evidence directoryがありません: {target.relative_to(root).as_posix()}"]
    for required in REQUIRED_EVIDENCE_FILES:
        if not (target / required).is_file():
            violations.append(f"release evidenceに必須fileがありません: {required}")
    jar_copy = target / jar.name
    if not jar_copy.is_file():
        violations.append("release evidenceへjarがコピーされていません")
        return violations

    original_digest = sha256_file(jar)
    copy_digest = sha256_file(jar_copy)
    if original_digest != copy_digest:
        violations.append("evidence jarとbuild jarのSHA-256が一致しません")
    sums_path = target / "SHA256SUMS.txt"
    if sums_path.is_file():
        raw_lines = [line for line in read_text(sums_path).splitlines() if line.strip()]
        expected_line = f"{copy_digest}  {jar.name}"
        if raw_lines != [expected_line]:
            violations.append(f"SHA256SUMS.txtがevidence jarと1行形式で一致しません: {raw_lines}")
    evidence_text = ""
    evidence_md = target / "release-evidence.md"
    if evidence_md.is_file():
        evidence_text = read_text(evidence_md)
        text = evidence_text
        for snippet in (jar.name, copy_digest, "公開実施票", "tag CI公開gate", "python3 scripts/check_release_evidence.py verify", "cosign verify-blob", "certificate-identity-regexp"):
            if snippet not in text:
                violations.append(f"release-evidence.mdに必要情報がありません: {snippet}")
        for _key, label, command in TAG_CI_RELEASE_GATES:
            if label not in text or command not in text:
                violations.append(f"release-evidence.mdにtag CI公開gateがありません: {label}")
    verification_text = ""
    verification = target / "verification.txt"
    if verification.is_file():
        verification_text = read_text(verification)
        text = verification_text
        for snippet in (copy_digest, "sha256sum -c SHA256SUMS.txt", "python3 scripts/check_release_evidence.py verify", "cosign verify-blob", "certificate-oidc-issuer"):
            if snippet not in text:
                violations.append(f"verification.txtに必要情報がありません: {snippet}")
        for key, _label, command in TAG_CI_RELEASE_GATES:
            if f"tag_ci_{key}={command}" not in text:
                violations.append(f"verification.txtにtag CI公開gateがありません: tag_ci_{key}")

    signature_state = ""
    status_path = target / "SIGNATURE_STATUS.txt"
    if status_path.is_file():
        status = parse_signature_status(read_text(status_path))
        state = status.get("status", "")
        signature_state = state
        legacy_signatures = sorted(path for path in target.glob("*.sig") if path.stat().st_size > 0)
        legacy_certificates = sorted(path for path in target.glob("*.crt") if path.stat().st_size > 0)
        bundles = sorted(path for path in target.glob("*.sigstore.json") if path.stat().st_size > 0)
        if legacy_signatures or legacy_certificates:
            violations.append("sig/crt形式ではなくsigstore bundle形式を使ってください")
        if state == "signed":
            if len(bundles) != 1:
                violations.append("signedなのに空でない.sigstore.jsonが1件ではありません")
            else:
                try:
                    bundle = json.loads(read_text(bundles[0]))
                except json.JSONDecodeError:
                    violations.append("sigstore bundleがJSONではありません")
                else:
                    if not isinstance(bundle, dict) or not str(bundle.get("mediaType", "")).startswith("application/vnd.dev.sigstore.bundle"):
                        violations.append("sigstore bundleのmediaTypeがありません")
                    verification_material = bundle.get("verificationMaterial") if isinstance(bundle, dict) else None
                    if not isinstance(verification_material, dict) or not verification_material:
                        violations.append("sigstore bundleに検証materialがありません")
                    content = None
                    if isinstance(bundle, dict):
                        content = bundle.get("dsseEnvelope") or bundle.get("messageSignature")
                    if not isinstance(content, dict) or not content:
                        violations.append("sigstore bundleに署名contentがありません")
        elif state == "unsigned":
            if bundles:
                violations.append("unsignedなのにsigstore bundleが残っています")
        else:
            violations.append(f"SIGNATURE_STATUS.txtのstatusが不正です: {state}")
    violations.extend(validate_reproducible_build(target, evidence_text, verification_text, jar.name, copy_digest))
    violations.extend(validate_workflow_run(target, evidence_text, verification_text, signature_state))
    return violations


def selftest() -> int:
    failures: list[str] = []

    def expect_failed(name: str, violations: list[str], expected: str) -> None:
        if not violations:
            failures.append(f"{name}がfailしませんでした")
        elif not any(expected in violation for violation in violations):
            failures.append(f"{name}が期待理由でfailしませんでした: {violations}")

    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        create_release_evidence.create_fixture_root(root)
        target, create_violations = create_release_evidence.create_release_evidence(root, {})
        if create_violations or target is None:
            failures.append(f"valid fixture生成に失敗しました: {create_violations}")
        elif verify_evidence(root):
            failures.append(f"valid evidence fixtureがpassしませんでした: {verify_evidence(root)}")

        sums = target / "SHA256SUMS.txt"
        sums.write_text("0" * 64 + "  understory-1.21.1-0.2.0.jar\n", encoding="utf-8")
        expect_failed("checksumずれfixture", verify_evidence(root), "SHA256SUMS.txt")

        for key, _label, command in TAG_CI_RELEASE_GATES:
            create_release_evidence.create_release_evidence(root, {})
            verification_path = target / "verification.txt"
            verification_path.write_text(read_text(verification_path).replace(f"tag_ci_{key}={command}\n", ""), encoding="utf-8")
            expect_failed(f"tag CI gate欠落fixture:{key}", verify_evidence(root), f"tag_ci_{key}")

        create_release_evidence.create_release_evidence(root, {})
        evidence_md_path = target / "release-evidence.md"
        evidence_md_path.write_text(read_text(evidence_md_path).replace("measurement公開gate", "計測gate"), encoding="utf-8")
        expect_failed("tag CI gate本文欠落fixture", verify_evidence(root), "release-evidence.mdにtag CI公開gate")

        create_release_evidence.create_release_evidence(root, {})
        verification_path = target / "verification.txt"
        verification_path.write_text(read_text(verification_path).replace("workflow_run=local-no-actions-run\n", ""), encoding="utf-8")
        expect_failed("workflow run行欠落fixture", verify_evidence(root), "workflow_run=local-no-actions-run")

        actions_env = {
            "UNDERSTORY_RELEASE_SERVER_URL": "https://github.com",
            "UNDERSTORY_RELEASE_REPOSITORY": "hi-lee-mon/the-understory",
            "UNDERSTORY_RELEASE_RUN_ID": "12345",
            "UNDERSTORY_RELEASE_RUN_ATTEMPT": "2",
            "UNDERSTORY_RELEASE_RUN_SHA": "a" * 40,
            "UNDERSTORY_RELEASE_RUN_REF": "refs/tags/v0.2.0-mc1.21.1",
        }
        create_release_evidence.create_release_evidence(root, actions_env)
        if verify_evidence(root):
            failures.append(f"GitHub Actions run fixtureがpassしませんでした: {verify_evidence(root)}")
        run_path = target / "WORKFLOW_RUN.txt"
        run_path.write_text(read_text(run_path).replace("run_id=12345", "run_id=12346"), encoding="utf-8")
        expect_failed("workflow run内部矛盾fixture", verify_evidence(root), "run_urlがrun id/attemptと一致しません")

        create_release_evidence.create_release_evidence(root, actions_env)
        run_path.write_text(read_text(run_path).replace("run_id=12345\n", ""), encoding="utf-8")
        expect_failed("workflow run必須key欠落fixture", verify_evidence(root), "必要情報がありません")

        create_release_evidence.create_release_evidence(root, {})
        repro_path = target / "REPRODUCIBLE_BUILD.txt"
        repro_backup = read_text(repro_path)
        repro_path.unlink()
        expect_failed("reproducible report欠落fixture", verify_evidence(root), "REPRODUCIBLE_BUILD.txt")
        repro_path.write_text(repro_backup, encoding="utf-8")

        create_release_evidence.create_release_evidence(root, {})
        repro_path.write_text(read_text(repro_path).replace("result=match", "result=mismatch"), encoding="utf-8")
        expect_failed("reproducible result mismatch fixture", verify_evidence(root), "resultがmatchではありません")

        create_release_evidence.create_release_evidence(root, {})
        repro_path.write_text(read_text(repro_path).replace("first_sha256=", "first_sha256=0", 1), encoding="utf-8")
        expect_failed("reproducible jar SHA矛盾fixture", verify_evidence(root), "evidence jarと一致しません")

        create_release_evidence.create_release_evidence(root, {})
        verification_path.write_text(read_text(verification_path).replace("reproducible_build_result=match\n", ""), encoding="utf-8")
        expect_failed("reproducible verification欠落fixture", verify_evidence(root), "reproducible_build_result")

        create_release_evidence.create_release_evidence(root, {})
        evidence_md_path.write_text(read_text(evidence_md_path).replace("- result: `match`", "- result: `mismatch`"), encoding="utf-8")
        expect_failed("reproducible md矛盾fixture", verify_evidence(root), "release-evidence.mdとREPRODUCIBLE_BUILD.txt")

        create_release_evidence.create_release_evidence(root, {})
        repro_path.write_text(read_text(repro_path) + "unexpected=1\n", encoding="utf-8")
        expect_failed("reproducible未知key fixture", verify_evidence(root), "未知のkey")

        source_report = root / "mod/build/reproducible-build.txt"
        source_backup = read_text(source_report)
        source_report.write_text(source_backup + "# malformed trailing line\n", encoding="utf-8")
        malformed_target, malformed_create_violations = create_release_evidence.create_release_evidence(root, {})
        if not malformed_create_violations or malformed_target is None:
            failures.append(f"非正規source reportの生成がfailしませんでした: {malformed_create_violations}")
        else:
            expect_failed("非正規source report由来artifact fixture", verify_evidence(root), "resultがmatchではありません")
        source_report.write_text(source_backup, encoding="utf-8")

        incomplete = dict(actions_env)
        incomplete.pop("UNDERSTORY_RELEASE_RUN_ATTEMPT")
        create_release_evidence.create_release_evidence(root, incomplete)
        expect_failed("workflow run incomplete fixture", verify_evidence(root), "invalid-incomplete")

        create_release_evidence.create_release_evidence(root, actions_env)
        evidence_md_path = target / "release-evidence.md"
        evidence_md_path.write_text(read_text(evidence_md_path).replace("https://github.com/hi-lee-mon/the-understory/actions/runs/12345/attempts/2", "run-url-removed"), encoding="utf-8")
        expect_failed("workflow run本文欠落fixture", verify_evidence(root), "release-evidence.mdとWORKFLOW_RUN.txt")

        create_release_evidence.create_release_evidence(root, actions_env)
        for name in ("verification.txt", "release-evidence.md"):
            path = target / name
            path.write_text(read_text(path).replace("attempts/2", "attempts/20"), encoding="utf-8")
        expect_failed("workflow run attempt前方一致fixture", verify_evidence(root), "WORKFLOW_RUN.txtが一致しません")

        create_release_evidence.create_release_evidence(root, actions_env)
        evidence_md_path.write_text(read_text(evidence_md_path).replace("- run_sha: `" + "a" * 40 + "`", "- run_sha: `" + "b" * 40 + "`"), encoding="utf-8")
        expect_failed("workflow run sha本文矛盾fixture", verify_evidence(root), "run_sha")

        create_release_evidence.create_release_evidence(root, {})
        (target / "SIGNATURE_STATUS.txt").write_text("status=signed\nmethod=fake\n", encoding="utf-8")
        expect_failed("署名status矛盾fixture", verify_evidence(root), "signedなのに")

        create_release_evidence.create_release_evidence(root, {})
        evidence_jar = target / "understory-1.21.1-0.2.0.jar"
        evidence_jar.write_bytes(b"corrupt")
        expect_failed("evidence jar差し替えfixture", verify_evidence(root), "SHA-256が一致しません")

        create_release_evidence.create_release_evidence(root, {})
        sums.write_text(read_text(sums) + "malformed line\n", encoding="utf-8")
        expect_failed("checksum形式不正fixture", verify_evidence(root), "1行形式")

        create_release_evidence.create_release_evidence(root, {})
        (target / "SIGNATURE_STATUS.txt").write_text("status=signed\nmethod=cosign-keyless-bundle\n", encoding="utf-8")
        missing_run_bundle = target / "understory-1.21.1-0.2.0.jar.sigstore.json"
        missing_run_bundle.write_text('{"mediaType":"application/vnd.dev.sigstore.bundle.v0.3+json","verificationMaterial":{"certificate":{"rawBytes":"AA"}},"messageSignature":{"signature":"AA"}}\n', encoding="utf-8")
        expect_failed("signed run情報欠落fixture", verify_evidence(root), "signed evidenceにGitHub Actions run情報がありません")

        create_release_evidence.create_release_evidence(root, actions_env)
        (target / "SIGNATURE_STATUS.txt").write_text("status=signed\nmethod=cosign-keyless-bundle\n", encoding="utf-8")
        bundle = target / "understory-1.21.1-0.2.0.jar.sigstore.json"
        bundle.write_text('{"mediaType":"application/vnd.dev.sigstore.bundle.v0.3+json","verificationMaterial":{"certificate":{"rawBytes":"AA"}},"messageSignature":{"signature":"AA"}}\n', encoding="utf-8")
        if verify_evidence(root):
            failures.append(f"signed bundle fixtureがpassしませんでした: {verify_evidence(root)}")
        bundle.write_text("not json\n", encoding="utf-8")
        expect_failed("sigstore bundle非JSON fixture", verify_evidence(root), "JSONではありません")
        bundle.write_text("{}\n", encoding="utf-8")
        expect_failed("sigstore bundle material欠落fixture", verify_evidence(root), "mediaType")
        bundle.unlink()
        (target / "legacy.sig").write_text("legacy\n", encoding="utf-8")
        expect_failed("legacy sig fixture", verify_evidence(root), "bundle形式")

    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        (root / "scripts").mkdir()
        (root / "mod").mkdir()
        for name in ("create_release_evidence.py", "check_release_evidence.py", "release_evidence_common.py"):
            (root / "scripts" / name).write_text("# fixture\n", encoding="utf-8")
        (root / "mod/.gitignore").write_text("build/\n", encoding="utf-8")
        (root / "scripts/run-verification-gate.sh").write_text(
            "python3 scripts/check_release_evidence.py check\npython3 scripts/check_release_evidence.py selftest\npython3 scripts/create_release_evidence.py\npython3 scripts/check_release_evidence.py verify\n",
            encoding="utf-8",
        )
        (root / "docs").mkdir()
        (root / "docs/76_security_supply_chain.md").write_text("scripts/create_release_evidence.py cosign keyless checksum証跡\n", encoding="utf-8")
        (root / "docs/43_release_plan.md").write_text("scripts/create_release_evidence.py\n", encoding="utf-8")
        if static_check(root, inspect_git=False):
            failures.append(f"valid static fixtureがpassしませんでした: {static_check(root, inspect_git=False)}")
        (root / "mod/.gitignore").write_text("run/\n", encoding="utf-8")
        expect_failed("build ignore欠落static fixture", static_check(root, inspect_git=False), "build/を除外")

    if failures:
        for failure in failures:
            print(f"release evidence check selftest FAIL: {failure}", file=sys.stderr)
        return 1
    print("release evidence check selftest PASS: unsigned and signed artifacts pass; checksum mismatch/malformed checksum/tag CI gate omission/workflow-run omission or contradiction/reproducible-build omission or contradiction/signature contradiction/bundle corruption/legacy sig/replaced jar/static ignore fixtures fail")
    return 0


def print_result(command: str, violations: list[str]) -> int:
    if violations:
        for violation in violations:
            print(f"release evidence {command} FAIL: {violation}", file=sys.stderr)
        return 1
    print(f"release evidence {command} PASS")
    return 0


def main() -> int:
    if len(sys.argv) != 2 or sys.argv[1] not in {"check", "verify", "selftest"}:
        print("使い方: python3 scripts/check_release_evidence.py [check|verify|selftest]", file=sys.stderr)
        return 2
    command = sys.argv[1]
    if command == "selftest":
        return selftest()
    if command == "check":
        return print_result(command, static_check())
    return print_result(command, verify_evidence())


if __name__ == "__main__":
    raise SystemExit(main())
