#!/usr/bin/env python3
"""村/縁の地と港の構造NBTテンプレートを決定論的に生成する。"""
from pathlib import Path
import gzip
import io
import json
import math
import struct
import sys

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "mod/src/main/resources/data/understory/structure"
DATA_VERSION = 3955  # Minecraft 1.21.1


# 構造NBTはbyte/int/string/list/compoundだけを使う。外部NBT依存をCIと開発VMへ持ち込まず、
# 必要なprimitive/container tagだけをここでdeterministicに書く。
class Byte(int):
    pass


class Int(int):
    pass


class String(str):
    pass


class Compound(dict):
    pass


class List(list):
    def __init__(self, values=(), item_type=None):
        super().__init__(values)
        self.item_type = item_type

    @classmethod
    def __class_getitem__(cls, item_type):
        def typed(values=()):
            return cls(values, item_type)
        return typed


def tag_id(value):
    if isinstance(value, Byte):
        return 1
    if isinstance(value, Int):
        return 3
    if isinstance(value, String):
        return 8
    if isinstance(value, List):
        return 9
    if isinstance(value, Compound):
        return 10
    raise TypeError(f"unsupported NBT value: {type(value)!r}")


def write_utf(out, value):
    encoded = value.encode("utf-8")
    out.write(struct.pack(">H", len(encoded)))
    out.write(encoded)


def write_payload(out, value):
    if isinstance(value, Byte):
        out.write(struct.pack(">b", int(value)))
    elif isinstance(value, Int):
        out.write(struct.pack(">i", int(value)))
    elif isinstance(value, String):
        write_utf(out, str(value))
    elif isinstance(value, List):
        item_type = value.item_type
        item_ids = {tag_id(item) for item in value}
        if len(item_ids) > 1:
            raise ValueError("mixed NBT list item types")
        inferred = next(iter(item_ids), 0)
        if item_type is not None and inferred not in (0, tag_id(item_type())):
            raise ValueError("NBT list item type mismatch")
        out.write(bytes([tag_id(item_type()) if item_type is not None else inferred]))
        out.write(struct.pack(">i", len(value)))
        for item in value:
            write_payload(out, item)
    elif isinstance(value, Compound):
        for key, child in value.items():
            out.write(bytes([tag_id(child)]))
            write_utf(out, str(key))
            write_payload(out, child)
        out.write(b"\x00")
    else:
        raise TypeError(f"unsupported NBT value: {type(value)!r}")


def write_root_compound(root):
    out = io.BytesIO()
    out.write(bytes([10]))
    write_utf(out, "")
    write_payload(out, root)
    return out.getvalue()


def props(**entries):
    return Compound({key: String(str(value)) for key, value in entries.items()})


class Template:
    def __init__(self, sx, sy, sz):
        self.sx, self.sy, self.sz = sx, sy, sz
        self.palette = []
        self.palette_ids = {}
        self.blocks = {}
        self.block_nbt = {}

    def state(self, name, properties=None):
        state = Compound({"Name": String(name)})
        if properties:
            state["Properties"] = props(**properties)
        key = (name, tuple(sorted((properties or {}).items())))
        if key not in self.palette_ids:
            self.palette_ids[key] = len(self.palette)
            self.palette.append(state)
        return self.palette_ids[key]

    def set(self, x, y, z, name, properties=None, nbt=None):
        if not (0 <= x < self.sx and 0 <= y < self.sy and 0 <= z < self.sz):
            raise ValueError((x, y, z, name))
        self.blocks[(x, y, z)] = self.state(name, properties)
        if nbt:
            self.block_nbt[(x, y, z)] = nbt

    def fill(self, x1, y1, z1, x2, y2, z2, name, properties=None):
        for x in range(min(x1, x2), max(x1, x2) + 1):
            for y in range(min(y1, y2), max(y1, y2) + 1):
                for z in range(min(z1, z2), max(z1, z2) + 1):
                    self.set(x, y, z, name, properties)

    def clear(self):
        self.fill(0, 0, 0, self.sx - 1, self.sy - 1, self.sz - 1, "minecraft:air")

    def floor(self, name="minecraft:spruce_planks"):
        self.fill(0, 0, 0, self.sx - 1, 0, self.sz - 1, name)

    def hut_shell(self, floor="minecraft:spruce_planks", wall="minecraft:oak_planks", log="minecraft:spruce_log", roof="minecraft:spruce_slab"):
        cx, cz = self.sx // 2, self.sz // 2
        self.clear()
        self.floor(floor)
        for y in range(1, 4):
            for x in range(self.sx):
                for z in range(self.sz):
                    edge = x in (0, self.sx - 1) or z in (0, self.sz - 1)
                    door = z == self.sz - 1 and x == cx and y <= 2
                    if edge and not door:
                        corner = x in (0, self.sx - 1) and z in (0, self.sz - 1)
                        self.set(x, y, z, log if corner else wall)
        # 屋根は1マス張り出すが、テンプレート中心と床座標を崩さない。
        roof_props = {"type": "bottom"}
        for x in range(self.sx):
            for z in range(self.sz):
                self.set(x, 4, z, roof, roof_props)
        # 内部空間を明示して、地形の草や岩が残らないようにする。
        for x in range(1, self.sx - 1):
            for z in range(1, self.sz - 1):
                for y in range(1, 4):
                    if not (z == self.sz - 1 and x == cx and y <= 2):
                        self.set(x, y, z, "minecraft:air")

    def root_compound(self):
        blocks = List[Compound]()
        for (x, y, z), state in sorted(self.blocks.items(), key=lambda item: (item[0][1], item[0][2], item[0][0])):
            entry = Compound({
                "pos": List[Int]([Int(x), Int(y), Int(z)]),
                "state": Int(state),
            })
            if (x, y, z) in self.block_nbt:
                entry["nbt"] = self.block_nbt[(x, y, z)]
            blocks.append(entry)
        return Compound({
            "size": List[Int]([Int(self.sx), Int(self.sy), Int(self.sz)]),
            "entities": List[Compound](),
            "blocks": blocks,
            "palette": List[Compound](self.palette),
            "DataVersion": Int(DATA_VERSION),
        })

    def serialized(self):
        return gzip.compress(write_root_compound(self.root_compound()), mtime=0)

    def save(self, namespace_path):
        path = OUT / f"{namespace_path}.nbt"
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(self.serialized())
        print(path.relative_to(ROOT), len(self.blocks), "blocks")


def jigsaw(name, target, final_state="minecraft:air"):
    return Compound({
        "id": String("minecraft:jigsaw"),
        "name": String(name),
        "target": String(target),
        "pool": String("understory:village_farm"),
        "joint": String("aligned"),
        "final_state": String(final_state),
    })


def lantern(t, x, y, z):
    t.set(x, y, z, "minecraft:lantern", {"hanging": "true"})


