#!/usr/bin/env python3
"""公開実施票のdry-run draftを生成する。

公開操作・tag push・外部投稿は一切行わない。release evidenceの値を読み、
操作者がGitHub Releases / Modrinth / CurseForgeで確認するための票だけを作る。
"""

from __future__ import annotations

import argparse
import hashlib
import re
import shutil
import sys
from datetime import datetime, timezone
from pathlib import Path

from release_evidence_common import evidence_dir_for, find_built_jar, read_text

ROOT = Path(__file__).resolve().parent.parent
DRY_RUN_ROOT = Path("mod/build/publication-dry-run")
CHANNELS = {"alpha", "beta", "release"}
RELEASE_REF_RE = re.compile(r"^v\d+\.\d+\.\d+-mc\d+\.\d+\.\d+$")


def gradle_property(root: Path, name: str) -> str:
    properties = root / "mod/gradle.properties"
    if not properties.is_file():
        return ""
    for line in read_text(properties).splitlines():
        if line.startswith(name + "="):
            return line.split("=", 1)[1].strip()
    return ""


def parse_signature_status(text: str) -> dict[str, str]:
    result: dict[str, str] = {}
    for line in text.splitlines():
        if "=" in line:
            key, value = line.split("=", 1)
            result[key] = value
    return result


def read_evidence(root: Path, explicit_evidence_dir: str = "") -> tuple[dict[str, str], list[str]]:
    if explicit_evidence_dir:
        candidate = Path(explicit_evidence_dir)
        evidence_dir = candidate if candidate.is_absolute() else root / candidate
    else:
        jar, violations = find_built_jar(root)
        if jar is None:
            return {}, violations
        evidence_dir = evidence_dir_for(root, jar.name)
    if not evidence_dir.is_dir():
        return {}, [f"release evidence directoryがありません: {evidence_dir}"]
    sums = evidence_dir / "SHA256SUMS.txt"
    status_path = evidence_dir / "SIGNATURE_STATUS.txt"
    run_path = evidence_dir / "WORKFLOW_RUN.txt"
    repro_path = evidence_dir / "REPRODUCIBLE_BUILD.txt"
    if not sums.is_file() or not status_path.is_file() or not run_path.is_file() or not repro_path.is_file():
        return {}, ["release evidenceにSHA256SUMS.txt・SIGNATURE_STATUS.txt・WORKFLOW_RUN.txt・REPRODUCIBLE_BUILD.txtがありません"]
    lines = [line for line in read_text(sums).splitlines() if line.strip()]
    if len(lines) != 1 or "  " not in lines[0]:
        return {}, ["SHA256SUMS.txtが1行形式ではありません"]
    digest, name = lines[0].split("  ", 1)
    jar_name = name.strip()
    jar_path = evidence_dir / jar_name
    if not jar_path.is_file():
        return {}, [f"release evidenceにjarがありません: {jar_path}"]
    actual_digest = hashlib.sha256(jar_path.read_bytes()).hexdigest()
    if actual_digest != digest.strip():
        return {}, ["SHA256SUMS.txtとevidence内jarのsha256が一致しません"]
    status = parse_signature_status(read_text(status_path))
    workflow_run = parse_signature_status(read_text(run_path))
    reproducible_build = parse_signature_status(read_text(repro_path))
    reproducible_violations: list[str] = []
    if reproducible_build.get("jar_name") != jar_name:
        reproducible_violations.append("REPRODUCIBLE_BUILD.txtのjar名が一致しません")
    if reproducible_build.get("result") != "match":
        reproducible_violations.append("REPRODUCIBLE_BUILD.txtのresultがmatchではありません")
    if reproducible_build.get("first_sha256") != digest.strip() or reproducible_build.get("rebuilt_sha256") != digest.strip():
        reproducible_violations.append("REPRODUCIBLE_BUILD.txtのfirst/rebuilt SHAがjar SHAと一致しません")
    if reproducible_violations:
        return {}, reproducible_violations
    return {
        "jar_name": jar_name,
        "digest": digest.strip(),
        "evidence_dir": evidence_dir.relative_to(root).as_posix() if evidence_dir.is_relative_to(root) else evidence_dir.as_posix(),
        "signature_status": status.get("status", ""),
        "signature_method": status.get("method", ""),
        "workflow_run_status": workflow_run.get("status", ""),
        "workflow_run_url": workflow_run.get("run_url", ""),
        "reproducible_build_result": reproducible_build.get("result", ""),
        "reproducible_build_first_sha256": reproducible_build.get("first_sha256", ""),
    }, []


