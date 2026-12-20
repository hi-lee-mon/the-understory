#!/usr/bin/env python3
"""公開jarのrelease evidenceを生成する。

生成物はgit管理外の `mod/build/release-evidence/` へ出す。署名は任意であり、
`UNDERSTORY_RELEASE_SIGN=1` かつcosignが使える場合だけ試行する。署名できない場合も
未署名であることを明記したchecksum証跡を生成する。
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
    EVIDENCE_ROOT,
    evidence_dir_for,
    find_built_jar,
    parse_gradle_properties,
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


def attempt_cosign(jar_path: Path, env: dict[str, str]) -> tuple[str, str, list[Path]]:
    if env.get("UNDERSTORY_RELEASE_SIGN") != "1":
        return "unsigned", "signing_not_requested", []
    cosign = shutil.which("cosign")
    if cosign is None:
        return "unsigned", "cosign_not_installed", []

    signature = jar_path.with_name(jar_path.name + ".sig")
    certificate = jar_path.with_name(jar_path.name + ".crt")
    command = [
        cosign,
        "sign-blob",
        "--yes",
        "--output-signature",
        str(signature),
        "--output-certificate",
        str(certificate),
    ]
    signer = "cosign-keyless"
    command.append(str(jar_path))
    result = subprocess.run(command, check=False, text=True, capture_output=True, timeout=180)
    if result.returncode == 0 and signature.is_file() and signature.stat().st_size > 0:
        return "signed", signer, [signature, certificate]
    for generated in (signature, certificate):
        if generated.exists():
            generated.unlink()
    return "unsigned", f"cosign_failed_exit_{result.returncode}", []


def write_release_evidence(
    root: Path,
    jar: Path,
    target_dir: Path,
    digest: str,
    signature_status: str,
    signature_reason: str,
) -> None:
    jar_copy = target_dir / jar.name
    generated_at = datetime.now(timezone.utc).isoformat(timespec="seconds").replace("+00:00", "Z")
    commit = git_head(root)
    relative_dir = target_dir.relative_to(root).as_posix()
    (target_dir / "SHA256SUMS.txt").write_text(f"{digest}  {jar.name}\n", encoding="utf-8")
    (target_dir / "SIGNATURE_STATUS.txt").write_text(
        "\n".join(
            [
                f"status={signature_status}",
                f"method={signature_reason}",
                "policy=checksum_required_signature_optional_until_cosign_ci",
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
                "compare_three_channels=download each published jar and compare sha256 before upload completion is recorded",
                "",
            ]
        ),
        encoding="utf-8",
    )
    signature_lines = (
        "- 署名: **あり**（方法: "
        + signature_reason
        + "。sig/crtをjarと一緒に添付）"
        if signature_status == "signed"
        else "- 署名: **なし**（checksum証跡が正本。cosign keyless CIは将来の導入候補）"
    )
    (target_dir / "release-evidence.md").write_text(
        f"""# The Understory release evidence

- generated_at: {generated_at}
- commit: `{commit}`
- jar: `{jar.name}`
- SHA-256: `{digest}`
{signature_lines}

## 公開操作での使い方

1. このdirectory `{relative_dir}` のjarをGitHub Releases / Modrinth / CurseForgeへ同じものとして添付する
2. 掲載後に各系統でダウンロードしたjarのSHA-256が `{digest}` と一致することを確認する
3. 一致確認を公開実施票（`RP-`）へ記録する

## 検証コマンド

```bash
python3 scripts/check_release_evidence.py verify
cd {relative_dir} && sha256sum -c SHA256SUMS.txt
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

    signature_status, signature_reason, _signature_files = attempt_cosign(jar_copy, env)
    write_release_evidence(root, jar, target_dir, digest, signature_status, signature_reason)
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
            target2, violations2 = create_release_evidence(root, {"UNDERSTORY_RELEASE_SIGN": "1"})
            if violations2 or target2 is None:
                failures.append(f"cosignなし署名要求fixtureが生成できません: {violations2}")
            elif stale.exists():
                failures.append("再生成時に古い証跡が残っています")
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        jar = create_fixture_root(root)
        jar.with_name("understory-extra.jar").write_bytes(b"extra")
        _target, violations = create_release_evidence(root, {})
        if not any("1件ではありません" in violation for violation in violations):
            failures.append(f"複数jar fixtureがfailしませんでした: {violations}")
    if failures:
        for failure in failures:
            print(f"release evidence create selftest FAIL: {failure}", file=sys.stderr)
        return 1
    print("release evidence create selftest PASS: unsigned generation, regeneration cleanup, missing-cosign fallback, multi-jar failure are verified")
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
