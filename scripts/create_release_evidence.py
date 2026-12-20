#!/usr/bin/env python3
"""公開jarのrelease evidenceを生成する。

生成物はgit管理外の `mod/build/release-evidence/` へ出す。署名は任意であり、
`UNDERSTORY_RELEASE_SIGN=1` かつcosignが使える場合だけ公式推奨のsigstore bundle形式で試行する。
cosign未導入なら未署名であることを明記したchecksum証跡を生成し、署名実行に失敗した場合はerrorにする。
`UNDERSTORY_RELEASE_REQUIRE_SIGNED=1` の公開CIでは、何らかの理由でsignedにならなければerrorにする。
tag CIではGitHub Actions run情報も `WORKFLOW_RUN.txt` へ記録し、signed evidenceで欠けていればerrorにする。
"""

from __future__ import annotations

import os
import re
import shutil
import subprocess
import sys
import tempfile
from datetime import datetime, timezone
from pathlib import Path

from release_evidence_common import (
    RELEASE_RUN_ENV_KEYS,
    REPRODUCIBLE_BUILD_COMMAND,
    TAG_CI_RELEASE_GATES,
    evidence_dir_for,
    find_built_jar,
    parse_signature_status,
    read_text,
    reproducible_build_lines,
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


def workflow_run_metadata(env: dict[str, str]) -> tuple[dict[str, str], list[str]]:
    values = {key: env.get(key, "").strip() for key in RELEASE_RUN_ENV_KEYS}
    if not any(values.values()):
        return {"status": "local-no-actions-run"}, []

    missing = [key for key, value in values.items() if not value]
    if missing:
        metadata = {"status": "invalid-incomplete"}
        metadata.update({key.removeprefix("UNDERSTORY_RELEASE_").lower(): value for key, value in values.items() if value})
        return metadata, [f"GitHub Actions run情報が不足しています: {missing}"]

    server_url = values["UNDERSTORY_RELEASE_SERVER_URL"].rstrip("/")
    repository = values["UNDERSTORY_RELEASE_REPOSITORY"]
    run_id = values["UNDERSTORY_RELEASE_RUN_ID"]
    run_attempt = values["UNDERSTORY_RELEASE_RUN_ATTEMPT"]
    run_sha = values["UNDERSTORY_RELEASE_RUN_SHA"]
    run_ref = values["UNDERSTORY_RELEASE_RUN_REF"]
    run_url = f"{server_url}/{repository}/actions/runs/{run_id}/attempts/{run_attempt}"
    metadata = {
        "status": "github-actions-run",
        "server_url": server_url,
        "repository": repository,
        "run_id": run_id,
        "run_attempt": run_attempt,
        "run_sha": run_sha,
        "run_ref": run_ref,
        "run_url": run_url,
    }
    violations: list[str] = []
    if not server_url.startswith("https://"):
        violations.append(f"GitHub Actions server URLがhttpsではありません: {server_url}")
    if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repository):
        violations.append(f"GitHub Actions repository形式が不正です: {repository}")
    if not run_id.isdigit():
        violations.append(f"GitHub Actions run idが数字ではありません: {run_id}")
    if not run_attempt.isdigit():
        violations.append(f"GitHub Actions run attemptが数字ではありません: {run_attempt}")
    if not re.fullmatch(r"[0-9a-f]{40}", run_sha):
        violations.append(f"GitHub Actions run SHAが40桁hexではありません: {run_sha}")
    if not run_ref:
        violations.append("GitHub Actions run refがありません")
    elif re.search(r"\s", run_ref):
        violations.append(f"GitHub Actions run refへ空白があります: {run_ref}")
    if any(re.search(r"[\r\n]", value) for value in (server_url, repository, run_id, run_attempt, run_sha)):
        violations.append("GitHub Actions run情報へ改行があります")
    return metadata, violations


