#!/usr/bin/env python3
"""foreign gameplay hot pathが全件scanへ戻らないことを検査する。"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
FOREIGN_SOURCE = ROOT / "mod/src/main/java/com/understory/foreign/ForeignChunkService.java"
TRANSFER_SOURCE = ROOT / "mod/src/main/java/com/understory/foreign/ForeignTransferService.java"
PERCEPTION_SOURCE = ROOT / "mod/src/main/java/com/understory/foreign/ForeignPerceptionService.java"
TERRAIN_SOURCE = ROOT / "mod/src/main/java/com/understory/foreign/ForeignSiteTerrainService.java"
ZONE_SOURCE = ROOT / "mod/src/main/java/com/understory/world/ZoneResolver.java"

FOREIGN_HOT_METHODS: tuple[tuple[str, str], ...] = ()
PERCEPTION_HOT_METHODS = (
    ("static void onChunkWatch(ServerPlayer player, ChunkPos chunk)", "foreignSitesNear(chunkCenter,queryRadius)"),
    ("static boolean shouldSuppressInteraction(ServerPlayer player, BlockPos pos)", "foreignSitesNear(pos,queryRadius)"),
    ("static void ensureEdgeCompassOffer(ServerPlayer player)", "sitesNear(player.blockPosition(),12.0D)"),
    ("static Optional<ForeignChunkService.CompassTarget> resolveCompassTarget(ServerPlayer player)", "sitesNear(player.blockPosition(),range)"),
    ("static void discoverSharedForeignNear(ServerPlayer player, double radius)", "foreignSitesNear(player.blockPosition(),radius)"),
    ("static void updateForeignContact(ServerPlayer player)", "foreignSitesNear(player.blockPosition(),2.4D)"),
    ("static void emitForeignCue(ServerPlayer player)", "foreignSitesNear(player.blockPosition(),72.0D)"),
    ("static void resendFakeBlock(ServerPlayer player, BlockPos pos)", "foreignSitesNear(pos,queryRadius)"),
)
TRANSFER_HOT_METHODS = (
    ("static void ensureLeftoverEntities(ServerPlayer player)", "foreignSitesNear(player.blockPosition(),42.0D)"),
)
ZONE_HOT_METHODS = (
    ("private static String resolveReality(MinecraftServer server, BlockPos pos, @Nullable UUID playerId)", "foreignSitesWithinOwnRadius(pos,4)"),
)
ALLOWED_PERCEPTION_FULL_SCAN_METHODS = {
    "synchronizeRealBlocks": "全overlayの実ブロック追従は近傍ではなく全siteが対象",
}
ALLOWED_TERRAIN_FULL_SCAN_METHODS = {
    "occupiedSiteCenters": "新規生成位置の重複回避には全中心が必要",
    "processWorldgenStaging": "全staged siteの生成進行をserver tickで進める",
}
SCAN_RE = re.compile(r"\.sites\(\s*\)\s*\.\s*values\(\s*\)")
# 複数行signatureを許容し、scan位置より前の直近method宣言をownerとみなす。
# Javaではmethodが入れ子にならないため、scanを含むmethodは直前の宣言で一意に決まる。
METHOD_RE = re.compile(r"(?:(?:public|private|protected) )?static (?:<[^>]+>\s+)?[\w<>?, .\[\]]+\s+(\w+)\s*\([^;{}]*\)\s*\{")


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


def compact(text: str) -> str:
    return re.sub(r"\s+", "", text)


def scan_owner(method_starts: list[tuple[int, str]], position: int) -> str | None:
    owner = None
    for start, name in method_starts:
        if start > position:
            break
        owner = name
    return owner


def method_starts(text: str) -> list[tuple[int, str]]:
    return sorted((match.start(), match.group(1)) for match in METHOD_RE.finditer(text))


def hot_method_violations(text: str, methods: tuple[tuple[str, str], ...], label: str) -> list[str]:
    violations: list[str] = []
    for signature, required in methods:
        method_name_match = re.search(r"(\w+)\s*\(", signature)
        method_name = method_name_match.group(1) if method_name_match else signature
        body = method_body(text, signature)
        if not body:
            violations.append(f"{label}:{method_name}を抽出できません")
            continue
        if ".sites().values()" in compact(body):
            violations.append(f"{label}:{method_name}がforeign site全件scanへ戻っています")
        if compact(required) not in compact(body):
            violations.append(f"{label}:{method_name}が近傍index query（{required}）を使っていません")
    return violations


def full_scan_owner_violations(text: str, allowed: dict[str, str], label: str) -> list[str]:
    violations: list[str] = []
    starts = method_starts(text)
    for match in SCAN_RE.finditer(text):
        index = text.count("\n", 0, match.start())
        owner = scan_owner(starts, match.start())
        if owner is None:
            violations.append(f"{label}:{index + 1}行目の全件scanの所属methodを特定できません")
        elif owner not in allowed:
            violations.append(f"{label}:{owner}が許可なくforeign site全件scanを使っています")
    return violations


def violations_in_texts(
    foreign_text: str,
    transfer_text: str,
    perception_text: str,
    terrain_text: str,
    zone_text: str,
) -> list[str]:
    violations = hot_method_violations(foreign_text, FOREIGN_HOT_METHODS, "ForeignChunkService")
    violations.extend(hot_method_violations(transfer_text, TRANSFER_HOT_METHODS, "ForeignTransferService"))
    violations.extend(hot_method_violations(perception_text, PERCEPTION_HOT_METHODS, "ForeignPerceptionService"))
    violations.extend(hot_method_violations(zone_text, ZONE_HOT_METHODS, "ZoneResolver"))
    violations.extend(full_scan_owner_violations(foreign_text, {}, "ForeignChunkService"))
    violations.extend(full_scan_owner_violations(transfer_text, {}, "ForeignTransferService"))
    violations.extend(full_scan_owner_violations(perception_text, ALLOWED_PERCEPTION_FULL_SCAN_METHODS, "ForeignPerceptionService"))
    violations.extend(full_scan_owner_violations(terrain_text, ALLOWED_TERRAIN_FULL_SCAN_METHODS, "ForeignSiteTerrainService"))
    violations.extend(full_scan_owner_violations(zone_text, {}, "ZoneResolver"))
    return violations


def run_check() -> int:
    violations = violations_in_texts(
        FOREIGN_SOURCE.read_text(encoding="utf-8"),
        TRANSFER_SOURCE.read_text(encoding="utf-8"),
        PERCEPTION_SOURCE.read_text(encoding="utf-8"),
        TERRAIN_SOURCE.read_text(encoding="utf-8"),
        ZONE_SOURCE.read_text(encoding="utf-8"),
    )
    if violations:
        print("foreign hotpath scan check FAILED:", file=sys.stderr)
        for violation in violations:
            print(f"- {violation}", file=sys.stderr)
        return 1
    print("foreign hotpath scan check passed")
    return 0


VALID_FOREIGN = """
class X {
}
"""

VALID_TRANSFER = """
class X {
    static void ensureLeftoverEntities(ServerPlayer player) {
        for (var site : worldData.foreignSitesNear(player.blockPosition(), 42.0D)) {
        }
    }
}
"""


def valid_perception_fixture() -> str:
    bodies = {
        "static void onChunkWatch(ServerPlayer player, ChunkPos chunk)": "for (var site : worldData.foreignSitesNear(chunkCenter, queryRadius)) {}",
        "static boolean shouldSuppressInteraction(ServerPlayer player, BlockPos pos)": "for (var site : worldData.foreignSitesNear(pos, queryRadius)) {}",
        "static void ensureEdgeCompassOffer(ServerPlayer player)": "for (var site : worldData.sitesNear(player.blockPosition(), 12.0D)) {}",
        "static Optional<ForeignChunkService.CompassTarget> resolveCompassTarget(ServerPlayer player)": "for (var site : worldData.sitesNear(player.blockPosition(), range)) {}",
        "static void discoverSharedForeignNear(ServerPlayer player, double radius)": "for (var site : worldData.foreignSitesNear(player.blockPosition(), radius)) {}",
        "static void updateForeignContact(ServerPlayer player)": "for (var site : worldData.foreignSitesNear(player.blockPosition(), 2.4D)) {}",
        "static void emitForeignCue(ServerPlayer player)": "for (var site : worldData.foreignSitesNear(player.blockPosition(), 72.0D)) {}",
        "static void resendFakeBlock(ServerPlayer player, BlockPos pos)": "for (var site : worldData.foreignSitesNear(pos, queryRadius)) {}",
        "static void synchronizeRealBlocks(MinecraftServer server)": "for (var site : data.sites().values()) {}",
    }
    parts = ["class X {"]
    for signature, statement in bodies.items():
        parts.append(f"    {signature} {{\n        {statement}\n    }}")
    parts.append("}")
    return "\n".join(parts)


VALID_TERRAIN = """
class X {
    private static java.util.List<BlockPos> occupiedSiteCenters(MinecraftServer server) {
        for (var site : data(server).sites().values()) {
        }
    }
    static boolean processWorldgenStaging(MinecraftServer server) {
        for (var site : data.sites().values()) {
        }
    }
}
"""


VALID_ZONE = """
class X {
    private static String resolveReality(MinecraftServer server, BlockPos pos, @Nullable UUID playerId) {
        for (var site : foreign.foreignSitesWithinOwnRadius(pos, 4)) {
        }
    }
}
"""


def expect(name: str, foreign_text: str, transfer_text: str, perception_text: str, terrain_text: str, zone_text: str, expected: str | None) -> list[str]:
    violations = violations_in_texts(foreign_text, transfer_text, perception_text, terrain_text, zone_text)
    if expected is None and violations:
        return [f"{name}: PASS予定なのに失敗: {violations[0]}"]
    if expected is not None and not any(expected in violation for violation in violations):
        return [f"{name}: {expected}を検出できません: {violations}"]
    return []


def run_selftest() -> int:
    valid = valid_perception_fixture()
    failures: list[str] = []
    failures.extend(expect("valid fixture", VALID_FOREIGN, VALID_TRANSFER, valid, VALID_TERRAIN, VALID_ZONE, None))
    hot_scan = valid.replace(
        "for (var site : worldData.foreignSitesNear(player.blockPosition(), 2.4D)) {}",
        "for (var site : worldData.sites().values()) {}",
    )
    failures.extend(expect("hot full scan fixture", VALID_FOREIGN, VALID_TRANSFER, hot_scan, VALID_TERRAIN, VALID_ZONE, "updateForeignContact"))
    missing_index = VALID_TRANSFER.replace("foreignSitesNear(player.blockPosition(), 42.0D)", "java.util.List.of()")
    failures.extend(expect("missing index fixture", VALID_FOREIGN, missing_index, valid, VALID_TERRAIN, VALID_ZONE, "ensureLeftoverEntities"))
    unallowed_scan = valid.replace(
        "for (var site : worldData.sitesNear(player.blockPosition(), range)) {}",
        "for (var site : worldData.sitesNear(player.blockPosition(), range)) {}\n        for (var extra : data(server).sites().values()) {}",
    )
    failures.extend(expect("unallowed extra scan fixture", VALID_FOREIGN, VALID_TRANSFER, unallowed_scan, VALID_TERRAIN, VALID_ZONE, "resolveCompassTarget"))
    whitespace_scan = valid.replace(
        "for (var site : worldData.foreignSitesNear(player.blockPosition(), 2.4D)) {}",
        "for (var site : worldData.sites()\n                .values()) {}",
    )
    failures.extend(expect("whitespace hot scan fixture", VALID_FOREIGN, VALID_TRANSFER, whitespace_scan, VALID_TERRAIN, VALID_ZONE, "updateForeignContact"))
    transfer_scan = VALID_TRANSFER.replace("foreignSitesNear(player.blockPosition(), 42.0D)", "sites().values()")
    failures.extend(expect("transfer full scan fixture", VALID_FOREIGN, transfer_scan, valid, VALID_TERRAIN, VALID_ZONE, "ensureLeftoverEntities"))
    terrain_extra_scan = VALID_TERRAIN.replace(
        "static boolean processWorldgenStaging(MinecraftServer server) {",
        "static void unintendedScan(MinecraftServer server) {\n        for (var site : data.sites().values()) {}\n    }\n    static boolean processWorldgenStaging(MinecraftServer server) {",
    )
    failures.extend(expect("terrain unallowed scan fixture", VALID_FOREIGN, VALID_TRANSFER, valid, terrain_extra_scan, VALID_ZONE, "unintendedScan"))
    facade_scan = VALID_FOREIGN.replace("class X {", "class X {\n    static void synchronizeRealBlocks(MinecraftServer server) {\n        for (var site : data.sites().values()) {\n        }\n    }")
    failures.extend(expect("facade full scan fixture", facade_scan, VALID_TRANSFER, valid, VALID_TERRAIN, VALID_ZONE, "synchronizeRealBlocks"))
    zone_scan = VALID_ZONE.replace("foreign.foreignSitesWithinOwnRadius(pos, 4)", "foreign.sites().values()")
    failures.extend(expect("zone full scan fixture", VALID_FOREIGN, VALID_TRANSFER, valid, VALID_TERRAIN, zone_scan, "resolveReality"))
    failures.extend(expect("missing method", VALID_FOREIGN, VALID_TRANSFER, "class X {}", VALID_TERRAIN, VALID_ZONE, "抽出できません"))
    if failures:
        print("foreign hotpath scan selftest FAILED:", file=sys.stderr)
        for failure in failures:
            print(f"- {failure}", file=sys.stderr)
        return 1
    print("foreign hotpath scan selftest passed")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=("check", "selftest"))
    args = parser.parse_args()
    return run_check() if args.command == "check" else run_selftest()


if __name__ == "__main__":
    raise SystemExit(main())