def carpet(t, x, z, color="minecraft:red_carpet"):
    t.set(x, 1, z, color)


def make_hut(kind, sx=7, sz=7):
    t = Template(sx, 5, sz)
    t.hut_shell()
    cx, cz = sx // 2, sz // 2
    lantern(t, cx, 3, cz)
    if kind == "archive":
        t.set(cx, 1, cz, "minecraft:lectern")
        for x, z in [(1, 1), (2, 1), (sx - 2, 1), (sx - 3, 1)]:
            t.set(x, 1, z, "minecraft:bookshelf")
            t.set(x, 2, z, "minecraft:bookshelf")
        t.set(1, 1, cz, "minecraft:barrel")
        t.set(sx - 2, 1, cz, "minecraft:chest")
        carpet(t, cx - 1, cz + 1, "minecraft:blue_carpet")
        carpet(t, cx + 1, cz + 1, "minecraft:blue_carpet")
        t.set(1, 1, sz - 2, "minecraft:potted_poppy")
    elif kind == "newspaper_office":
        t.set(cx, 1, cz, "minecraft:lectern")
        t.set(cx - 1, 1, cz, "minecraft:cartography_table")
        t.set(cx + 1, 1, cz, "minecraft:barrel")
        t.set(1, 1, 1, "minecraft:oak_slab")
        t.set(1, 1, 2, "minecraft:chest")
        t.set(sx - 2, 1, 1, "minecraft:composter")
        carpet(t, cx, cz + 1, "minecraft:yellow_carpet")
    elif kind == "letter_office":
        # 郵便所＋詰所。書見台・分類台・手紙棚を手前へ、奥に寝泊まりの気配を残す。
        t.set(cx, 1, cz, "minecraft:lectern")
        t.set(cx - 1, 1, cz, "minecraft:cartography_table")
        t.set(cx + 1, 1, cz, "minecraft:barrel")
        t.set(1, 1, 1, "minecraft:bookshelf")
        t.set(1, 2, 1, "minecraft:bookshelf")
        t.set(1, 1, 2, "minecraft:barrel")
        t.set(sx - 2, 1, 1, "minecraft:white_wool")
        t.set(sx - 2, 2, 1, "minecraft:white_wool")
        t.set(sx - 2, 1, sz - 2, "minecraft:chest")
        t.set(1, 1, sz - 2, "minecraft:hay_block")
        carpet(t, cx, cz + 1, "minecraft:light_blue_carpet")
        carpet(t, cx - 1, cz + 1, "minecraft:white_carpet")
        # 救出前は開店準備中。入口を仮留めし、letter_office_open effectだけが外す。
        t.set(cx, 1, sz - 1, "minecraft:spruce_fence")
        t.set(cx, 2, sz - 1, "minecraft:spruce_fence")
    elif kind == "edge_resident_home":
        t.set(cx - 1, 1, cz, "minecraft:chest")
        t.set(cx + 1, 1, cz, "minecraft:hay_block")
        t.set(1, 1, 1, "minecraft:composter")
        t.set(sx - 2, 1, 1, "minecraft:barrel")
        carpet(t, cx, cz + 1, "minecraft:brown_carpet")
    elif kind == "visitor_lodging":
        # 2つの簡易寝床と行李。バニラbedの向きを固定し、見た目だけで滞在場と分かるようにする。
        for x in (1, sx - 3):
            t.set(x, 1, 1, "minecraft:red_bed", {"facing": "south", "part": "head", "occupied": "false"})
            t.set(x, 1, 2, "minecraft:red_bed", {"facing": "south", "part": "foot", "occupied": "false"})
        t.set(cx, 1, 2, "minecraft:chest")
        t.set(cx + 1, 1, cz, "minecraft:barrel")
        t.set(cx - 1, 1, cz, "minecraft:crafting_table")
        carpet(t, cx, cz + 1, "minecraft:white_carpet")
    elif kind == "training_hall":
        t.set(cx, 1, cz, "understory:salvage_forge")
        t.set(cx - 1, 1, cz, "minecraft:blast_furnace")
        t.set(cx + 1, 1, cz, "minecraft:anvil")
        t.set(1, 1, 1, "minecraft:grindstone")
        t.set(sx - 2, 1, 1, "minecraft:smithing_table")
        t.set(1, 1, sz - 2, "minecraft:barrel")
        t.set(sx - 2, 1, sz - 2, "minecraft:chest")
    return t


def make_open_shelter(discard):
    t = Template(7, 5, 7)
    t.clear()
    t.floor("minecraft:coarse_dirt" if discard else "minecraft:spruce_planks")
    for x in (0, 6):
        for z in (0, 6):
            t.fill(x, 1, z, x, 3, z, "minecraft:spruce_fence")
    t.fill(0, 4, 0, 6, 4, 6, "minecraft:spruce_slab", {"type": "bottom"})
    lantern(t, 3, 3, 3)
    if discard:
        t.set(3, 1, 3, "minecraft:composter")
        t.set(1, 1, 3, "minecraft:coarse_dirt")
        t.set(5, 1, 3, "minecraft:rooted_dirt")
        t.set(3, 1, 1, "minecraft:oak_fence")
        t.set(3, 1, 5, "minecraft:oak_fence")
    else:
        # 中央は既存の共同箱機能接触点へ空け、屋根と回収動線だけを足す。
        t.set(3, 1, 3, "minecraft:air")
        t.set(1, 1, 2, "minecraft:oak_slab")
        t.set(5, 1, 2, "minecraft:oak_slab")
        t.set(2, 1, 5, "minecraft:barrel")
    return t


def make_bulletin_board():
    t = Template(5, 5, 5)
    t.clear()
    t.fill(1, 0, 2, 3, 0, 2, "minecraft:spruce_planks")
    t.fill(1, 1, 2, 3, 2, 2, "minecraft:oak_planks")
    t.set(2, 3, 2, "minecraft:spruce_slab", {"type": "bottom"})
    t.set(2, 1, 3, "minecraft:lectern")
    t.set(1, 1, 1, "minecraft:oak_fence")
    t.set(3, 1, 1, "minecraft:oak_fence")
    lantern(t, 2, 3, 3)
    return t


def make_naming_stand():
    t = Template(7, 5, 7)
    t.clear()
    t.floor("minecraft:stone_bricks")
    t.set(3, 1, 3, "understory:naming_stand")
    for x in (2, 4):
        for z in (2, 4):
            t.set(x, 1, z, "minecraft:bookshelf")
    for x in (1, 5):
        t.fill(x, 1, 1, x, 3, 1, "minecraft:stone_brick_wall")
        t.fill(x, 1, 5, x, 3, 5, "minecraft:stone_brick_wall")
    lantern(t, 3, 3, 3)
    carpet(t, 3, 4, "minecraft:purple_carpet")
    return t


