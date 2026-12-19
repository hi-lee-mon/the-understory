#!/usr/bin/env python3
"""S2-05の実体テクスチャを生成する。GeoJSONのbox UVへ沿って色面を置き、全面ノイズの仮置きへ退行させない。"""
import argparse
import json
import random
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
ASSET_ROOT = ROOT / 'mod/src/main/resources/assets/understory'
SOURCE_GEO = ROOT / 'work/assets/generator_inputs/geo/entity'

PALETTES = {
    'nomi': {
        'base': (224, 217, 196, 255), 'shadow': (173, 163, 139, 255), 'deep': (112, 99, 74, 255),
        'accent': (143, 123, 79, 255), 'eye': (43, 46, 51, 255), 'red': (141, 72, 53, 255),
    },
    'waiting_beast': {
        'base': (68, 82, 74, 255), 'shadow': (48, 60, 56, 255), 'deep': (34, 45, 46, 255),
        'accent': (112, 111, 79, 255), 'eye': (220, 165, 75, 255), 'red': (155, 69, 48, 255),
    },
    'moon_wolf': {
        'base': (58, 72, 90, 255), 'shadow': (41, 51, 66, 255), 'deep': (29, 37, 48, 255),
        'accent': (125, 146, 168, 255), 'eye': (210, 156, 72, 255), 'moon': (205, 214, 218, 255),
        'red': (120, 54, 43, 255),
    },
    'molder_mass': {
        'base': (96, 94, 75, 255), 'shadow': (68, 69, 58, 255), 'deep': (49, 53, 46, 255),
        'accent': (158, 120, 70, 255), 'paper': (220, 212, 190, 255), 'eye': (196, 75, 45, 255),
        'red': (196, 75, 45, 255),
    },
}


def set_cube_uv(cube, uv):
    """uv key位置をsize直後へ揃え、入力JSONのkey順へ出力が依存しないようにする。"""
    items = [(key, value) for key, value in cube.items() if key != 'uv']
    reordered = {}
    inserted = False
    for key, value in items:
        reordered[key] = value
        if key == 'size' and not inserted:
            reordered['uv'] = uv
            inserted = True
    if not inserted:
        reordered['uv'] = uv
    cube.clear()
    cube.update(reordered)


def assign_box_uvs(data):
    """cube UV占有域を128x128へ重なりなく置き直す。生成textureをUV基準にするため、手作業配置の重なりを残さない。"""
    bones = data['minecraft:geometry'][0]['bones']
    placements = []
    for bone in bones:
        for cube in bone.get('cubes', []):
            sx, sy, sz = cube['size']
            width = int(np_ceil(2 * (sx + sz)))
            height = int(np_ceil(sy + sz))
            placements.append((bone, cube, width, height))
    x = 1
    y = 1
    shelf_height = 0
    for bone, cube, width, height in placements:
        if x + width >= 128:
            x = 1
            y += shelf_height + 1
            shelf_height = 0
        if y + height >= 128:
            raise ValueError(f"UV space is full before {bone['name']}")
        set_cube_uv(cube, [x, y])
        x += width + 1
        shelf_height = max(shelf_height, height)


def np_ceil(value):
    return int(value) + (1 if float(value) != int(value) else 0)


def varied(color, rng, amount=5):
    return tuple(max(0, min(255, c + rng.randint(-amount, amount))) for c in color[:3]) + (color[3],)


def clip_rect(box):
    x0, y0, x1, y1 = box
    return max(0, x0), max(0, y0), min(128, x1), min(128, y1)


def fill_noisy(draw, box, color, rng, amount=5):
    x0, y0, x1, y1 = clip_rect(box)
    for y in range(y0, y1):
        for x in range(x0, x1):
            draw.point((x, y), fill=varied(color, rng, amount))


def box_regions(u, v, sx, sy, sz):
    # Bedrock box UVの占有域。厳密な面配置まで絵を割らず、占有域を骨の役割色で塗る。
    return (u, v, u + 2 * (sx + sz), v + sy + sz)


def color_for(name, bone, palette):
    bone = bone.lower()
    if 'eye' in bone:
        return palette.get('eye', palette['accent'])
    if 'moon_shard' in bone:
        return palette.get('moon', palette['paper'] if 'paper' in palette else palette['accent'])
    if 'paper' in bone:
        return palette.get('paper', palette['base'])
    if 'plank' in bone:
        return palette.get('accent', palette['base'])
    if 'thread' in bone or 'red' in bone:
        return palette.get('red', palette['accent'])
    if 'mane' in bone or 'back_roots' in bone:
        return palette.get('accent', palette['shadow'])
    if 'tail' in bone or 'leg' in bone:
        return palette.get('shadow', palette['base'])
    if 'lip' in bone or 'core' in bone:
        return palette.get('deep', palette['shadow'])
    return palette['base']