def reproducible_build_report(root: Path, jar: Path, digest: str) -> tuple[dict[str, str], list[str]]:
    report_path = root / "mod/build/reproducible-build.txt"
    if not report_path.is_file():
        return {}, ["reproducible build reportがありません。先に `python3 scripts/check_reproducible_build.py verify-built-jar` を実行してください"]
    report_text = read_text(report_path)
    values = parse_signature_status(report_text)
    required = ("jar_name", "first_sha256", "rebuilt_sha256", "result", "command")
    violations: list[str] = []
    if report_text.splitlines() != reproducible_build_lines(values):
        violations.append("reproducible build reportが正規のkey=value形式ではありません")
    missing = [key for key in required if not values.get(key)]
    if missing:
        violations.append(f"reproducible build reportに必要情報がありません: {missing}")
    unexpected = sorted(set(values) - set(required))
    if unexpected:
        violations.append(f"reproducible build reportへ未知のkeyがあります: {unexpected}")
    if values.get("jar_name") and values["jar_name"] != jar.name:
        violations.append(f"reproducible build reportのjar名が一致しません: {values['jar_name']} != {jar.name}")
    for key in ("first_sha256", "rebuilt_sha256"):
        if values.get(key) and not re.fullmatch(r"[0-9a-f]{64}", values[key]):
            violations.append(f"reproducible build reportの{key}が64桁hexではありません")
    if values.get("result") and values["result"] != "match":
        violations.append(f"reproducible build reportのresultがmatchではありません: {values['result']}")
    if values.get("first_sha256") and values.get("rebuilt_sha256") and values["first_sha256"] != values["rebuilt_sha256"]:
        violations.append("reproducible build reportのfirst/rebuilt SHAが一致しません")
    if values.get("first_sha256") and values["first_sha256"] != digest:
        violations.append("reproducible build reportがrelease evidence対象jarと一致しません")
    if values.get("command") and values["command"] != REPRODUCIBLE_BUILD_COMMAND:
        violations.append(f"reproducible build reportのcommandが一致しません: {values['command']}")
    return values, violations