def render_draft(root: Path, evidence: dict[str, str], channel: str, release_ref: str) -> str:
    generated_at = datetime.now(timezone.utc).isoformat(timespec="seconds").replace("+00:00", "Z")
    jar_name = evidence["jar_name"]
    digest = evidence["digest"]
    evidence_dir = evidence["evidence_dir"]
    signature_status = evidence["signature_status"]
    signature_method = evidence["signature_method"]
    workflow_run_status = evidence.get("workflow_run_status", "")
    workflow_run_url = evidence.get("workflow_run_url", "")
    workflow_run_display = workflow_run_url or workflow_run_status or "unknown"
    reproducible_display = evidence.get("reproducible_build_result", "") or "unknown"
    workflow_run_check = (
        f"- [ ] `WORKFLOW_RUN.txt` のrun URL `{workflow_run_url}` がtag `v*` push runであることを確認した"
        if workflow_run_url
        else "- [ ] tag CI artifactへ差し替えたら `WORKFLOW_RUN.txt` のrun URLがtag `v*` push runであることを確認した"
    )
    unsigned_note = (
        "**警告**: このevidenceはunsignedです。公開操作では使わず、tag CIの署名済みartifactへ差し替えてください。"
        if signature_status != "signed"
        else "署名済みevidenceです。ただし公開前にtag CI artifact由来であることを確認してください。"
    )
    return f"""# RP-DRAFT 公開実施票 dry-run

- generated_at: {generated_at}
- dry_run: true — この票は予行演習用です。scriptは公開操作・tag push・外部投稿を実行していません
- channel: `{channel}`
- release_ref: `{release_ref}`
- jar: `{jar_name}`
- sha256: `{digest}`
- release evidence: `{evidence_dir}`
- signature status: `{signature_status}` ({signature_method})
- workflow run: `{workflow_run_display}`
- reproducible build: `{reproducible_display}`

{unsigned_note}

## 0. 公開前ゲート

生成のしかた：

```bash
# local evidenceで形だけ確認する場合
python3 scripts/create_publication_dry_run.py --channel alpha

# tag CI artifactを展開したevidenceで実公開用の値を引き写す場合
python3 scripts/create_publication_dry_run.py --channel alpha \\
  --release-ref v{{mod_version}}-mc{{mc_version}} \\
  --evidence-dir path/to/release-evidence
```


- [ ] docs/43 §4.5の収録条件と §4.3のEULA適合を確認した
- [ ] G-3または対象段の判定票が発行済みである
- [ ] GitHub Releases / Modrinth / CurseForgeの公開対象versionとchannelが `{release_ref}` / `{channel}` で一致している
- [ ] 公開操作に使うartifactがtag `v*` pushで動いた `release-evidence.yml` のものである
{workflow_run_check}
- [ ] `workflow_dispatch` artifactやlocal unsigned evidenceを公開正本にしていない

## 1. 正本artifact

- [ ] jar名が `{jar_name}` である
- [ ] SHA-256が `{digest}` である
- [ ] `SHA256SUMS.txt` が1行だけである
- [ ] 署名がある場合、`.sigstore.json` も同じartifact setへ含まれている
- [ ] `WORKFLOW_RUN.txt` のrun URL・run id・attempt・commit SHA・refを確認した
- [ ] `REPRODUCIBLE_BUILD.txt` のresultがmatchで、first/rebuilt SHAがjar SHAと一致することを確認した

## 2. GitHub Releases

- [ ] tag `{release_ref}` のReleaseを作成または確認した
- [ ] 添付物に `{jar_name}`、`SHA256SUMS.txt`、`release-evidence.md` を含めた
- [ ] 署名済みartifactでは `{jar_name}.sigstore.json` も添付した
- [ ] changelogは `追加 / 修正 / 変更 / 既知の問題` の4分類で、3系統同一原文の正本として保存した
- [ ] 公開アルファ期のchangelogは日本語で、核心ネタバレを書いていない

## 3. Modrinth

チャネル表記は Modrinth `alpha` / `beta` / `release`、CurseForge `Alpha` / `Beta` / `Release` である。

- [ ] version番号とchannelが `{channel}` である
- [ ] loadersは `neoforge`、Minecraftは `1.21.1` である
- [ ] environmentは `client_and_server` である
- [ ] licenseはSPDX `MIT` である
- [ ] 初回project作成ではicon 256KB以下、description、categories/tagsが設定済みである
- [ ] JEIは `required`、Patchouliは `optional` である
- [ ] jarとして `{jar_name}` を添付した
- [ ] changelog原文はGitHub Releasesと同一である

## 4. CurseForge

- [ ] version番号とchannelがAlpha/Beta/Releaseの対応で `{channel}` と一致している
- [ ] loaderはNeoForge、Minecraftは1.21.1である
- [ ] 初回project作成ではsummary/description、categories、license表示が設定済みである
- [ ] environmentはclient and server相当である
- [ ] JEIはrequired dependency、Patchouliはoptional dependencyである
- [ ] jarとして `{jar_name}` を添付した
- [ ] changelog原文はGitHub Releasesと同一である
- [ ] モデレーション結果または差戻し理由を記録した

## 5. 掲載後の3系統同一バイナリ照合

掲載後に各系統からdownloadしたjarのSHA-256を記録する。全て `{digest}` と一致するまで公開完了にしない。

| 系統 | download URL | 実測SHA-256 | 一致 |
|---|---|---|---|
| GitHub Releases |  |  | [ ] |
| Modrinth |  |  | [ ] |
| CurseForge |  |  | [ ] |

## 6. 署名検証

署名済みartifactでは次を実行し、issuerとworkflow identityを確認する。

```bash
cosign verify-blob --bundle {jar_name}.sigstore.json \\
  --certificate-oidc-issuer https://token.actions.githubusercontent.com \\
  --certificate-identity-regexp '^https://github\\.com/hi-lee-mon/the-understory/\\.github/workflows/release-evidence\\.yml@' \\
  {jar_name}
```

- [ ] cosign verify-blobが成功した
- [ ] 検証したbundleが透明ログを含む `.sigstore.json` 形式である
- [ ] 検証結果を本票へ記録した

## 7. 記録

- [ ] 実施日時と実施者を記録した
- [ ] 実際の票ID `RP-YYYY-MM-DD-NN` を採番した
- [ ] 本票をIssue #8へコメントした
- [ ] 掲載URL、掲載日、申請〜掲載の実日数を記録した
- [ ] docs/43 §8.3の実績欄へ必要事項を記録した
- [ ] STATE.mdの直近の変更へ摘要を記録した

## dry-runで確認しないもの

- 実際の掲載可否、モデレーション結果、外部ページ表示
- 公開ページ本文、アイコン、トレーラー素材の品質
- 公式軽量パック。初回掲載は本体正式リリース時である
"""