def make_listening_place():
    t = Template(7, 5, 7)
    t.clear()
    t.floor("minecraft:oak_planks")
    t.set(3, 1, 3, "minecraft:jukebox")
    t.set(2, 1, 4, "minecraft:oak_stairs", {"facing": "north"})
    t.set(4, 1, 4, "minecraft:oak_stairs", {"facing": "north"})
    t.set(3, 1, 5, "minecraft:oak_stairs", {"facing": "north"})
    for x in (0, 6):
        for z in (0, 6):
            t.fill(x, 1, z, x, 3, z, "minecraft:spruce_fence")
    t.fill(0, 4, 0, 6, 4, 6, "minecraft:spruce_slab", {"type": "bottom"})
    lantern(t, 3, 3, 3)
    t.set(1, 1, 4, "minecraft:oak_slab")
    t.set(5, 1, 4, "minecraft:oak_slab")
    return t


def make_training_ground():
    t = Template(7, 4, 7)
    t.clear()
    t.floor("minecraft:coarse_dirt")
    for x in range(7):
        for z in range(7):
            if x in (0, 6) or z in (0, 6):
                if not (x == 3 and z == 0):
                    t.set(x, 1, z, "minecraft:oak_fence")
    t.set(3, 1, 3, "understory:salvage_forge")
    t.set(2, 1, 3, "minecraft:oak_log")
    t.set(4, 1, 3, "minecraft:oak_log")
    return t


def make_farm_core():
    t = Template(7, 4, 7)
    t.clear()
    t.floor("minecraft:farmland")
    # 中央の歩行芯と水張り。作物列は東西モジュールが受け持つ。
    t.fill(3, 0, 0, 3, 0, 6, "minecraft:dirt_path")
    t.set(3, 0, 3, "minecraft:water")
    for x in (0, 6):
        for z in range(7):
            t.set(x, 1, z, "minecraft:oak_fence")
    for z in (0, 6):
        for x in range(7):
            t.set(x, 1, z, "minecraft:oak_fence")
    # 接続部はfenceでなくjigsaw。構成後にfinal_stateへ置き換える。
    t.set(0, 1, 3, "minecraft:jigsaw", nbt=jigsaw("understory:farm_west", "understory:farm_row", "minecraft:air"))
    t.set(6, 1, 3, "minecraft:jigsaw", nbt=jigsaw("understory:farm_east", "understory:farm_row", "minecraft:air"))
    t.set(3, 1, 0, "minecraft:jigsaw", nbt=jigsaw("understory:farm_north", "understory:farm_storage", "minecraft:air"))
    t.set(3, 1, 5, "minecraft:lantern", {"hanging": "false"})
    return t


def make_farm_row(crop):
    t = Template(5, 3, 7)
    t.clear()
    t.floor("minecraft:farmland")
    for x in (1, 2, 3):
        for z in range(1, 6):
            t.set(x, 1, z, crop)
    t.fill(0, 0, 3, 4, 0, 3, "minecraft:dirt_path")
    t.set(2, 0, 3, "minecraft:water")
    # 両端に入口候補を持たせ、親の東西どちらへでも接続できるようにする。
    t.set(0, 1, 3, "minecraft:jigsaw", nbt=jigsaw("understory:entry_west", "understory:none", "minecraft:air"))
    t.set(4, 1, 3, "minecraft:jigsaw", nbt=jigsaw("understory:entry_east", "understory:none", "minecraft:air"))
    return t


def make_farm_storage():
    t = Template(5, 4, 5)
    t.clear()
    t.floor("minecraft:spruce_planks")
    t.set(2, 1, 2, "minecraft:composter")
    t.set(1, 1, 2, "minecraft:barrel")
    t.set(3, 1, 2, "minecraft:chest")
    for x in (0, 4):
        for z in (0, 4):
            t.fill(x, 1, z, x, 2, z, "minecraft:spruce_fence")
    t.fill(0, 3, 0, 4, 3, 4, "minecraft:spruce_slab", {"type": "bottom"})
    t.set(2, 1, 4, "minecraft:jigsaw", nbt=jigsaw("understory:entry_south", "understory:none", "minecraft:air"))
    lantern(t, 2, 2, 2)
    return t


def make_edge_ruin(index):
    t = Template(5, 4, 5)
    t.clear()
    t.fill(0, 0, 0, 4, 0, 4, "minecraft:coarse_dirt")
    blocks = {
        0: [(1, 1, 1, "minecraft:cracked_stone_bricks"), (3, 1, 1, "minecraft:mossy_stone_bricks"), (1, 2, 1, "minecraft:cracked_stone_bricks"), (2, 1, 3, "minecraft:calcite")],
        1: [(2, 1, 1, "minecraft:mossy_stone_bricks"), (2, 2, 1, "minecraft:mossy_cobblestone"), (1, 1, 3, "minecraft:bone_block"), (3, 1, 2, "minecraft:gravel")],
        2: [(1, 1, 2, "minecraft:calcite"), (2, 1, 2, "minecraft:cracked_stone_bricks"), (3, 1, 2, "minecraft:mossy_stone_bricks"), (2, 2, 2, "minecraft:cracked_stone_bricks")],
        3: [(1, 1, 1, "minecraft:bone_block"), (3, 1, 3, "minecraft:calcite"), (2, 1, 2, "minecraft:mossy_cobblestone"), (2, 2, 2, "minecraft:gravel")],
    }[index]
    for x, y, z, block in blocks:
        t.set(x, y, z, block)
    return t


# ---- C2-02: 読まれなかった港 ----
# 港構造は「配置器として読める最小の正典形状」をNBTへ閉じ込める。
# 全景をairで矩形クリアしない——大きな構造物が地形を削りすぎないよう、
# 内部だけを必要箇所で明示的に空ける。

def box(t, x1, y1, z1, x2, y2, z2, block, properties=None):
    t.fill(x1, y1, z1, x2, y2, z2, block, properties)


def air_box(t, x1, y1, z1, x2, y2, z2):
    box(t, x1, y1, z1, x2, y2, z2, "minecraft:air")


def distance_to_segment(x, z, ax, az, bx, bz):
    dx, dz = bx - ax, bz - az
    length2 = dx * dx + dz * dz
    if length2 == 0:
        return ((x - ax) ** 2 + (z - az) ** 2) ** 0.5
    u = max(0.0, min(1.0, ((x - ax) * dx + (z - az) * dz) / length2))
    px, pz = ax + dx * u, az + dz * u
    return ((x - px) ** 2 + (z - pz) ** 2) ** 0.5


