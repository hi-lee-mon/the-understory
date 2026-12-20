#!/usr/bin/env python3
"""公開jarのrelease evidenceを生成する。

生成物はgit管理外の `mod/build/release-evidence/` へ出す。署名は任意であり、
`UNDERSTORY_RELEASE_SIGN=1` かつcosignが使える場合だけ公式推奨のsigstore bundle形式で試行する。
cosign未導入なら未署名であることを明記したchecksum証跡を生成し、署名実行に失敗した場合はerrorにする。
`UNDERSTORY_RELEASE_REQUIRE_SIGNED=1` の公開CIでは、何らかの理由でsignedにならなければerrorにする。
"""

from __future__ import annotations

import os
import shutil
import subprocess
import sys
import tempfile
from datetime import datetime, timezone
from pathlib import Path

from release_evidence_common import (
    TAG_CI_RELEASE_GATES,
    evidence_dir_for,
    find_built_jar,
    sha256_file,
)
import release_evidence_common


def git_head(root: Path) -> str:
    result = subprocess.run(
        ["git", "-C", str(root), "rev-parse", "HEAD"],
        check=False,
        text=True,
        capture_output=True,
    )
    if result.returncode != 0:
        return "unknown"
    return result.stdout.strip() or "unknown"


def attempt_cosign(jar_path: Path, env: dict[str, str]) -> tuple[str, str, list[Path], str | None]:
    if env.get("UNDERSTORY_RELEASE_SIGN") != "1":
        return "unsigned", "signing_not_requested", [], None
    cosign = shutil.which("cosign", path=env.get("PATH"))
    if cosign is None:
        return "unsigned", "cosign_not_installed", [], None

    bundle = jar_path.with_name(jar_path.name + ".sigstore.json")
    command = [
        cosign,
        "sign-blob",
        "--yes",
        "--bundle",
        str(bundle),
        str(jar_path),
    ]
    signer = "cosign-keyless-bundle"
    try:
        result = subprocess.run(command, check=False, text=True, capture_output=True, timeout=180)
    except subprocess.TimeoutExpired:
        if bundle.exists():
            bundle.unlink()
        return "unsigned", "cosign_timeout", [], "cosign署名が180秒以内に完了しませんでした"
    if result.returncode == 0 and bundle.is_file() and bundle.stat().st_size > 0:
        return "signed", signer, [bundle], None
    if bundle.exists():
        bundle.unlink()
    reason = f"cosign_failed_exit_{result.returncode}"
    return "unsigned", reason, [], f"cosign署名要求が失敗しました: {reason}"