def create_publication_dry_run(root: Path, channel: str = "alpha", release_ref: str = "", evidence_dir: str = "") -> tuple[Path | None, list[str]]:
    violations: list[str] = []
    if channel not in CHANNELS:
        violations.append(f"channelが不正です: {channel}")
    evidence, evidence_violations = read_evidence(root, evidence_dir)
    violations.extend(evidence_violations)
    if violations:
        return None, violations
    if not release_ref:
        mod_version = gradle_property(root, "mod_version")
        mc_version = gradle_property(root, "minecraft_version")
        if not mod_version or not mc_version:
            return None, ["mod_versionまたはminecraft_versionをgradle.propertiesから読めません"]
        release_ref = f"v{mod_version}-mc{mc_version}"
    if not RELEASE_REF_RE.fullmatch(release_ref):
        return None, [f"release_refが v{{mod_version}}-mc{{mc_version}} 形式ではありません: {release_ref}"]
    target = root / DRY_RUN_ROOT
    if target.exists():
        shutil.rmtree(target)
    target.mkdir(parents=True, exist_ok=True)
    (target / "RP-DRAFT.md").write_text(render_draft(root, evidence, channel, release_ref), encoding="utf-8")
    return target, []


def selftest() -> int:
    import tempfile

    import create_release_evidence

    failures: list[str] = []
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        create_release_evidence.create_fixture_root(root)
        evidence_target, evidence_violations = create_release_evidence.create_release_evidence(root, {})
        if evidence_violations or evidence_target is None:
            failures.append(f"release evidence fixtureが生成できません: {evidence_violations}")
        target, violations = create_publication_dry_run(root)
        if violations or target is None:
            failures.append(f"valid fixtureが生成できません: {violations}")
        else:
            text = (target / "RP-DRAFT.md").read_text(encoding="utf-8")
            for needle in (
                "dry_run: true",
                "GitHub Releases",
                "Modrinth",
                "CurseForge",
                "3系統同一バイナリ照合",
                "cosign verify-blob",
                "workflow_dispatch",
                "JEIは `required`、Patchouliは `optional`",
                "tag CIの署名済みartifact",
                "release-evidence.md",
                "WORKFLOW_RUN.txt",
                "REPRODUCIBLE_BUILD.txt",
                "workflow run: `local-no-actions-run`",
                "reproducible build: `match`",
                "icon 256KB以下",
                "CurseForge `Alpha` / `Beta` / `Release`",
                "release_ref: `v0.2.0-mc1.21.1`",
                "--release-ref v{mod_version}-mc{mc_version}",
            ):
                if needle not in text:
                    failures.append(f"draftに必須記述がありません: {needle}")
        if evidence_target is not None:
            run_backup = (evidence_target / "WORKFLOW_RUN.txt").read_text(encoding="utf-8")
            (evidence_target / "WORKFLOW_RUN.txt").unlink()
            _target, missing_run = create_publication_dry_run(root)
            if not any("WORKFLOW_RUN.txt" in violation for violation in missing_run):
                failures.append(f"WORKFLOW_RUN欠落fixtureがfailしませんでした: {missing_run}")
            (evidence_target / "WORKFLOW_RUN.txt").write_text(run_backup, encoding="utf-8")
            repro_backup = (evidence_target / "REPRODUCIBLE_BUILD.txt").read_text(encoding="utf-8")
            (evidence_target / "REPRODUCIBLE_BUILD.txt").unlink()
            _target, missing_repro = create_publication_dry_run(root)
            if not any("REPRODUCIBLE_BUILD.txt" in violation for violation in missing_repro):
                failures.append(f"REPRODUCIBLE_BUILD欠落fixtureがfailしませんでした: {missing_repro}")
            (evidence_target / "REPRODUCIBLE_BUILD.txt").write_text(repro_backup, encoding="utf-8")
            (evidence_target / "REPRODUCIBLE_BUILD.txt").write_text(repro_backup.replace("result=match", "result=mismatch"), encoding="utf-8")
            _target, mismatch_repro = create_publication_dry_run(root)
            if not any("resultがmatchではありません" in violation for violation in mismatch_repro):
                failures.append(f"REPRODUCIBLE_BUILD mismatch fixtureがfailしませんでした: {mismatch_repro}")
            (evidence_target / "REPRODUCIBLE_BUILD.txt").write_text(repro_backup, encoding="utf-8")
            actions_env = {
                "UNDERSTORY_RELEASE_SERVER_URL": "https://github.com",
                "UNDERSTORY_RELEASE_REPOSITORY": "hi-lee-mon/the-understory",
                "UNDERSTORY_RELEASE_RUN_ID": "12345",
                "UNDERSTORY_RELEASE_RUN_ATTEMPT": "2",
                "UNDERSTORY_RELEASE_RUN_SHA": "a" * 40,
                "UNDERSTORY_RELEASE_RUN_REF": "refs/tags/v0.2.0-mc1.21.1",
            }
            create_release_evidence.create_release_evidence(root, actions_env)
            actions_target, actions_violations = create_publication_dry_run(root)
            if actions_violations or actions_target is None:
                failures.append(f"GitHub Actions run draft fixtureが生成できません: {actions_violations}")
            else:
                actions_text = (actions_target / "RP-DRAFT.md").read_text(encoding="utf-8")
                if "https://github.com/hi-lee-mon/the-understory/actions/runs/12345/attempts/2" not in actions_text:
                    failures.append("GitHub Actions run URLがdraftへ出ていません")
        target, violations = create_publication_dry_run(root, channel="stable")
        if not any("channelが不正です" in violation for violation in violations):
            failures.append(f"不正channel fixtureがfailしませんでした: {violations}")
        _target, bad_ref = create_publication_dry_run(root, release_ref="release-0.2.0")
        if not any("release_refが" in violation for violation in bad_ref):
            failures.append(f"不正release_ref fixtureがfailしませんでした: {bad_ref}")
        if evidence_target is not None:
            jar_copy = evidence_target / "understory-1.21.1-0.2.0.jar"
            jar_copy.write_bytes(jar_copy.read_bytes() + b"corrupt")
            _target, mismatch = create_publication_dry_run(root)
            if not any("sha256が一致しません" in violation for violation in mismatch):
                failures.append(f"hash不一致fixtureがfailしませんでした: {mismatch}")
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        _target, violations = create_publication_dry_run(root)
        if not violations:
            failures.append("release evidence欠落fixtureがfailしませんでした")
    if failures:
        for failure in failures:
            print(f"NG: {failure}", file=sys.stderr)
        return 1
    print("publication dry-run create selftest passed")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", nargs="?", choices=["create", "selftest"], default="create")
    parser.add_argument("--channel", default="alpha", choices=sorted(CHANNELS))
    parser.add_argument("--release-ref", default="")
    parser.add_argument("--evidence-dir", default="", help="tag CI artifactを展開したrelease evidence directory。省略時はlocal build evidence")
    args = parser.parse_args()
    if args.mode == "selftest":
        return selftest()
    target, violations = create_publication_dry_run(ROOT, channel=args.channel, release_ref=args.release_ref, evidence_dir=args.evidence_dir)
    if violations or target is None:
        for violation in violations:
            print(f"NG: {violation}", file=sys.stderr)
        return 1
    print(f"publication dry-run draft created: {target.relative_to(ROOT).as_posix()}/RP-DRAFT.md")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
