#!/usr/bin/env python3
"""mod/src/test がserver起動なしの純粋ロジック層に留まることを静的に確認する。"""

from __future__ import annotations

import re
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TEST_ROOT = ROOT / "mod" / "src" / "test" / "java"

FORBIDDEN_PATTERNS = {
    "net.minecraft.server": "MinecraftServer/ServerLevel/Bootstrapなどserver層への依存",
    "net.minecraft.client": "client bootstrap/renderingへの依存",
    "com.understory.verify": "実機検証ハーネスへの依存",
    "NeoForge.EVENT_BUS": "NeoForge event busへの登録",
    "GameTest": "GameTest/server起動を伴う検証",
    "net.minecraft.gametest": "Minecraft GameTest frameworkへの依存",
    "net.neoforged.neoforge.gametest": "NeoForge GameTest frameworkへの依存",
    "SharedConstants": "Minecraft bootstrap前提の共有定数初期化",
}

IMPORT_RE = re.compile(r"^\s*import\s+(?:static\s+)?([\w.]+)", re.MULTILINE)


def strip_comments(source: str) -> str:
    """commentと文字列内容を除いた構造だけを返す。"""
    result: list[str] = []
    index = 0
    length = len(source)
    while index < length:
        char = source[index]
        following = source[index + 1] if index + 1 < length else ""
        if char == "/" and following == "/":
            index += 2
            while index < length and source[index] not in "\r\n":
                index += 1
            continue
        if char == "/" and following == "*":
            index += 2
            while index + 1 < length and not (source[index] == "*" and source[index + 1] == "/"):
                index += 1
            index = min(index + 2, length)
            continue
        if char in {'"', "'"}:
            quote = char
            result.append(char)
            index += 1
            while index < length:
                current = source[index]
                index += 1
                if current == "\\":
                    index = min(index + 1, length)
                    continue
                if current == quote:
                    result.append(quote)
                    break
            continue
        result.append(char)
        index += 1
    return "".join(result)


def violations_in_source(source: str, path: Path) -> list[str]:
    stripped = strip_comments(source)
    violations: list[str] = []
    for token, reason in FORBIDDEN_PATTERNS.items():
        if token in stripped:
            violations.append(f"{path}: `{token}` は純粋ロジックtest層で禁止（{reason}）")
    for match in IMPORT_RE.finditer(stripped):
        imported = match.group(1)
        if imported.startswith(("net.minecraft.server", "net.minecraft.client", "com.understory.verify")):
            violations.append(f"{path}: import `{imported}` はserver/client/実機検証側へ寄りすぎている")
    return violations


def scan(root: Path) -> list[str]:
    if not root.is_dir():
        return []
    violations: list[str] = []
    for path in sorted(root.rglob("*.java")):
        violations.extend(violations_in_source(path.read_text(encoding="utf-8"), path))
    return violations


def inspect_root(root: Path) -> tuple[list[str], int]:
    count = len(list(root.rglob("*.java"))) if root.is_dir() else 0
    return scan(root), count


def check() -> int:
    violations, count = inspect_root(TEST_ROOT)
    if violations:
        print("pure unit test boundary FAILED", file=sys.stderr)
        for violation in violations:
            print(violation, file=sys.stderr)
        print("server/client/event busが必要な検証は mod/src/test へ置かず、既存のVS検証か別層へ分けてください", file=sys.stderr)
        return 1
    if count == 0:
        print("pure unit test boundary FAILED: mod/src/test にJUnit testがありません", file=sys.stderr)
        return 1
    print(f"pure unit test boundary OK: {count} test files")
    return 0


def selftest() -> int:
    bad_source = "import net.minecraft.server.MinecraftServer;\nclass BadTest { MinecraftServer server; }\n"
    bad_game_test_source = "import net.minecraft.gametest.framework.TestFunction;\nclass BadGameTest { }\n"
    good_source = "import net.minecraft.nbt.CompoundTag;\nclass GoodTest { CompoundTag tag; }\n"
    commented_bad_source = "// import net.minecraft.server.MinecraftServer;\nclass CommentedBadTest { }\n"
    string_bad_source = "class StringBadTest { String value = \"net.minecraft.server\"; }\n"
    with tempfile.TemporaryDirectory() as directory:
        root = Path(directory)
        _, empty_count = inspect_root(root)
        if empty_count != 0:
            print("selftest failed: empty fixture count was not zero", file=sys.stderr)
            return 1
        bad = root / "BadTest.java"
        bad_game_test = root / "BadGameTest.java"
        good = root / "GoodTest.java"
        commented_bad = root / "CommentedBadTest.java"
        string_bad = root / "StringBadTest.java"
        bad.write_text(bad_source, encoding="utf-8")
        bad_game_test.write_text(bad_game_test_source, encoding="utf-8")
        good.write_text(good_source, encoding="utf-8")
        commented_bad.write_text(commented_bad_source, encoding="utf-8")
        string_bad.write_text(string_bad_source, encoding="utf-8")
        violations = scan(root)
        if not any("BadTest.java" in violation for violation in violations):
            print("selftest failed: bad fixture was not rejected", file=sys.stderr)
            return 1
        if not any("BadGameTest.java" in violation for violation in violations):
            print("selftest failed: lowercase gametest fixture was not rejected", file=sys.stderr)
            return 1
        if any("GoodTest.java" in violation for violation in violations):
            print("selftest failed: good fixture was rejected", file=sys.stderr)
            return 1
        if any("CommentedBadTest.java" in violation for violation in violations):
            print("selftest failed: commented-out fixture was rejected", file=sys.stderr)
            return 1
        if any("StringBadTest.java" in violation for violation in violations):
            print("selftest failed: string literal fixture was rejected", file=sys.stderr)
            return 1
    print("pure unit test boundary selftest passed")
    return 0


def main() -> int:
    mode = sys.argv[1] if len(sys.argv) > 1 else "check"
    if mode == "check":
        return check()
    if mode == "selftest":
        return selftest()
    print("usage: check_pure_unit_tests.py [check|selftest]", file=sys.stderr)
    return 2


if __name__ == "__main__":
    raise SystemExit(main())
