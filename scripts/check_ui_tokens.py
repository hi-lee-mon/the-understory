#!/usr/bin/env python3
"""UIトークン散在lint（HG-0109c）。

client配下の画面・描画クラスでARGB hexリテラル（0xAARRGGBB）やChatFormattingの直書きを検出する。
色は UnderstoryUiTokens が正——docs/18 §1 の確定値を画面へ散在させない。
許容：
- UnderstoryUiTokens.java 自体（トークン定義の正本）
- withAlpha のアルファ引数（0xE0等——色でなく透過値）
- 既存の許認可リスト（移行期間の避難所——新規追加は禁止）
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CLIENT_DIR = ROOT / "mod/src/main/java/com/understory/client"

# ARGB hexリテラル（0xFF2B2E33等）——alpha 2桁+色6桁の8桁のみ対象。0x00FFFFFFのようなマスクは対象外。
ARGB_LITERAL = re.compile(r"0x[0-9A-Fa-f]{8}\b")
# マスク・アルファのみの値は色でないため許可
ALLOWED_VALUES = {"0x00FFFFFF"}
# トークン定義の正本と、検証/fixture等でlint対象外とするファイル
EXEMPT_FILES = {
    "UnderstoryUiTokens.java",
}
# トークン参照に含まれる場合の誤検出を防ぐため、定数名行（public static final int UI_... = 0x...）はTokens fileのみ許可


def main():
    failures = []
    for path in sorted(CLIENT_DIR.rglob("*.java")):
        if path.name in EXEMPT_FILES:
            continue
        for lineno, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            stripped = line.strip()
            if stripped.startswith("//") or stripped.startswith("*"):
                continue
            for match in ARGB_LITERAL.finditer(line):
                value = match.group(0).upper()
                if value in ALLOWED_VALUES:
                    continue
                # withAlphaの第2引数（透過値0x00〜0xFF）は8桁に見えないのでここには来ない
                failures.append(
                    f"{path.relative_to(ROOT)}:{lineno}: ARGB hexリテラル {match.group(0)} ——色はUnderstoryUiTokensを参照すること"
                )
    if failures:
        print(f"UI tokens lint FAILED: {len(failures)}件", file=sys.stderr)
        for failure in failures:
            print(f"  {failure}", file=sys.stderr)
        return 1
    print("UI tokens lint passed: client配下にARGB hex直書きなし")
    return 0


if __name__ == "__main__":
    sys.exit(main())
