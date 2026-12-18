#!/usr/bin/env python3
"""HG-0103用の小さいlegacy SavedData fixtureを作る。

外部依存を増やさないため、必要なNBT型だけを直接書く。
使い方: python3 scripts/write_legacy_save_fixture.py <world/dataのパス>
"""

from __future__ import annotations

import gzip
import os
import struct
import sys
import uuid
from dataclasses import dataclass
from typing import Any

TAG_END = 0
TAG_BYTE = 1
TAG_INT = 3
TAG_LONG = 4
TAG_STRING = 8
TAG_LIST = 9
TAG_COMPOUND = 10
TAG_INT_ARRAY = 11

DATA_VERSION_1_21_1 = 3955


@dataclass(frozen=True)
class NbtList:
    element_type: int
    values: list[Any]


@dataclass(frozen=True)
class NbtLong:
    value: int


@dataclass(frozen=True)
class NbtIntArray:
    values: list[int]


def utf(value: str) -> bytes:
    encoded = value.encode("utf-8")
    return struct.pack(">H", len(encoded)) + encoded


def payload(tag_type: int, value: Any) -> bytes:
    if tag_type == TAG_BYTE:
        return struct.pack(">b", 1 if value is True else int(value))
    if tag_type == TAG_INT:
        return struct.pack(">i", int(value))
    if tag_type == TAG_LONG:
        return struct.pack(">q", int(value))
    if tag_type == TAG_STRING:
        return utf(str(value))
    if tag_type == TAG_LIST:
        assert isinstance(value, NbtList)
        out = struct.pack(">bi", value.element_type, len(value.values))
        for item in value.values:
            out += payload(value.element_type, item)
        return out
    if tag_type == TAG_COMPOUND:
        assert isinstance(value, dict)
        out = b""
        for key, item in value.items():
            item_type, item_value = typed(item)
            out += struct.pack(">b", item_type) + utf(key) + payload(item_type, item_value)
        return out + struct.pack(">b", TAG_END)
    if tag_type == TAG_INT_ARRAY:
        assert isinstance(value, NbtIntArray)
        out = struct.pack(">i", len(value.values))
        for item in value.values:
            out += struct.pack(">i", item)
        return out
    raise ValueError(f"unsupported NBT type: {tag_type}")


def typed(value: Any) -> tuple[int, Any]:
    if isinstance(value, bool):
        return TAG_BYTE, value
    if isinstance(value, NbtLong):
        return TAG_LONG, value.value
    if isinstance(value, int):
        return TAG_INT, value
    if isinstance(value, str):
        return TAG_STRING, value
    if isinstance(value, NbtList):
        return TAG_LIST, value
    if isinstance(value, dict):
        return TAG_COMPOUND, value
    if isinstance(value, NbtIntArray):
        return TAG_INT_ARRAY, value
    raise ValueError(f"unsupported NBT value: {value!r}")


def write_root_compound(path: str, root: dict[str, Any]) -> None:
    raw = struct.pack(">b", TAG_COMPOUND) + utf("") + payload(TAG_COMPOUND, root)
    tmp = path + ".tmp"
    with gzip.open(tmp, "wb") as output:
        output.write(raw)
    os.replace(tmp, path)


def legacy_chapter_progress() -> dict[str, Any]:
    chapter01 = {
        "ending": "full_moon",
        "binder_uuid": "7e571737-0000-4000-8000-000000000037",
        "binder_name": "LegacyFixture",
        "bound_at": NbtLong(123456),
        "blackout_ends_at": NbtLong(-1),
        "blackout_ticks_remaining": 0,
        "world_effects_applied": True,
        "elder_rescued": True,
        "farm_built": True,
        # farm_schema_version は意図的に書かない。v1→v2で farm_built=true なら 1 へ補完される。
        "village_light_added": True,
        "letters_moved": False,
        "report_issued": True,
        "harvest_spawned": False,
        "starlights_placed": False,
        "forest_lights_placed": False,
        "witness_names": NbtList(TAG_STRING, ["LegacyWitness"]),
        "future_legacy_record": "keep-legacy-record",
    }
    canonical_partial = {
        "ending": "full_moon",
        "binder_uuid": "7e571737-0000-4000-8000-000000000038",
        "binder_name": "CanonicalFixture",
        "bound_at": NbtLong(123500),
        "world_effects_applied": False,
        "witness_names": NbtList(TAG_STRING, ["CanonicalWitness"]),
        "effect_states": {
            "letters_move": {"completed": True, "future_effect_field": "keep-effect"},
        },
        "future_canonical_record": "keep-canonical-record",
    }
    return {
        "data": {
            "future_chapter_root": "keep-chapter-root",
            "chapters": {
                "chapter01": chapter01,
                "chapter01_moon_forest": canonical_partial,
            },
            "stagnation_indexes": {"chapter02_unread_harbor": 12},
        },
        "DataVersion": DATA_VERSION_1_21_1,
    }


def nbt_uuid(value: str) -> NbtIntArray:
    number = uuid.UUID(value).int
    parts = []
    for shift in (96, 64, 32, 0):
        chunk = (number >> shift) & 0xFFFFFFFF
        parts.append(chunk - 0x100000000 if chunk >= 0x80000000 else chunk)
    return NbtIntArray(parts)