def write_release_evidence(
    root: Path,
    jar: Path,
    target_dir: Path,
    digest: str,
    signature_status: str,
    signature_reason: str,
    release_channel: str = "local",
    release_ref: str = "",
) -> None:
    generated_at = datetime.now(timezone.utc).isoformat(timespec="seconds").replace("+00:00", "Z")
    commit = git_head(root)
    relative_dir = target_dir.relative_to(root).as_posix()
    (target_dir / "SHA256SUMS.txt").write_text(f"{digest}  {jar.name}\n", encoding="utf-8")
    (target_dir / "SIGNATURE_STATUS.txt").write_text(
        "\n".join(
            [
                f"status={signature_status}",
                f"method={signature_reason}",
                "policy=checksum_required_signature_required_on_tag_ci",
                f"release_channel={release_channel}",
                f"release_ref={release_ref}",
                "",
            ]
        ),
        encoding="utf-8",
    )
    (target_dir / "verification.txt").write_text(
        "\n".join(
            [
                f"jar={jar.name}",
                f"sha256={digest}",
                "verify_evidence=python3 scripts/check_release_evidence.py verify",
                "verify_checksum=sha256sum -c SHA256SUMS.txt",
                "verify_reproducible_build=python3 scripts/check_reproducible_build.py verify-built-jar",
                *(
                    f"tag_ci_{key}={command}"
                    for key, _label, command in TAG_CI_RELEASE_GATES
                ),
                "compare_three_channels=download each published jar and compare sha256 before upload completion is recorded",
                "verify_sigstore=cosign verify-blob --bundle " + jar.name + ".sigstore.json --certificate-oidc-issuer https://token.actions.githubusercontent.com --certificate-identity-regexp '^https://github\\.com/hi-lee-mon/the-understory/\\.github/workflows/release-evidence\\.yml@' " + jar.name,
                "",
            ]
        ),
        encoding="utf-8",
    )
    signature_lines = (
        "- 署名: **あり**（方法: "
        + signature_reason
        + "。sigstore bundleをjarと一緒に添付）"
        if signature_status == "signed"
        else "- 署名: **なし**（checksum証跡だけのlocal/dev証跡。公開操作ではtag CIの署名済みartifactを使う）"
    )
    tag_ci_gate_lines = "\n".join(
        f"- {label}: `{command}`"
        for _key, label, command in TAG_CI_RELEASE_GATES
    )
    (target_dir / "release-evidence.md").write_text(
        f"""# The Understory release evidence

- generated_at: {generated_at}
- commit: `{commit}`
- jar: `{jar.name}`
- SHA-256: `{digest}`
- release_channel: `{release_channel}`
- release_ref: `{release_ref or "local"}`
{signature_lines}

## 公開操作での使い方

1. このdirectory `{relative_dir}` のjarと `SHA256SUMS.txt` をGitHub Releases / Modrinth / CurseForgeへ同じものとして添付する。署名がある時は `.sigstore.json` も添付する
2. 掲載後に各系統でダウンロードしたjarのSHA-256が `{digest}` と一致することを確認する
3. 一致確認を公開実施票（`RP-`）へ記録する

## tag CI公開gate

tag CI経路では、evidence生成前に次の確認が成功する。local/dev evidenceは署名statusが示すとおり予備確認なので、この節だけをtag CI実施済み証明と読まない。

{tag_ci_gate_lines}
- jar byte再現性: `python3 scripts/check_reproducible_build.py verify-built-jar`

## 検証コマンド

```bash
python3 scripts/check_release_evidence.py verify
cd {relative_dir} && sha256sum -c SHA256SUMS.txt
# 署名済みartifactでは次も確認する（jar名は実際のfile名へ合わせる）
cosign verify-blob --bundle {jar.name}.sigstore.json \
  --certificate-oidc-issuer https://token.actions.githubusercontent.com \
  --certificate-identity-regexp '^https://github\.com/hi-lee-mon/the-understory/\.github/workflows/release-evidence\.yml@' \
  {jar.name}
```

## 公開実施票へ貼る欄

```text
jar: {jar.name}
sha256: {digest}
release evidence: {relative_dir}
signature status: {signature_status} ({signature_reason})
```
""",
        encoding="utf-8",
    )


def create_release_evidence(root: Path, env: dict[str, str] | None = None) -> tuple[Path | None, list[str]]:
    env = dict(os.environ if env is None else env)
    jar, violations = find_built_jar(root)
    if jar is None:
        return None, violations
    digest = sha256_file(jar)
    target_dir = evidence_dir_for(root, jar.name)
    if target_dir.exists():
        shutil.rmtree(target_dir)
    target_dir.mkdir(parents=True)
    jar_copy = target_dir / jar.name
    shutil.copy2(jar, jar_copy)
    copy_digest = sha256_file(jar_copy)
    if copy_digest != digest:
        violations.append("release evidenceへのjarコピーが元jarと一致しません")
        return None, violations

    signature_status, signature_reason, _signature_files, signature_error = attempt_cosign(jar_copy, env)
    write_release_evidence(root, jar, target_dir, digest, signature_status, signature_reason, env.get("UNDERSTORY_RELEASE_CHANNEL", "local"), env.get("UNDERSTORY_RELEASE_REF", ""))
    if signature_error is not None:
        violations.append(signature_error)
    if env.get("UNDERSTORY_RELEASE_REQUIRE_SIGNED") == "1" and signature_status != "signed":
        violations.append(f"署名必須のrelease evidenceがsignedではありません: {signature_status}/{signature_reason}")
    return target_dir, violations