def write_release_evidence(
    root: Path,
    jar: Path,
    target_dir: Path,
    digest: str,
    signature_status: str,
    signature_reason: str,
    release_channel: str = "local",
    release_ref: str = "",
    run_metadata: dict[str, str] | None = None,
    reproducible_report: dict[str, str] | None = None,
) -> None:
    run_metadata = run_metadata or {"status": "local-no-actions-run"}
    reproducible_report = reproducible_report or {}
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
    run_lines = [f"status={run_metadata['status']}"]
    if run_metadata["status"] == "github-actions-run":
        for key in ("server_url", "repository", "run_id", "run_attempt", "run_sha", "run_ref", "run_url"):
            run_lines.append(f"{key}={run_metadata[key]}")
    (target_dir / "WORKFLOW_RUN.txt").write_text("\n".join(run_lines) + "\n", encoding="utf-8")
    repro_values = {
        "jar_name": reproducible_report.get("jar_name", ""),
        "first_sha256": reproducible_report.get("first_sha256", ""),
        "rebuilt_sha256": reproducible_report.get("rebuilt_sha256", ""),
        "result": reproducible_report.get("result", "unavailable"),
        "command": reproducible_report.get("command", REPRODUCIBLE_BUILD_COMMAND),
    }
    (target_dir / "REPRODUCIBLE_BUILD.txt").write_text("\n".join(reproducible_build_lines(repro_values)) + "\n", encoding="utf-8")
    run_display = run_metadata.get("run_url", run_metadata["status"])
    (target_dir / "verification.txt").write_text(
        "\n".join(
            [
                f"jar={jar.name}",
                f"sha256={digest}",
                f"workflow_run={run_display}",
                "verify_evidence=python3 scripts/check_release_evidence.py verify",
                "verify_checksum=sha256sum -c SHA256SUMS.txt",
                f"verify_reproducible_build={REPRODUCIBLE_BUILD_COMMAND}",
                f"reproducible_build_result={reproducible_report.get('result', 'unavailable')}",
                f"reproducible_build_first_sha256={reproducible_report.get('first_sha256', '')}",
                f"reproducible_build_rebuilt_sha256={reproducible_report.get('rebuilt_sha256', '')}",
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
    if run_metadata["status"] == "github-actions-run":
        run_section = "\n".join(
            [
                "- status: `github-actions-run`",
                f"- run: {run_metadata['run_url']}",
                f"- run_id: `{run_metadata['run_id']}`",
                f"- run_attempt: `{run_metadata['run_attempt']}`",
                f"- run_sha: `{run_metadata['run_sha']}`",
                f"- run_ref: `{run_metadata['run_ref']}`",
            ]
        )
    elif run_metadata["status"] == "local-no-actions-run":
        run_section = "- status: `local-no-actions-run`（local/dev生成なのでGitHub Actions run情報はない）"
    else:
        run_section = "- status: `invalid-incomplete`（GitHub Actions run情報が不足している。公開物に使わない）"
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
- jar byte再現性: `{REPRODUCIBLE_BUILD_COMMAND}`

## jar byte再現性

- result: `{reproducible_report.get('result', 'unavailable')}`
- first_sha256: `{reproducible_report.get('first_sha256', '')}`
- rebuilt_sha256: `{reproducible_report.get('rebuilt_sha256', '')}`

## GitHub Actions run

{run_section}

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

    reproducible_report, reproducible_violations = reproducible_build_report(root, jar, digest)
    run_metadata, run_violations = workflow_run_metadata(env)
    if env.get("UNDERSTORY_RELEASE_SIGN") == "1" and reproducible_violations:
        signature_status = "unsigned"
        signature_reason = "reproducible_build_unavailable"
        _signature_files = []
        signature_error = "reproducible build reportが不正なため署名を実行しません"
    elif env.get("UNDERSTORY_RELEASE_SIGN") == "1" and run_metadata["status"] != "github-actions-run":
        signature_status = "unsigned"
        signature_reason = "run_metadata_unavailable"
        _signature_files = []
        signature_error = "GitHub Actions run情報がないため署名を実行しません"
    else:
        signature_status, signature_reason, _signature_files, signature_error = attempt_cosign(jar_copy, env)
    evidence_reproducible_report = dict(reproducible_report)
    if reproducible_violations:
        evidence_reproducible_report["result"] = "invalid"
    write_release_evidence(root, jar, target_dir, digest, signature_status, signature_reason, env.get("UNDERSTORY_RELEASE_CHANNEL", "local"), env.get("UNDERSTORY_RELEASE_REF", ""), run_metadata, evidence_reproducible_report)
    violations.extend(reproducible_violations)
    violations.extend(run_violations)
    if signature_status == "signed" and run_metadata["status"] != "github-actions-run":
        violations.append("signed evidenceにGitHub Actions run情報がありません")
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
    digest = sha256_file(jar)
    report = root / "mod/build/reproducible-build.txt"
    report.write_text(
        "\n".join(
            reproducible_build_lines(
                {
                    "jar_name": jar.name,
                    "first_sha256": digest,
                    "rebuilt_sha256": digest,
                    "result": "match",
                    "command": REPRODUCIBLE_BUILD_COMMAND,
                }
            )
        )
        + "\n",
        encoding="utf-8",
    )
    return jar


def actions_run_env_fixture(**overrides: str) -> dict[str, str]:
    env = {
        "UNDERSTORY_RELEASE_SERVER_URL": "https://github.com",
        "UNDERSTORY_RELEASE_REPOSITORY": "hi-lee-mon/the-understory",
        "UNDERSTORY_RELEASE_RUN_ID": "12345",
        "UNDERSTORY_RELEASE_RUN_ATTEMPT": "2",
        "UNDERSTORY_RELEASE_RUN_SHA": "a" * 40,
        "UNDERSTORY_RELEASE_RUN_REF": "refs/tags/v0.2.0-mc1.21.1",
    }
    env.update(overrides)
    return env


def selftest() -> int:
    failures: list[str] = []
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        create_fixture_root(root)
        target, violations = create_release_evidence(root, {})
        if violations or target is None:
            failures.append(f"valid fixtureが生成できません: {violations}")
        else:
            for required in ("SHA256SUMS.txt", "REPRODUCIBLE_BUILD.txt", "release-evidence.md", "verification.txt", "SIGNATURE_STATUS.txt"):
                if not (target / required).is_file():
                    failures.append(f"生成物がありません: {required}")
            if "status=unsigned" not in (target / "SIGNATURE_STATUS.txt").read_text(encoding="utf-8"):
                failures.append("署名未要求時にunsignedが記録されていません")
            if "status=local-no-actions-run" not in (target / "WORKFLOW_RUN.txt").read_text(encoding="utf-8"):
                failures.append("local生成でrun情報なしが記録されていません")
            repro_text = (target / "REPRODUCIBLE_BUILD.txt").read_text(encoding="utf-8")
            for snippet in ("result=match", "first_sha256=", "rebuilt_sha256=", f"command={REPRODUCIBLE_BUILD_COMMAND}"):
                if snippet not in repro_text:
                    failures.append(f"REPRODUCIBLE_BUILD.txtへ必要情報がありません: {snippet}")
            actions_env = {
                "UNDERSTORY_RELEASE_SERVER_URL": "https://github.com",
                "UNDERSTORY_RELEASE_REPOSITORY": "hi-lee-mon/the-understory",
                "UNDERSTORY_RELEASE_RUN_ID": "12345",
                "UNDERSTORY_RELEASE_RUN_ATTEMPT": "2",
                "UNDERSTORY_RELEASE_RUN_SHA": "a" * 40,
                "UNDERSTORY_RELEASE_RUN_REF": "refs/tags/v0.2.0-mc1.21.1",
            }
            actions_target, actions_violations = create_release_evidence(root, actions_env)
            if actions_violations or actions_target is None:
                failures.append(f"GitHub Actions run情報fixtureが生成できません: {actions_violations}")
            else:
                run_text = (actions_target / "WORKFLOW_RUN.txt").read_text(encoding="utf-8")
                for snippet in ("status=github-actions-run", "run_id=12345", "run_attempt=2", "run_url=https://github.com/hi-lee-mon/the-understory/actions/runs/12345/attempts/2"):
                    if snippet not in run_text:
                        failures.append(f"WORKFLOW_RUN.txtへ必要情報がありません: {snippet}")
            incomplete = dict(actions_env)
            incomplete.pop("UNDERSTORY_RELEASE_RUN_ATTEMPT")
            _incomplete_target, incomplete_violations = create_release_evidence(root, incomplete)
            if not any("GitHub Actions run情報が不足しています" in violation for violation in incomplete_violations):
                failures.append(f"run情報不足fixtureがfailしませんでした: {incomplete_violations}")
            create_release_evidence(root, {})
            stale = target / "stale.txt"
            stale.write_text("stale", encoding="utf-8")
            target2, violations2 = create_release_evidence(root, actions_run_env_fixture(UNDERSTORY_RELEASE_SIGN="1", PATH=str(root / "no-bin")))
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
        target, violations = create_release_evidence(root, actions_run_env_fixture(UNDERSTORY_RELEASE_SIGN="1", PATH=str(bin_dir)))
        if not any("cosign署名要求が失敗しました" in violation for violation in violations):
            failures.append(f"cosign失敗fixtureがfailしませんでした: {violations}")
        if target is not None and "status=unsigned" not in (target / "SIGNATURE_STATUS.txt").read_text(encoding="utf-8"):
            failures.append("cosign失敗時にunsigned statusが残っていません")
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        create_fixture_root(root)
        bin_dir = root / "bin"
        bin_dir.mkdir()
        cosign = bin_dir / "cosign"
        cosign.write_text('#!/bin/sh\nwhile [ "$#" -gt 0 ]; do if [ "$1" = "--bundle" ]; then shift; echo "{}" > "$1"; fi; shift; done\nexit 0\n', encoding="utf-8")
        cosign.chmod(0o755)
        target, violations = create_release_evidence(root, {"UNDERSTORY_RELEASE_SIGN": "1", "PATH": str(bin_dir)})
        if not any("GitHub Actions run情報がないため署名を実行しません" in violation for violation in violations):
            failures.append(f"run情報なし署名fixtureがfailしませんでした: {violations}")
        if target is not None and (target / "understory-1.21.1-0.2.0.jar.sigstore.json").exists():
            failures.append("run情報なしなのにsigstore bundleを生成しています")
        actions_env = {
            "UNDERSTORY_RELEASE_SIGN": "1",
            "PATH": str(bin_dir),
            "UNDERSTORY_RELEASE_SERVER_URL": "https://github.com",
            "UNDERSTORY_RELEASE_REPOSITORY": "hi-lee-mon/the-understory",
            "UNDERSTORY_RELEASE_RUN_ID": "12345",
            "UNDERSTORY_RELEASE_RUN_ATTEMPT": "2",
            "UNDERSTORY_RELEASE_RUN_SHA": "a" * 40,
            "UNDERSTORY_RELEASE_RUN_REF": "refs/tags/v0.2.0-mc1.21.1",
        }
        signed_target, signed_violations = create_release_evidence(root, actions_env)
        if signed_violations or signed_target is None:
            failures.append(f"run情報あり署名fixtureがfailしました: {signed_violations}")
        elif "status=signed" not in (signed_target / "SIGNATURE_STATUS.txt").read_text(encoding="utf-8"):
            failures.append("run情報ありでも署名できていません")
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        create_fixture_root(root)
        (root / "mod/build/reproducible-build.txt").unlink()
        bin_dir = root / "bin"
        bin_dir.mkdir()
        cosign = bin_dir / "cosign"
        cosign.write_text('#!/bin/sh\nwhile [ "$#" -gt 0 ]; do if [ "$1" = "--bundle" ]; then shift; echo "{}" > "$1"; fi; shift; done\nexit 0\n', encoding="utf-8")
        cosign.chmod(0o755)
        target, violations = create_release_evidence(root, actions_run_env_fixture(UNDERSTORY_RELEASE_SIGN="1", PATH=str(bin_dir)))
        if not any("reproducible build reportがありません" in violation for violation in violations):
            failures.append(f"reproducible report不在fixtureがfailしませんでした: {violations}")
        if target is not None:
            if (target / "understory-1.21.1-0.2.0.jar.sigstore.json").exists():
                failures.append("reproducible report不在なのにsigstore bundleを生成しています")
            if "status=unsigned" not in (target / "SIGNATURE_STATUS.txt").read_text(encoding="utf-8"):
                failures.append("reproducible report不在時にunsigned statusが残っていません")
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        create_fixture_root(root)
        report = root / "mod/build/reproducible-build.txt"
        report.write_text(read_text(report) + "# generated by verify\n", encoding="utf-8")
        malformed_target, violations = create_release_evidence(root, {})
        if not any("正規のkey=value形式" in violation for violation in violations):
            failures.append(f"reproducible report非正規形式fixtureがfailしませんでした: {violations}")
        if malformed_target is not None and "result=invalid" not in (malformed_target / "REPRODUCIBLE_BUILD.txt").read_text(encoding="utf-8"):
            failures.append("非正規reportのevidenceがinvalidになりません")
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        create_fixture_root(root)
        report = root / "mod/build/reproducible-build.txt"
        report.write_text(read_text(report).replace("first_sha256=", "first_sha256=0", 1), encoding="utf-8")
        _target, violations = create_release_evidence(root, {})
        if not any("release evidence対象jarと一致しません" in violation for violation in violations):
            failures.append(f"reproducible report jar矛盾fixtureがfailしませんでした: {violations}")
    if failures:
        for failure in failures:
            print(f"release evidence create selftest FAIL: {failure}", file=sys.stderr)
        return 1
    print("release evidence create selftest PASS: unsigned generation, regeneration cleanup, missing-cosign fallback, required-signing failure, failing-cosign error, multi-jar failure, workflow-run metadata, incomplete-run metadata, unsigned run-signing prevention, reproducible-build report recording, missing-report unsigned-signing prevention, malformed/mismatched-report rejection are verified")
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
