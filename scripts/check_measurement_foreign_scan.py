#!/usr/bin/env python3
"""measurement foreign discoveryが全件scanへ戻らないことを検査する。"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "mod/src/main/java/com/understory/measurement/MeasurementGameplayService.java"


def method_body(text: str, signature: str) -> str:
    start = text.find(signature)
    if start < 0:
        return ""
    brace = text.find("{", start)
    if brace < 0:
        return ""
    depth = 0
    for index in range(brace, len(text)):
        char = text[index]
        if char == "{":
            depth += 1
        elif char == "}":
            depth -= 1
            if depth == 0:
                return text[brace:index + 1]
    return ""


def violations_in_text(text: str) -> list[str]:
    body = method_body(text, "public static void evaluateForeignDiscovery(ServerPlayer player)")
    violations: list[str] = []
    if not body:
        return ["evaluateForeignDiscoveryを抽出できません"]
    if ".sites().values()" in body:
        violations.append("evaluateForeignDiscoveryがforeign site全件scanへ戻っています")
    compact = re.sub(r"\s+", "", body)
    if "foreignSitesNear(player.blockPosition(),ForeignChunkService.SHARED_DISCOVERY_RADIUS)" not in compact:
        violations.append("evaluateForeignDiscoveryが共有発見半径の近傍indexを使っていません")
    return violations


def run_check() -> int:
    violations = violations_in_text(SOURCE.read_text(encoding="utf-8"))
    if violations:
        print("measurement foreign scan check FAILED:", file=sys.stderr)
        for violation in violations:
            print(f"- {violation}", file=sys.stderr)
        return 1
    print("measurement foreign scan check passed")
    return 0


VALID = """
class X {
    public static void evaluateForeignDiscovery(ServerPlayer player) {
        for (var site : worldData.foreignSitesNear(player.blockPosition(), ForeignChunkService.SHARED_DISCOVERY_RADIUS)) {
        }
    }
}
"""


def expect(name: str, text: str, expected: str | None) -> list[str]:
    violations = violations_in_text(text)
    if expected is None and violations:
        return [f"{name}: PASS予定なのに失敗: {violations[0]}"]
    if expected is not None and not any(expected in violation for violation in violations):
        return [f"{name}: {expected}を検出できません: {violations}"]
    return []


def run_selftest() -> int:
    failures: list[str] = []
    failures.extend(expect("valid fixture", VALID, None))
    failures.extend(expect("full scan fixture", VALID.replace("worldData.foreignSitesNear(player.blockPosition(), ForeignChunkService.SHARED_DISCOVERY_RADIUS)", "worldData.sites().values()"), "全件scan"))
    failures.extend(expect("missing index fixture", VALID.replace("worldData.foreignSitesNear(player.blockPosition(), ForeignChunkService.SHARED_DISCOVERY_RADIUS)", "java.util.List.of()"), "共有発見半径の近傍index"))
    failures.extend(expect("missing method", "class X {}", "抽出できません"))
    if failures:
        print("measurement foreign scan selftest FAILED:", file=sys.stderr)
        for failure in failures:
            print(f"- {failure}", file=sys.stderr)
        return 1
    print("measurement foreign scan selftest passed")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=("check", "selftest"))
    args = parser.parse_args()
    return run_check() if args.command == "check" else run_selftest()


if __name__ == "__main__":
    raise SystemExit(main())