def create_fixture_root(root: Path) -> Path:
    libs = root / "mod/build/libs"
    libs.mkdir(parents=True)
    (root / "mod").mkdir(exist_ok=True)
    (root / "mod/gradle.properties").write_text("mod_version=0.2.0\nminecraft_version=1.21.1\n", encoding="utf-8")
    jar = libs / "understory-1.21.1-0.2.0.jar"
    jar.write_bytes(b"fixture-jar")
    return jar


def selftest() -> int:
    failures: list[str] = []
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        create_fixture_root(root)
        target, violations = create_release_evidence(root, {})
        if violations or target is None:
            failures.append(f"valid fixtureが生成できません: {violations}")
        else:
            for required in ("SHA256SUMS.txt", "release-evidence.md", "verification.txt", "SIGNATURE_STATUS.txt"):
                if not (target / required).is_file():
                    failures.append(f"生成物がありません: {required}")
            if "status=unsigned" not in (target / "SIGNATURE_STATUS.txt").read_text(encoding="utf-8"):
                failures.append("署名未要求時にunsignedが記録されていません")
            stale = target / "stale.txt"
            stale.write_text("stale", encoding="utf-8")
            target2, violations2 = create_release_evidence(root, {"UNDERSTORY_RELEASE_SIGN": "1", "PATH": str(root / "no-bin")})
            if violations2 or target2 is None:
                failures.append(f"cosignなし署名要求fixtureが生成できません: {violations2}")
            elif stale.exists():
                failures.append("再生成時に古い証跡が残っています")
            _target3, violations3 = create_release_evidence(root, {"UNDERSTORY_RELEASE_SIGN": "1", "UNDERSTORY_RELEASE_REQUIRE_SIGNED": "1", "PATH": str(root / "no-bin")})
            if not any("署名必須のrelease evidenceがsignedではありません" in violation for violation in violations3):
                failures.append(f"署名必須fixtureがfailしませんでした: {violations3}")
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        jar = create_fixture_root(root)
        jar.with_name("understory-extra.jar").write_bytes(b"extra")
        _target, violations = create_release_evidence(root, {})
        if not any("1件ではありません" in violation for violation in violations):
            failures.append(f"複数jar fixtureがfailしませんでした: {violations}")
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        create_fixture_root(root)
        bin_dir = root / "bin"
        bin_dir.mkdir()
        cosign = bin_dir / "cosign"
        cosign.write_text("#!/bin/sh\nexit 7\n", encoding="utf-8")
        cosign.chmod(0o755)
        target, violations = create_release_evidence(root, {"UNDERSTORY_RELEASE_SIGN": "1", "PATH": str(bin_dir)})
        if not any("cosign署名要求が失敗しました" in violation for violation in violations):
            failures.append(f"cosign失敗fixtureがfailしませんでした: {violations}")
        if target is not None and "status=unsigned" not in (target / "SIGNATURE_STATUS.txt").read_text(encoding="utf-8"):
            failures.append("cosign失敗時にunsigned statusが残っていません")
    if failures:
        for failure in failures:
            print(f"release evidence create selftest FAIL: {failure}", file=sys.stderr)
        return 1
    print("release evidence create selftest PASS: unsigned generation, regeneration cleanup, missing-cosign fallback, required-signing failure, failing-cosign error, multi-jar failure are verified")
    return 0


def main() -> int:
    if len(sys.argv) == 2 and sys.argv[1] == "selftest":
        return selftest()
    if len(sys.argv) != 1:
        print("使い方: python3 scripts/create_release_evidence.py [selftest]", file=sys.stderr)
        return 2
    target, violations = create_release_evidence(release_evidence_common.ROOT)
    if violations or target is None:
        for violation in violations:
            print(f"release evidence create FAIL: {violation}", file=sys.stderr)
        return 1
    print(f"release evidence create PASS: {target.relative_to(release_evidence_common.ROOT).as_posix()}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