def shell(t, x1, z1, x2, z2, height, floor_block, wall_block, roof_block, doors=()):
    box(t, x1, 0, z1, x2, 0, z2, floor_block)
    for y in range(1, height + 1):
        for x in range(x1, x2 + 1):
            for z in range(z1, z2 + 1):
                edge = x in (x1, x2) or z in (z1, z2)
                if edge and (x, y, z) not in doors:
                    corner = x in (x1, x2) and z in (z1, z2)
                    t.set(x, y, z, "minecraft:spruce_log" if corner else wall_block)
    air_box(t, x1 + 1, 1, z1 + 1, x2 - 1, height, z2 - 1)
    box(t, x1, height + 1, z1, x2, height + 1, z2, roof_block, {"type": "bottom"} if roof_block.endswith("_slab") else None)


def add_house(t, x0, z0, sx=7, sz=7, roof="minecraft:spruce_slab", wall="minecraft:oak_planks", door_side="south"):
    cx = x0 + sx // 2
    door_z = z0 + sz - 1 if door_side == "south" else z0
    doors = {(cx, 1, door_z), (cx, 2, door_z)}
    shell(t, x0, z0, x0 + sx - 1, z0 + sz - 1, 3, "minecraft:spruce_planks", wall, roof, doors)
    # shellの内側airがdoorを残さないため、開口を再度明示する。
    for x, y, z in doors:
        t.set(x, y, z, "minecraft:air")
    t.set(cx, 3, z0 + sz // 2, "minecraft:lantern", {"hanging": "true"})
    furnish_z = z0 + 1 if door_side == "south" else z0 + sz - 2
    t.set(x0 + 1, 1, furnish_z, "minecraft:barrel")
    t.set(x0 + sx - 2, 1, furnish_z, "minecraft:bookshelf")
    t.set(cx, 1, z0 + sz // 2, "minecraft:white_carpet")


def add_mailbox(t, x, z):
    t.set(x, 1, z, "minecraft:oak_fence")
    t.set(x, 2, z, "minecraft:barrel")
    t.set(x, 3, z, "minecraft:white_wool")


def make_harbor_fog_gate():
    t = Template(13, 10, 9)
    # 通過方向へ開いた石門。門柱だけを接地部とし、床は細い砂利路に留める。
    box(t, 5, 0, 0, 7, 0, 8, "minecraft:gravel")
    for x in (1, 2, 10, 11):
        for z in (3, 4, 5):
            box(t, x, 1, z, x, 6, z, "minecraft:mossy_stone_bricks")
    box(t, 1, 7, 3, 11, 7, 5, "minecraft:stone_bricks")
    box(t, 3, 8, 4, 9, 8, 4, "minecraft:mossy_stone_bricks")
    # 文字の貼りついた白い欠片と、灯台方向へ目を引く残火。
    for x, y in [(2, 4), (3, 5), (9, 4), (10, 5), (6, 7)]:
        t.set(x, y, 2, "minecraft:white_wool")
    for x, y, z in [(1, 5, 3), (1, 4, 5), (11, 5, 3), (11, 4, 5)]:
        t.set(x, y, z, "minecraft:white_wool")
    t.set(2, 7, 2, "minecraft:lantern", {"hanging": "true"})
    t.set(10, 7, 2, "minecraft:lantern", {"hanging": "true"})
    # 門の内側3x3は完全な通過空間。
    air_box(t, 4, 1, 2, 8, 6, 6)
    return t


def make_harbor_cargo_mountain():
    t = Template(43, 18, 33)
    # 貨物山は主軸・倉庫枝・集配所側の三叉路。単なる斜線ではなく、
    # 中央の波止場へ南西・東・北の3本が実際のnavigation routeへ合わせて開く。
    corridors = [
        ((5, 32), (21, 16)),   # cargo_approach_bend側
        ((21, 16), (42, 2)),   # sorting_office_front側
        ((21, 16), (25, 0)),   # warehouse_branch側
    ]
    # 迷路状の荷壁。三叉路だけは幅3以上で空け、側面へ崩れた迂回路を残す。
    for x in range(4, 39):
        for z in range(3, 30):
            d = min(distance_to_segment(x, z, a[0], a[1], b[0], b[1]) for a, b in corridors)
            if d <= 2.5:
                t.set(x, 0, z, "minecraft:gravel")
                continue
            lattice = (x * 31 + z * 17) % 19
            if lattice in (0, 1, 2, 5, 8):
                height = 2 + ((x * 7 + z * 5) % 5)
                block = ["minecraft:barrel", "minecraft:oak_planks", "minecraft:brown_wool", "minecraft:white_wool", "minecraft:yellow_wool"][(x + z) % 5]
                box(t, x, 1, z, x, height, z, block)
    # 崩れた迂回路：荷壁を切る細い空気筋。
    for x, z in [(10, 11), (11, 11), (12, 12), (13, 12), (24, 18), (25, 18), (26, 19), (27, 19)]:
        air_box(t, x, 1, z, x, 3, z)
        t.set(x, 0, z, "minecraft:coarse_dirt")
    # 荷役建屋。
    shell(t, 2, 15, 9, 22, 3, "minecraft:spruce_planks", "minecraft:oak_planks", "minecraft:spruce_slab",
          {(5, 1, 22), (5, 2, 22), (6, 1, 22), (6, 2, 22)})
    for pos in [(5, 1, 22), (5, 2, 22), (6, 1, 22), (6, 2, 22)]:
        t.set(*pos, "minecraft:air")
    t.set(4, 1, 18, "minecraft:cartography_table")
    t.set(7, 1, 18, "minecraft:barrel")
    t.set(5, 3, 19, "minecraft:lantern", {"hanging": "true"})
    # 停止クレーン。柱・腕・吊り鎖だけを高空へ立てる。
    box(t, 32, 1, 18, 34, 12, 20, "minecraft:dark_oak_log")
    air_box(t, 33, 2, 19, 33, 11, 19)
    box(t, 27, 12, 19, 38, 12, 19, "minecraft:dark_oak_log")
    box(t, 28, 13, 19, 37, 13, 19, "minecraft:dark_oak_fence")
    box(t, 28, 9, 19, 28, 11, 19, "minecraft:chain")
    t.set(28, 8, 19, "minecraft:barrel")
    # 見晴らし用の小さな足場。
    box(t, 35, 5, 22, 38, 5, 25, "minecraft:spruce_planks")
    for x in (35, 38):
        for z in (22, 25):
            box(t, x, 1, z, x, 4, z, "minecraft:spruce_fence")
    return t


def make_harbor_sorting_office():
    t = Template(19, 10, 17)
    doors = {(9, 1, 0), (9, 2, 0), (9, 1, 16), (9, 2, 16)}
    shell(t, 0, 0, 18, 16, 5, "minecraft:stone_bricks", "minecraft:mud_bricks", "minecraft:mud_brick_slab", doors)
    for pos in doors:
        t.set(*pos, "minecraft:air")
    # 入口の分類台。
    t.set(8, 1, 2, "minecraft:cartography_table")
    t.set(10, 1, 2, "minecraft:lectern")
    # 棚迷路：中央通路と横ずれ通路を残す。
    for z in (4, 7, 10):
        for x in list(range(2, 7)) + list(range(12, 17)):
            for y in (1, 2, 3):
                t.set(x, y, z, "minecraft:bookshelf" if (x + z + y) % 3 else "minecraft:barrel")
    # 戻り郵便区画は赤系の床と白い束で読めるようにする。
    box(t, 2, 1, 13, 6, 1, 15, "minecraft:red_carpet")
    for x, z in [(3, 13), (4, 14), (5, 13), (3, 15)]:
        t.set(x, 2, z, "minecraft:white_wool")
    # 奥の分類室。棚のさらに奥へ抜ける。
    box(t, 12, 1, 13, 16, 1, 15, "minecraft:blue_carpet")
    t.set(14, 2, 14, "minecraft:cartography_table")
    t.set(15, 2, 14, "minecraft:barrel")
    for x, z in [(5, 5), (13, 5), (5, 12), (13, 12)]:
        t.set(x, 4, z, "minecraft:lantern", {"hanging": "true"})
    return t


def make_harbor_town():
    t = Template(45, 12, 35)
    # 中心路地と広場。建物は路の外へ寄せる。
    box(t, 21, 0, 0, 23, 0, 34, "minecraft:gravel")
    box(t, 0, 0, 15, 44, 0, 19, "minecraft:gravel")
    box(t, 18, 0, 13, 26, 0, 21, "minecraft:stone_bricks")
    # 家屋6棟。
    houses = [(3, 3), (14, 2), (29, 25), (37, 22), (1, 24), (36, 3)]
    building_boxes = [(f"house{i}", x, z, x + 6, z + 6) for i, (x, z) in enumerate(houses)]
    building_boxes.append(("tavern", 9, 23, 19, 32))
    for i, (name_a, ax1, az1, ax2, az2) in enumerate(building_boxes):
        for name_b, bx1, bz1, bx2, bz2 in building_boxes[i + 1:]:
            if ax1 <= bx2 and ax2 >= bx1 and az1 <= bz2 and az2 >= bz1:
                raise ValueError(f"港町の建物bboxが重なります: {name_a} vs {name_b}")
    for i, (x, z) in enumerate(houses):
        door_side = "south" if z < 15 else "north"
        add_house(t, x, z, 7, 7, "minecraft:spruce_slab", "minecraft:oak_planks" if i % 2 == 0 else "minecraft:mud_bricks", door_side)
        add_mailbox(t, x + 3, z + 8 if z < 15 else z - 2)
    # 酒場は広間とカウンターを持つ大きな棟。
    shell(t, 9, 23, 19, 32, 4, "minecraft:dark_oak_planks", "minecraft:dark_oak_planks", "minecraft:dark_oak_slab",
          {(14, 1, 23), (14, 2, 23), (15, 1, 23), (15, 2, 23)})
    for pos in [(14, 1, 23), (14, 2, 23), (15, 1, 23), (15, 2, 23)]:
        t.set(*pos, "minecraft:air")
    box(t, 11, 1, 28, 17, 1, 28, "minecraft:oak_slab")
    for x, z in [(12, 25), (16, 25), (12, 30), (16, 30)]:
        t.set(x, 1, z, "minecraft:oak_stairs", {"facing": "north"})
    t.set(14, 4, 28, "minecraft:lantern", {"hanging": "true"})
    # 宛名書き殴り壁。広場へ面するが、南北の主路は塞がない。
    box(t, 10, 1, 12, 18, 4, 12, "minecraft:blackstone")
    for x, y in [(11, 2), (13, 3), (15, 2), (17, 3), (12, 1), (16, 1)]:
        t.set(x, y, 11, "minecraft:white_wool")
    t.set(14, 5, 12, "minecraft:lantern", {"hanging": "false"})
    return t


def make_harbor_keeper_house():
    t = Template(21, 14, 21)
    doors = {(6, 1, 2), (6, 2, 2)}
    shell(t, 2, 2, 10, 9, 3, "minecraft:spruce_planks", "minecraft:oak_planks", "minecraft:spruce_slab", doors)
    for pos in doors:
        t.set(*pos, "minecraft:air")
    # 宛先不明の手紙の山を置く奥区画。
    box(t, 3, 1, 3, 5, 1, 5, "minecraft:white_carpet")
    for x, y, z in [(3, 2, 3), (4, 2, 4), (5, 2, 3), (4, 3, 4)]:
        t.set(x, y, z, "minecraft:white_wool")
    t.set(8, 1, 5, "minecraft:barrel")
    t.set(6, 3, 6, "minecraft:lantern", {"hanging": "true"})
    # 裏手から灯台への埋没階段。斜めに上がる足場と手すりを残す。
    steps = [
        (12, 1, 10), (13, 2, 9), (14, 3, 8), (15, 4, 7),
        (16, 5, 6), (17, 6, 5), (18, 7, 4), (18, 8, 3),
    ]
    for i, (x, y, z) in enumerate(steps):
        t.set(x, y, z, "minecraft:stone_brick_stairs", {"facing": "east" if i % 2 == 0 else "south"})
        air_box(t, x, y + 1, z, x, y + 3, z)
        t.set(x + 1, y, z, "minecraft:stone_brick_wall")
    # 埋没部の斜め足場を示す崩れた石材。
    for x, y, z in [(12, 0, 10), (13, 1, 9), (14, 2, 8), (15, 3, 7), (16, 4, 6), (17, 5, 5)]:
        t.set(x, y, z, "minecraft:mossy_stone_bricks")
    return t


def make_harbor_keeper_stairs():
    t = Template(33, 12, 23)
    # 守の家の裏手からswitchbackを経て灯台西口まで、幅3Bの埋没階段を掛ける。
    # world座標ではなくtemplate中心anchorへ相対化したswitchback形状で、灯台複合だけが担う登り導線。
    start = (8, 19)
    turn = (3, 7)
    end = (29, 2)

    def interpolate(a, b):
        ax, az = a
        bx, bz = b
        steps = max(abs(bx - ax), abs(bz - az)) * 2
        points = []
        for i in range(steps + 1):
            u = i / steps
            x = round(ax + (bx - ax) * u)
            z = round(az + (bz - az) * u)
            if not points or points[-1] != (x, z):
                points.append((x, z))
        return points

    path = interpolate(start, turn)[:-1] + interpolate(turn, end)
    for index, (x, z) in enumerate(path):
        y = min(6, int((index * 6 + len(path) - 2) // max(1, len(path) - 1)))
        facing = "south" if index < len(path) // 3 else "east"
        for wz in (-1, 0, 1):
            t.set(x, y, z + wz, "minecraft:stone_brick_stairs", {"facing": facing})
            air_box(t, x, y + 1, z + wz, x, y + 3, z + wz)
            if y > 0:
                t.set(x, y - 1, z + wz, "minecraft:mossy_stone_bricks")
        if index % 5 == 0:
            t.set(x, y + 1, z - 1, "minecraft:stone_brick_wall")
        if index % 7 == 3:
            t.set(x, y + 1, z + 2, "minecraft:stone_brick_wall")
    # switchbackの蹴込みが崩れていることを示す欠けと苔。通行本体は残す。
    for x, y, z in [(4, 0, 8), (6, 0, 10), (13, 2, 6), (19, 3, 5), (24, 5, 3)]:
        t.set(x, y, z, "minecraft:mossy_stone_bricks")
    return t


def make_harbor_lighthouse():
    t = Template(11, 65, 11)
    # 土台込み総高61B。塔身はy5〜52の48B帯。
    box(t, 1, 0, 1, 9, 2, 9, "minecraft:stone_bricks")
    box(t, 1, 3, 1, 9, 4, 9, "minecraft:mossy_stone_bricks")
    air_box(t, 2, 5, 2, 8, 52, 8)
    for y in range(5, 53):
        for x in range(11):
            for z in range(11):
                edge = x in (1, 9) or z in (1, 9)
                ring = (x in (1, 9) and 1 <= z <= 9) or (z in (1, 9) and 1 <= x <= 9)
                if ring:
                    block = "minecraft:stone_bricks" if (y // 4) % 2 == 0 else "minecraft:mossy_stone_bricks"
                    t.set(x, y, z, block)
    # 守の家側（西）の入口。土台天端から塔身の螺旋階段へ入れる。
    air_box(t, 0, 5, 4, 1, 7, 6)
    # 螺旋階段。1段ずつ連続し、灯室まで到達できる。
    ring = [(2, 2), (3, 2), (4, 2), (5, 2), (6, 2), (7, 2), (8, 2), (8, 3), (8, 4), (8, 5), (8, 6), (8, 7), (8, 8),
            (7, 8), (6, 8), (5, 8), (4, 8), (3, 8), (2, 8), (2, 7), (2, 6), (2, 5), (2, 4), (2, 3)]
    for step in range(48):
        x, z = ring[step % len(ring)]
        y = 5 + step
        facing = ["east", "south", "west", "north"][(step // 6) % 4]
        t.set(x, y, z, "minecraft:stone_brick_stairs", {"facing": facing})
        air_box(t, x, y + 1, z, x, y + 3, z)
    # 灯室：ガラス越しに船方向へ抜ける残火。
    box(t, 2, 53, 2, 8, 53, 8, "minecraft:stone_bricks")
    # 螺旋階段の最終3段が出る床穴。塞ぐと灯室へ上がれない。
    for z in (3, 4, 5):
        t.set(2, 53, z, "minecraft:air")
    air_box(t, 3, 54, 3, 7, 57, 7)
    for y in (54, 55, 56, 57):
        for x in range(2, 9):
            for z in range(2, 9):
                if x in (2, 8) or z in (2, 8):
                    # 螺旋階段の最終段が出る床穴の上は、ガラスで頭上を塞がない。
                    if (x, z) != (2, 3):
                        t.set(x, y, z, "minecraft:glass")
    t.set(5, 54, 5, "minecraft:sea_lantern")
    t.set(5, 55, 5, "minecraft:lantern", {"hanging": "true"})
    box(t, 1, 58, 1, 9, 58, 9, "minecraft:dark_oak_planks")
    box(t, 3, 59, 3, 7, 59, 7, "minecraft:dark_oak_slab", {"type": "bottom"})
    return t


def ship_piece_u_bounds(kind, sx, sz):
    """layout上のpiece中心から、ship軸s=x-zの所有境界をlocal uへ換算する。"""
    layout = json.loads((ROOT / "mod/src/main/resources/data/understory/understory_content/reef_layouts/unread_harbor.json").read_text())
    anchors = {anchor["name"]: anchor["position"] for anchor in layout["anchors"]}
    centers = {
        "harbor_ship_bow": anchors["harbor_ship_bow_center"],
        "harbor_ship_mid": anchors["harbor_ship_mid_center"],
        "harbor_ship_stern": anchors["harbor_ship_stern_center"],
    }
    axis = {name: pos["x"] - pos["z"] for name, pos in centers.items()}
    seam_bow_mid = (axis["harbor_ship_bow"] + axis["harbor_ship_mid"]) / 2.0
    seam_mid_stern = (axis["harbor_ship_mid"] + axis["harbor_ship_stern"]) / 2.0
    center = centers[kind]
    origin_axis = (center["x"] - sx // 2) - (center["z"] - sz // 2)

    def local_u(seam):
        return (seam - origin_axis + (sz - 1)) / 2.0

    lower = {
        "harbor_ship_bow": None,
        "harbor_ship_mid": local_u(seam_bow_mid),
        "harbor_ship_stern": local_u(seam_mid_stern),
    }[kind]
    upper = {
        "harbor_ship_bow": local_u(seam_bow_mid),
        "harbor_ship_mid": local_u(seam_mid_stern),
        "harbor_ship_stern": None,
    }[kind]
    return lower, upper


def make_harbor_ship_piece(kind):
    sizes = {
        "harbor_ship_bow": (31, 20, 31),
        "harbor_ship_mid": (40, 22, 40),
        "harbor_ship_stern": (31, 24, 31),
    }
    sx, sy, sz = sizes[kind]
    t = Template(sx, sy, sz)
    lower_u, upper_u = ship_piece_u_bounds(kind, sx, sz)
    max_u = (sx - 1 + sz - 1) / 2.0
    for x in range(sx):
        for z in range(sz):
            axis_z = (sz - 1) - z
            u = (x + axis_z) / 2.0
            v = (x - axis_z) / 2.0
            width = 5.2 if kind == "harbor_ship_mid" else 4.8
            if kind == "harbor_ship_bow":
                width *= min(1.0, 0.35 + u / max_u * 0.9)
            elif kind == "harbor_ship_stern":
                width *= min(1.0, 0.35 + (max_u - u) / max_u * 0.9)
            # 物理分割の所有境界。斜めship軸uをpiece中心間の中点で切り、
            # bboxは重なっても実blockはどちらか一方だけが置く。
            if lower_u is not None and u < lower_u:
                continue
            if upper_u is not None and u >= upper_u:
                continue
            av = abs(v)
            if av > width:
                continue
            # 船底と甲板。舷高はy5〜13の9B、外板で16〜20B帯へ入る高さ差を構成する。
            hull_width = max(1.0, width - 1.0)
            if av <= hull_width:
                box(t, x, 6, z, x, 7, z, "minecraft:dark_oak_planks")
                t.set(x, 8, z, "minecraft:spruce_planks")
            if av >= width - 1.0:
                box(t, x, 0, z, x, 18, z, "minecraft:dark_oak_log")
                t.set(x, 19, z, "minecraft:dark_oak_fence")
    # 貨物室はmidだけ。甲板下の空間と、甲板へ開く階段口を持つ。
    if kind == "harbor_ship_mid":
        cx = sx // 2
        cz = sz // 2
        air_box(t, cx - 4, 6, cz - 4, cx + 4, 7, cz + 4)
        box(t, cx - 4, 5, cz - 4, cx + 4, 5, cz + 4, "minecraft:dark_oak_planks")
        for dx, dz in [(-3, -2), (-2, 2), (2, -2), (3, 2)]:
            t.set(cx + dx, 6, cz + dz, "minecraft:barrel")
            t.set(cx + dx, 7, cz + dz, "minecraft:white_wool")
        # 甲板から貨物室へ降りる幅3Bの階段。1段ずつ下り、行きだけでなく戻りもできる。
        for dz in (-1, 0, 1):
            for step in range(3):
                x = cx + 2 - step
                y = 7 - step
                z = cz + dz
                t.set(x, y, z, "minecraft:oak_stairs", {"facing": "west"})
                air_box(t, x, y + 1, z, x, y + 3, z)
        # 甲板arenaの外周へ郵便の山。
        for dx, dz in [(-8, 0), (8, 0), (0, -8), (0, 8), (-5, -5), (5, 5)]:
            box(t, cx + dx, 9, cz + dz, cx + dx, 10, cz + dz, "minecraft:brown_wool")
            t.set(cx + dx, 11, cz + dz, "minecraft:white_wool")
    if kind == "harbor_ship_stern":
        cx = sx // 2
        cz = sz // 2
        # 船尾台座。結末器は置かず、後続Issueが使う台形だけを残す。
        # 船軸でstern側（local zが小さい側）へ寄せる。cz+側へ置くとbow側へ逆転する。
        box(t, cx - 2, 9, cz - 5, cx + 2, 9, cz - 1, "minecraft:stone_bricks")
        box(t, cx - 1, 10, cz - 4, cx + 1, 10, cz - 2, "minecraft:mossy_stone_bricks")
        t.set(cx, 11, cz - 3, "minecraft:sea_lantern")
    if kind == "harbor_ship_bow":
        # 灯台側から船腹へ入る乗船口。斜め船軸へ沿って1段ずつ甲板へ上がる。
        for x in range(sx):
            for z in range(sz):
                axis_z = (sz - 1) - z
                u = (x + axis_z) / 2.0
                v = (x - axis_z) / 2.0
                if -0.5 <= u <= 5.5 and abs(v) <= 2.5:
                    air_box(t, x, 3, z, x, 11, z)
        for x in range(sx):
            for z in range(sz):
                axis_z = (sz - 1) - z
                u = (x + axis_z) / 2.0
                v = (x - axis_z) / 2.0
                if 0.0 <= u < 6.0 and abs(v) <= 2.5:
                    step = int(u)
                    y = 3 + step
                    t.set(x, y, z, "minecraft:dark_oak_stairs", {"facing": "east"})
                    air_box(t, x, y + 1, z, x, y + 3, z)
                if 6.0 <= u < 9.0 and abs(v) <= 2.5:
                    # 乗船階の上端から船内甲板へ繋ぐ平らな踏み場。hull内部の空洞へ落ちずに入れるようにする。
                    t.set(x, 8, z, "minecraft:dark_oak_planks")
                    air_box(t, x, 9, z, x, 11, z)
    return t


def make_harbor_ship_mast():
    t = Template(9, 40, 9)
    # 甲板へ食い込む最下端はmidpieceへ任せ、y1から立てる。piece順へ依存する重複書き込みを避ける。
    box(t, 4, 1, 4, 4, 35, 4, "minecraft:dark_oak_log")
    box(t, 1, 25, 4, 7, 25, 4, "minecraft:dark_oak_log")
    box(t, 2, 29, 4, 6, 29, 4, "minecraft:dark_oak_log")
    # 破れて垂れた帆。白さは残し、中央を裂く。
    for y in range(17, 29):
        half = min(4, max(1, 5 - abs(23 - y) // 2))
        for x in range(4 - half, 5 + half):
            if not (x == 4 and y in (21, 22, 23)):
                t.set(x, y, 5, "minecraft:white_wool")
    box(t, 3, 36, 3, 5, 36, 5, "minecraft:dark_oak_planks")
    return t


def harbor_templates():
    templates = {
        "harbor_fog_gate": make_harbor_fog_gate(),
        "harbor_cargo_mountain": make_harbor_cargo_mountain(),
        "harbor_sorting_office": make_harbor_sorting_office(),
        "harbor_town": make_harbor_town(),
        "harbor_keeper_house": make_harbor_keeper_house(),
        "harbor_keeper_stairs": make_harbor_keeper_stairs(),
        "harbor_lighthouse": make_harbor_lighthouse(),
        "harbor_ship_mast": make_harbor_ship_mast(),
        "harbor_warehouse": make_harbor_warehouse(),
    }
    for kind in ("harbor_ship_bow", "harbor_ship_mid", "harbor_ship_stern"):
        templates[kind] = make_harbor_ship_piece(kind)
    return templates


def state_key(template, palette_index):
    state = template.palette[palette_index]
    properties = tuple(sorted((str(key), str(value)) for key, value in state.get("Properties", {}).items()))
    return str(state["Name"]), properties


def validate_harbor_route_clearance(templates):
    """路を持たない構造がnavigation routeの歩行帯を食わないことを検査する。"""
    content_root = ROOT / "mod/src/main/resources/data/understory/understory_content"
    layout = json.loads((content_root / "reef_layouts/unread_harbor.json").read_text())
    navigation = json.loads((ROOT / "mod/src/main/resources/data/understory/navigation_routes/unread_harbor.json").read_text())
    anchors = {anchor["name"]: anchor["position"] for anchor in layout["anchors"]}
    columns = set()
    for route in navigation["routes"]:
        points = [anchors[name] for name in route["anchors"]]
        for index in range(len(points) - 1):
            a, b = points[index], points[index + 1]
            steps = max(1, math.ceil(max(abs(b["x"] - a["x"]), abs(b["z"] - a["z"])) * 2))
            for step in range(steps + 1):
                u = step / steps
                x = round(a["x"] + (b["x"] - a["x"]) * u)
                z = round(a["z"] + (b["z"] - a["z"]) * u)
                for dx in (-1, 0, 1):
                    for dz in (-1, 0, 1):
                        columns.add((x + dx, z + dz))

    placements = {}
    for path in sorted((content_root / "placements/chapter02/unread_harbor").glob("harbor_*.json")):
        placement = json.loads(path.read_text())
        if placement.get("type") != "structure":
            continue
        placements[placement["subject"]] = placement

    problems = []
    for kind, template in sorted(templates.items()):
        route_owned = kind.startswith("harbor_ship_") or kind in ("harbor_keeper_stairs", "harbor_lighthouse")
        if route_owned:
            continue
        placement = placements[kind]
        anchor_ref = placement["anchor"]
        anchor = anchors[anchor_ref["name"]]
        offset = anchor_ref.get("offset", {})
        center_x = anchor["x"] + offset.get("x", 0)
        center_z = anchor["z"] + offset.get("z", 0)
        origin_x = center_x - template.sx // 2
        origin_z = center_z - template.sz // 2
        for (x, y, z), palette_index in sorted(template.blocks.items()):
            if not 1 <= y <= 6:
                continue
            state = state_key(template, palette_index)
            if state[0] == "minecraft:air":
                continue
            column = (origin_x + x, origin_z + z)
            if column in columns:
                problems.append((kind, column, y, state[0]))
    if problems:
        for kind, column, y, state in problems[:20]:
            print(f"route clearance conflict: {kind} at {column} y={y}: {state}", file=sys.stderr)
        raise SystemExit(f"harbor route clearance conflicts: {len(problems)}")


def validate_harbor_piece_overlaps(templates):
    """物理分割した港構造が配置順へ依存しないことを、生成前の実block集合で検査する。"""
    content_root = ROOT / "mod/src/main/resources/data/understory/understory_content"
    layout = json.loads((content_root / "reef_layouts/unread_harbor.json").read_text())
    anchors = {anchor["name"]: anchor["position"] for anchor in layout["anchors"]}
    placements = {}
    for path in sorted((content_root / "placements/chapter02/unread_harbor").glob("harbor_*.json")):
        placement = json.loads(path.read_text())
        if placement.get("type") != "structure":
            continue
        placements[placement["subject"]] = placement

    worlds = {}
    for kind, template in templates.items():
        placement = placements.get(kind)
        if placement is None:
            raise ValueError(f"harbor placementがありません: {kind}")
        anchor_ref = placement["anchor"]
        anchor = anchors[anchor_ref["name"]]
        offset = anchor_ref.get("offset", {})
        center_x = anchor["x"] + offset.get("x", 0)
        center_y = anchor["y"] + offset.get("y", 0)
        center_z = anchor["z"] + offset.get("z", 0)
        origin_x = center_x - template.sx // 2
        origin_z = center_z - template.sz // 2
        blocks = {}
        for (x, y, z), palette_index in template.blocks.items():
            blocks[(origin_x + x, center_y + y, origin_z + z)] = state_key(template, palette_index)
        worlds[kind] = blocks

    problems = []
    shared_columns = 0
    for index, (kind_a, blocks_a) in enumerate(sorted(worlds.items())):
        for kind_b, blocks_b in sorted(worlds.items())[index + 1:]:
            shared = set(blocks_a) & set(blocks_b)
            shared_columns += len(shared)
            for pos in sorted(shared):
                if blocks_a[pos] != blocks_b[pos]:
                    problems.append((kind_a, kind_b, pos, blocks_a[pos], blocks_b[pos]))
    if problems:
        for kind_a, kind_b, pos, state_a, state_b in problems[:20]:
            print(f"overlap conflict: {kind_a} vs {kind_b} at {pos}: {state_a} != {state_b}", file=sys.stderr)
        raise SystemExit(f"harbor template overlap conflicts: {len(problems)}")
    return shared_columns


def make_harbor_warehouse():
    t = Template(19, 10, 17)
    doors = {(9, 1, 16), (9, 2, 16), (10, 1, 16), (10, 2, 16)}
    shell(t, 0, 0, 18, 16, 5, "minecraft:stone_bricks", "minecraft:bricks", "minecraft:mud_brick_slab", doors)
    for pos in doors:
        t.set(*pos, "minecraft:air")
    # 入口の荷受け場。
    box(t, 7, 1, 12, 12, 1, 14, "minecraft:oak_planks")
    t.set(8, 2, 13, "minecraft:barrel")
    t.set(11, 2, 13, "minecraft:cartography_table")
    # 棚列。END04/個別展示が競合しないよう、奥区画と棚を分ける。
    for z in (6, 8, 10):
        for x in list(range(2, 7)) + list(range(12, 17)):
            for y in (1, 2, 3):
                t.set(x, y, z, "minecraft:barrel" if (x + z + y) % 4 else "minecraft:bookshelf")
    # 奥の独立区画。後のEND04と展示点が別に置ける広さ。
    box(t, 7, 1, 1, 11, 1, 3, "minecraft:blue_carpet")
    for x in (7, 11):
        box(t, x, 1, 4, x, 3, 4, "minecraft:oak_fence")
    t.set(9, 2, 2, "minecraft:lantern", {"hanging": "true"})
    return t


def main():
    for kind, sx in [
        ("archive", 7),
        ("newspaper_office", 7),
        ("letter_office", 7),
        ("edge_resident_home", 7),
        ("visitor_lodging", 9),
        ("training_hall", 7),
    ]:
        make_hut(kind, sx, 7).save(f"village/{kind}")
    make_open_shelter(False).save("village/common_bin_shelter")
    make_open_shelter(True).save("village/common_discard_site")
    make_bulletin_board().save("village/bulletin_board")
    make_naming_stand().save("village/naming_stand")
    make_listening_place().save("village/listening_place")
    make_training_ground().save("village/training_ground")
    make_farm_core().save("village/farm_core")
    make_farm_row("understory:full_moon_crop").save("village/farm_row_fullmoon")
    make_farm_row("understory:eve_fruit_crop").save("village/farm_row_eve")
    make_farm_storage().save("village/farm_storage")
    for i in range(4):
        make_edge_ruin(i).save(f"edge/ruin_part_{i}")
    harbors = harbor_templates()
    validate_harbor_piece_overlaps(harbors)
    validate_harbor_route_clearance(harbors)
    for kind, template in harbors.items():
        template.save(f"harbor/{kind}")


if __name__ == "__main__":
    if "--check" in sys.argv:
        templates = harbor_templates()
        shared = validate_harbor_piece_overlaps(templates)
        validate_harbor_route_clearance(templates)
        mismatches = []
        for kind, template in templates.items():
            path = OUT / f"harbor/{kind}.nbt"
            if not path.exists() or path.read_bytes() != template.serialized():
                mismatches.append(kind)
        if mismatches:
            raise SystemExit("生成scriptとcommit済み港NBTが不一致です: " + ",".join(mismatches))
        print(f"harbor template check PASS: shared blocks={shared}, conflicts=0, route clearance=0, deterministic artifacts={len(templates)}")
    else:
        main()
