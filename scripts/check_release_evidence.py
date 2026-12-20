#!/usr/bin/env python3
"""release evidenceの静的運用と生成物を検査する。"""

from __future__ import annotations

import json
import subprocess
import sys
import tempfile
from pathlib import Path

import create_release_evidence
from release_evidence_common import (
    EVIDENCE_ROOT,
    REQUIRED_EVIDENCE_FILES,
    TAG_CI_RELEASE_GATES,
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
    evidence_md = target / "release-evidence.md"
    if evidence_md.is_file():
        text = read_text(evidence_md)
        for snippet in (jar.name, copy_digest, "公開実施票", "tag CI公開gate", "python3 scripts/check_release_evidence.py verify", "cosign verify-blob", "certificate-identity-regexp"):
            if snippet not in text:
                violations.append(f"release-evidence.mdに必要情報がありません: {snippet}")
        for _key, label, command in TAG_CI_RELEASE_GATES:
            if label not in text or command not in text:
                violations.append(f"release-evidence.mdにtag CI公開gateがありません: {label}")
    verification = target / "verification.txt"
    if verification.is_file():
        text = read_text(verification)
        for snippet in (copy_digest, "sha256sum -c SHA256SUMS.txt", "python3 scripts/check_release_evidence.py verify", "cosign verify-blob", "certificate-oidc-issuer"):
            if snippet not in text:
                violations.append(f"verification.txtに必要情報がありません: {snippet}")
        for key, _label, command in TAG_CI_RELEASE_GATES:
            if f"tag_ci_{key}={command}" not in text:
                violations.append(f"verification.txtにtag CI公開gateがありません: tag_ci_{key}")

    status_path = target / "SIGNATURE_STATUS.txt"
    if status_path.is_file():
        status = parse_signature_status(read_text(status_path))
        state = status.get("status", "")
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
    print("release evidence check selftest PASS: unsigned and signed artifacts pass; checksum mismatch/malformed checksum/tag CI gate omission/signature contradiction/bundle corruption/legacy sig/replaced jar/static ignore fixtures fail")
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
