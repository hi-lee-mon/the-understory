#!/usr/bin/env python3
"""公開手順dry-run票生成の静的運用を検査する。"""

from __future__ import annotations

import shutil
import sys
import tempfile
from pathlib import Path

import create_publication_dry_run
import create_release_evidence
from release_evidence_common import read_text

ROOT = Path(__file__).resolve().parent.parent

REQUIRED_SCRIPT_SNIPPETS = (
    "公開操作・tag push・外部投稿は一切行わない",
    "GitHub Releases",
    "Modrinth",
    "CurseForge",
    "3系統同一バイナリ照合",
    "cosign verify-blob",
    "workflow_dispatch",
    "JEIは `required`、Patchouliは `optional`",
    "tag CIの署名済みartifact",
    "client_and_server",
    "SPDX `MIT`",
    "release-evidence.md",
    "WORKFLOW_RUN.txt",
    "REPRODUCIBLE_BUILD.txt",
    "icon 256KB以下",
    "CurseForge `Alpha` / `Beta` / `Release`",
)

REQUIRED_DOC43_SNIPPETS = (
    "scripts/create_publication_dry_run.py",
    "mod/build/publication-dry-run/RP-DRAFT.md",
)

REQUIRED_DOC76_SNIPPETS = (
    "scripts/create_publication_dry_run.py",
    "公開手順dry-run",
)


def write_static_fixture(root: Path) -> None:
    scripts = root / "scripts"
    docs = root / "docs"
    mod = root / "mod"
    scripts.mkdir(parents=True, exist_ok=True)
    docs.mkdir(parents=True, exist_ok=True)
    mod.mkdir(parents=True, exist_ok=True)
    source_dir = Path(__file__).resolve().parent
    shutil.copy2(source_dir / "create_publication_dry_run.py", scripts / "create_publication_dry_run.py")
    shutil.copy2(source_dir / "check_publication_dry_run.py", scripts / "check_publication_dry_run.py")
    (scripts / "run-verification-gate.sh").write_text(
        "\n".join(
            [
                "python3 scripts/create_publication_dry_run.py selftest",
                "python3 scripts/check_publication_dry_run.py check",
                "python3 scripts/check_publication_dry_run.py selftest",
                "",
            ]
        ),
        encoding="utf-8",
    )
    (docs / "43_release_plan.md").write_text(
        "scripts/create_publication_dry_run.py\nmod/build/publication-dry-run/RP-DRAFT.md\n",
        encoding="utf-8",
    )
    (docs / "76_security_supply_chain.md").write_text(
        "scripts/create_publication_dry_run.py\n公開手順dry-run\n",
        encoding="utf-8",
    )
    (mod / ".gitignore").write_text("build/\n", encoding="utf-8")


def validate(root: Path) -> list[str]:
    errors: list[str] = []
    create_script = root / "scripts/create_publication_dry_run.py"
    check_script = root / "scripts/check_publication_dry_run.py"
    for path in (create_script, check_script):
        if not path.is_file():
            errors.append(f"publication dry-run scriptがありません: {path.relative_to(root)}")
    if create_script.is_file():
        text = read_text(create_script)
        for needle in REQUIRED_SCRIPT_SNIPPETS:
            if needle not in text:
                errors.append(f"create_publication_dry_run.pyに必須記述がありません: {needle}")
    gate = root / "scripts/run-verification-gate.sh"
    if not gate.is_file():
        errors.append("run-verification-gate.shがありません")
    else:
        text = read_text(gate)
        for needle in (
            "python3 scripts/create_publication_dry_run.py selftest",
            "python3 scripts/check_publication_dry_run.py check",
            "python3 scripts/check_publication_dry_run.py selftest",
        ):
            if needle not in text:
                errors.append(f"verification gateへpublication dry-run工程がありません: {needle}")
    docs43 = root / "docs/43_release_plan.md"
    if not docs43.is_file():
        errors.append("docs/43_release_plan.mdがありません")
    else:
        text = read_text(docs43)
        for needle in REQUIRED_DOC43_SNIPPETS:
            if needle not in text:
                errors.append(f"docs/43へdry-run公開実施票の参照がありません: {needle}")
    docs76 = root / "docs/76_security_supply_chain.md"
    if not docs76.is_file():
        errors.append("docs/76_security_supply_chain.mdがありません")
    else:
        text = read_text(docs76)
        for needle in REQUIRED_DOC76_SNIPPETS:
            if needle not in text:
                errors.append(f"docs/76へ公開手順dry-runの参照がありません: {needle}")
    gitignore = root / "mod/.gitignore"
    if not gitignore.is_file():
        errors.append("mod/.gitignoreがありません")
    elif not any(line.strip() == "build/" for line in read_text(gitignore).splitlines()):
        errors.append("mod/.gitignoreがbuild/を除外していません")
    return errors