def placement_row(
    placement_id: str,
    *,
    materialized: bool,
    superseded: bool = False,
    defeated: bool = False,
    taken_by: str | None = None,
    taken_at: int = 0,
    position: int | None = None,
    acquired_by: list[str] | None = None,
) -> dict[str, Any]:
    row: dict[str, Any] = {
        "placement_id": placement_id,
        "materialized": materialized,
        "superseded": superseded,
        "defeated": defeated,
        "schema_version": 4,
        "taken_at": NbtLong(taken_at),
        "acquired_by": NbtList(TAG_STRING, acquired_by or []),
    }
    if taken_by is not None:
        row["taken_by"] = nbt_uuid(taken_by)
    if position is not None:
        row["position"] = NbtLong(position)
    return row


def legacy_content_placements() -> dict[str, Any]:
    player_a = "7e571737-0000-4000-8000-000000000101"
    player_b = "7e571737-0000-4000-8000-000000000102"
    player_restart = "7e571737-0000-4000-8000-000000000037"
    rows = [
        placement_row(
            "understory:vs20_molder_material_1",
            materialized=True,
            taken_by=player_a,
            taken_at=100,
            position=111,
            acquired_by=[player_a],
        ),
        placement_row(
            "understory:chapter01/drift_beach/molder_material_1",
            materialized=False,
            superseded=True,
            defeated=True,
            taken_by=player_b,
            taken_at=50,
            position=222,
            acquired_by=[player_b],
        ),
        placement_row(
            "understory:vs20_molder_material_3",
            materialized=True,
            taken_by=player_a,
            taken_at=100,
            position=333,
            acquired_by=[player_a],
        ),
        placement_row(
            "understory:chapter01/drift_beach/molder_material_3",
            materialized=True,
            taken_by=player_b,
            taken_at=100,
            position=444,
            acquired_by=[player_b],
        ),
        # #374: personal_instanceの取得者集合と、旧world_unique行のlazy migration入力。
        placement_row(
            "understory:chapter01/moon_forest/end1",
            materialized=True,
            acquired_by=[player_restart],
        ),
        placement_row(
            "understory:chapter01/moon_forest/end2",
            materialized=True,
            taken_by=player_restart,
            taken_at=400,
        ),
        # HG-0106c: schema v4以前の動的世代行。verify側でceilingへ圧縮されることを見る。
        placement_row(
            "discard_object:7e571737-0000-4000-8000-000000000104:l1_bin:minecraft:paper:1",
            materialized=True,
            superseded=True,
            position=501,
        ),
        placement_row(
            "discard_object:7e571737-0000-4000-8000-000000000104:l1_bin:minecraft:paper:2",
            materialized=True,
            taken_by=player_a,
            taken_at=200,
            position=502,
        ),
        placement_row(
            "discard_object:7e571737-0000-4000-8000-000000000104:l1_bin:minecraft:paper:4",
            materialized=True,
            superseded=True,
            position=504,
        ),
        placement_row(
            "discard_object:7e571737-0000-4000-8000-000000000104:l1_bin:minecraft:paper:5",
            materialized=True,
            position=505,
        ),
        # HG-0106c: write phaseでcompact archive化済みの配達に対応する旧terminal placement行。
        placement_row(
            "origin_delivery:vs37_delivery_returned",
            materialized=True,
            taken_by=player_b,
            taken_at=300,
            position=506,
        ),
    ]
    return {
        "data": {
            "schema_version": 4,
            "placements": NbtList(TAG_COMPOUND, rows),
        },
        "DataVersion": DATA_VERSION_1_21_1,
    }


def legacy_small_encounter() -> dict[str, Any]:
    return {
        "data": {
            "schema_version": 1,
            "phase": "waiting",
            "core_delivery_id": "origin_delivery:restart_fixture",
        },
        "DataVersion": DATA_VERSION_1_21_1,
    }


def legacy_moonlit_trial() -> dict[str, Any]:
    return {
        "data": {
            "schema_version": 1,
            "phase": "waiting",
            "core_delivery_id": "understory:vs32_moonlit_trial_core",
        },
        "DataVersion": DATA_VERSION_1_21_1,
    }


def legacy_molder_economy() -> dict[str, Any]:
    player_a = "7e571737-0000-4000-8000-000000000101"
    player_b = "7e571737-0000-4000-8000-000000000102"
    legacy_row = {
        "id": "understory:vs23_resident_watch",
        "kind": "resident",
        "pos": NbtLong(100),
        "phase": "hostile",
        "attacks": {player_a: 3, player_b: 1},
    }
    canonical_row = {
        "id": "understory:chapter01/moon_forest/resident_watch",
        "kind": "resident",
        "pos": NbtLong(200),
        "entity": nbt_uuid(player_b),
        "phase": "stilled",
        "stilled_by": nbt_uuid(player_a),
        "stilled_at": NbtLong(77),
        "attacks": {player_a: 1},
    }
    return {
        "data": {
            "schema_version": 1,
            "creatures": NbtList(TAG_COMPOUND, [legacy_row, canonical_row]),
        },
        "DataVersion": DATA_VERSION_1_21_1,
    }


def main() -> int:
    if len(sys.argv) != 2:
        print("使い方: python3 scripts/write_legacy_save_fixture.py <world/dataのパス>", file=sys.stderr)
        return 2
    out_dir = sys.argv[1]
    os.makedirs(out_dir, exist_ok=True)
    write_root_compound(os.path.join(out_dir, "understory_chapter_progress.dat"), legacy_chapter_progress())
    write_root_compound(os.path.join(out_dir, "understory_content_placements.dat"), legacy_content_placements())
    write_root_compound(os.path.join(out_dir, "understory_small_encounter.dat"), legacy_small_encounter())
    write_root_compound(os.path.join(out_dir, "understory_moonlit_trial.dat"), legacy_moonlit_trial())
    write_root_compound(os.path.join(out_dir, "understory_molder_economy.dat"), legacy_molder_economy())
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
