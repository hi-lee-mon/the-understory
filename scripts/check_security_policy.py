#!/usr/bin/env python3
"""SECURITY.mdとdocs/76の接続を検査する。"""

from __future__ import annotations

import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

REQUIRED_SECURITY_SNIPPETS = (
    "# セキュリティ報告",
    "公開Issue・PR・コメントへ詳細を書かずに報告してください",
    "Private Vulnerability Reporting",
    "[security-contact]",
    "再現手順、悪用コード、影響範囲、save、ログはそのIssueへ書かないでください",
    "## 対象範囲",
    "measurement/telemetryの無同意収集",
    "配布jar・release evidence・署名・依存解決の改ざん",
    "## 対象外",
    "NeoForge/Minecraft上流依存",
    "## 最初の報告に含めてほしいもの",
    "## 共有前に除いてほしいもの",
    "アクセストークン、session情報、署名鍵、認証cookie",
    "固定の返信・修正SLAは約束しません",
    "修正版または回避策が出るまで",
)

REQUIRED_DOC76_SNIPPETS = (
    "SECURITY.md",
    "脆弱性報告窓口",
)


def validate(root: Path) -> list[str]:
    errors: list[str] = []
    security = root / "SECURITY.md"
    docs76 = root / "docs/76_security_supply_chain.md"
    if not security.exists():
        errors.append("SECURITY.mdがありません")
    else:
        text = security.read_text(encoding="utf-8")
        for needle in REQUIRED_SECURITY_SNIPPETS:
            if needle not in text:
                errors.append(f"SECURITY.mdに必須記述がありません: {needle}")
    if not docs76.exists():
        errors.append("docs/76_security_supply_chain.mdがありません")
    else:
        text = docs76.read_text(encoding="utf-8")
        for needle in REQUIRED_DOC76_SNIPPETS:
            if needle not in text:
                errors.append(f"docs/76にSECURITY.md接続記述がありません: {needle}")
    return errors


def write_fixture(root: Path, security_text: str | None, docs76_text: str) -> None:
    (root / "docs").mkdir(parents=True, exist_ok=True)
    if security_text is not None:
        (root / "SECURITY.md").write_text(security_text, encoding="utf-8")
    (root / "docs/76_security_supply_chain.md").write_text(docs76_text, encoding="utf-8")


def selftest() -> int:
    real_security = (ROOT / "SECURITY.md").read_text(encoding="utf-8")
    real_docs76 = (ROOT / "docs/76_security_supply_chain.md").read_text(encoding="utf-8")
    cases: list[tuple[str, str | None, str]] = [
        ("missing-security", None, real_docs76),
        ("missing-private-reporting", real_security.replace("Private Vulnerability Reporting", "private reporting"), real_docs76),
        ("missing-no-public-detail", real_security.replace("公開Issue・PR・コメントへ詳細を書かずに報告してください", "報告してください"), real_docs76),
        ("missing-doc-link", real_security, real_docs76.replace("SECURITY.md", "SECURITY_POLICY.md")),
    ]
    failures: list[str] = []
    with tempfile.TemporaryDirectory(prefix="understory-security-policy-selftest-") as temp:
        temp_root = Path(temp)
        for name, security_text, docs76_text in cases:
            case_root = temp_root / name
            write_fixture(case_root, security_text, docs76_text)
            if not validate(case_root):
                failures.append(f"{name}がfailになりません")
    if failures:
        for failure in failures:
            print(f"NG: {failure}", file=sys.stderr)
        return 1
    print("security policy selftest passed")
    return 0


def main() -> int:
    if len(sys.argv) != 2 or sys.argv[1] not in {"check", "selftest"}:
        print("usage: check_security_policy.py check|selftest", file=sys.stderr)
        return 2
    if sys.argv[1] == "selftest":
        return selftest()
    errors = validate(ROOT)
    if errors:
        for error in errors:
            print(f"NG: {error}", file=sys.stderr)
        return 1
    print("security policy check passed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