def detail(draw, name, bone, u, v, sx, sy, sz, palette):
    # 前面に当たる領域へ小さな目・紙縁・月の階調を足す。UV占有域からはみ出さない。
    fx0 = u + sz
    fy0 = v + sz
    fx1 = fx0 + sx
    fy1 = fy0 + sy
    x0, y0, x1, y1 = clip_rect((fx0, fy0, fx1, fy1))
    if x1 <= x0 or y1 <= y0:
        return
    if 'eye' in bone:
        draw.rectangle((x0, y0, max(x0, x1 - 1), max(y0, y1 - 1)), fill=palette.get('eye'))
        draw.point((min(x0 + 1, x1 - 1), y0), fill=(255, 235, 170, 255))
    elif 'paper' in bone or name == 'nomi' and bone in {'body_page', 'torn_edge'}:
        for yy in range(y0 + 1, y1 - 1, 2):
            draw.line((x0 + 1, yy, x1 - 2, yy), fill=palette['shadow'], width=1)
        draw.line((x1 - 2, y0, x1 - 1, y1 - 1), fill=palette['accent'], width=1)
    elif 'moon_shard' in bone:
        draw.line((x0, y1 - 1, x1 - 1, y0), fill=(230, 238, 233, 255), width=1)
        draw.line((x0, y0, x0, y1 - 1), fill=palette['accent'], width=1)
    elif 'plank' in bone:
        for xx in range(x0 + 1, x1, 3):
            draw.line((xx, y0, xx, y1 - 1), fill=palette['deep'], width=1)
    elif bone in {'head', 'neck'}:
        # 顔の中心をわずかに明るくして、暗色mobでも視線の位置を作る。
        cx = (x0 + x1) // 2
        cy = (y0 + y1) // 2
        draw.point((cx, cy), fill=palette['accent'])


def generate(name, geo_out_dir: Path, texture_out_dir: Path):
    path = SOURCE_GEO / f'{name}.geo.json'
    data = json.loads(path.read_text())
    assign_box_uvs(data)
    geo_out_dir.mkdir(parents=True, exist_ok=True)
    texture_out_dir.mkdir(parents=True, exist_ok=True)
    (geo_out_dir / f'{name}.geo.json').write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n")
    palette = PALETTES[name]
    rng = random.Random(20261212 + sum(ord(c) for c in name))
    img = Image.new('RGBA', (128, 128), palette['deep'])
    draw = ImageDraw.Draw(img)
    # 背景は未使用でも暗い影色。box UV占有域だけを役割色で塗る。
    bones = data['minecraft:geometry'][0]['bones']
    # 大きな骨から描き、小さな部位を後から重ねる。
    ordered = sorted(bones, key=lambda b: 0 if b['name'] in {'body', 'body_page', 'root'} else 1)
    for bone in ordered:
        for cube in bone.get('cubes', []):
            u, v = cube.get('uv', [0, 0])
            sx, sy, sz = cube['size']
            region = box_regions(int(u), int(v), np_ceil(sx), np_ceil(sy), np_ceil(sz))
            fill_noisy(draw, region, color_for(name, bone['name'], palette), rng, 4)
            detail(draw, name, bone['name'], int(u), int(v), np_ceil(sx), np_ceil(sy), np_ceil(sz), palette)
            # 占有域の下端をわずかに落として面の向きを読めるようにする。
            x0, y0, x1, y1 = clip_rect(region)
            if y1 > y0:
                draw.line((x0, y1 - 1, x1 - 1, y1 - 1), fill=palette['shadow'], width=1)
    img.save(texture_out_dir / f'{name}.png')
    print(f'{name}.png')


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        '--output-root',
        type=Path,
        default=ASSET_ROOT,
        help='assets/understory相当の出力root。検証時は一時directoryを渡す',
    )
    args = parser.parse_args()
    geo_out_dir = args.output_root / 'geo/entity'
    texture_out_dir = args.output_root / 'textures/entity'
    for entity in ['nomi', 'waiting_beast', 'moon_wolf', 'molder_mass']:
        generate(entity, geo_out_dir, texture_out_dir)


if __name__ == '__main__':
    main()
