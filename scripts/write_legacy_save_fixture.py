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
from dataclasses import dataclass
from typing import Any

TAG_END = 0
TAG_BYTE = 1
TAG_INT = 3
TAG_LONG = 4
TAG_STRING = 8
TAG_LIST = 9
TAG_COMPOUND = 10

DATA_VERSION_1_21_1 = 3955


@dataclass(frozen=True)
class NbtList:
    element_type: int
    values: list[Any]


@dataclass(frozen=True)
class NbtLong:
    value: int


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
        "report_issued": False,
        "harvest_spawned": False,
        "starlights_placed": False,
        "forest_lights_placed": False,
        "witness_names": NbtList(TAG_STRING, ["LegacyWitness"]),
    }
    return {
        "data": {
            "chapters": {"chapter01": chapter01},
            "stagnation_indexes": {},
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
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