def selftest() -> int:
    failures: list[str] = []
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        create_release_evidence.create_fixture_root(root)
        target, create_violations = create_release_evidence.create_release_evidence(root, {})
        if create_violations or target is None:
            failures.append(f"release evidence fixtureが生成できません: {create_violations}")
        draft_dir, violations = create_publication_dry_run.create_publication_dry_run(root)
        if violations or draft_dir is None:
            failures.append(f"dry-run fixtureが生成できません: {violations}")
        else:
            text = (draft_dir / "RP-DRAFT.md").read_text(encoding="utf-8")
            for needle in REQUIRED_SCRIPT_SNIPPETS[1:]:
                if needle not in text:
                    failures.append(f"生成票に必須記述がありません: {needle}")
            if "dry_run: true" not in text:
                failures.append("生成票がdry-runであることを示していません")
            if "RP-YYYY-MM-DD-NN" not in text:
                failures.append("生成票に実施票採番欄がありません")
            if "release_ref: `v0.2.0-mc1.21.1`" not in text:
                failures.append("生成票のtag自動導出が雛形化しています")
            if "--release-ref v{mod_version}-mc{mc_version}" not in text:
                failures.append("生成票の操作例placeholderが実変数へ評価されています")
        _target, bad_channel = create_publication_dry_run.create_publication_dry_run(root, channel="stable")
        if not any("channelが不正です" in violation for violation in bad_channel):
            failures.append(f"不正channel fixtureがfailしませんでした: {bad_channel}")
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        write_static_fixture(root)
        errors = validate(root)
        if errors:
            failures.append(f"valid static fixtureがfailしました: {errors}")
        docs43 = root / "docs/43_release_plan.md"
        original = docs43.read_text(encoding="utf-8")
        docs43.write_text("mod/build/publication-dry-run/RP-DRAFT.md\n", encoding="utf-8")
        errors = validate(root)
        if not any("docs/43へdry-run公開実施票の参照がありません" in error for error in errors):
            failures.append(f"docs43欠落fixtureがfailしませんでした: {errors}")
        docs43.write_text(original, encoding="utf-8")
        gate = root / "scripts/run-verification-gate.sh"
        original = gate.read_text(encoding="utf-8")
        gate.write_text("", encoding="utf-8")
        errors = validate(root)
        if not any("verification gateへpublication dry-run工程がありません" in error for error in errors):
            failures.append(f"gate欠落fixtureがfailしませんでした: {errors}")
        gate.write_text(original, encoding="utf-8")
        gitignore = root / "mod/.gitignore"
        original = gitignore.read_text(encoding="utf-8")
        gitignore.write_text("", encoding="utf-8")
        errors = validate(root)
        if not any("build/を除外していません" in error for error in errors):
            failures.append(f"gitignore欠落fixtureがfailしませんでした: {errors}")
        gitignore.write_text(original, encoding="utf-8")
    if failures:
        for failure in failures:
            print(f"NG: {failure}", file=sys.stderr)
        return 1
    print("publication dry-run selftest passed")
    return 0


def main() -> int:
    if len(sys.argv) != 2 or sys.argv[1] not in {"check", "selftest"}:
        print("usage: check_publication_dry_run.py check|selftest", file=sys.stderr)
        return 2
    if sys.argv[1] == "selftest":
        return selftest()
    errors = validate(ROOT)
    if errors:
        for error in errors:
            print(f"NG: {error}", file=sys.stderr)
        return 1
    print("publication dry-run check passed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
