#!/usr/bin/env python3
"""S2-06の村/縁の地NBTテンプレートを決定論的に生成する。"""
from pathlib import Path
import gzip
import io
import nbtlib
from nbtlib.tag import Byte, Compound, Int, List, String

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "mod/src/main/resources/data/understory/structure"
DATA_VERSION = 3955  # Minecraft 1.21.1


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

    def save(self, namespace_path):
        blocks = List[Compound]()
        for (x, y, z), state in sorted(self.blocks.items(), key=lambda item: (item[0][1], item[0][2], item[0][0])):
            entry = Compound({
                "pos": List[Int]([Int(x), Int(y), Int(z)]),
                "state": Int(state),
            })
            if (x, y, z) in self.block_nbt:
                entry["nbt"] = self.block_nbt[(x, y, z)]
            blocks.append(entry)
        root = nbtlib.File({
            "size": List[Int]([Int(self.sx), Int(self.sy), Int(self.sz)]),
            "entities": List[Compound](),
            "blocks": blocks,
            "palette": List[Compound](self.palette),
            "DataVersion": Int(DATA_VERSION),
        })
        path = OUT / f"{namespace_path}.nbt"
        path.parent.mkdir(parents=True, exist_ok=True)
        buffer = io.BytesIO()
        root.write(buffer)
        path.write_bytes(gzip.compress(buffer.getvalue(), mtime=0))
        print(path.relative_to(ROOT), len(blocks), "blocks")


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


def main():
    for kind, sx in [
        ("archive", 7),
        ("newspaper_office", 7),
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


if __name__ == "__main__":
    main()
