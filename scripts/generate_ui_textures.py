#!/usr/bin/env python3
"""S2-05のUIテクスチャを生成する。docs/18 §1 の色トークンだけを使う。"""
import argparse
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
ASSET_ROOT = ROOT / 'mod/src/main/resources/assets/understory'

INK = (43, 46, 51, 255)
PAPER = (230, 225, 211, 255)
GROUND = (62, 74, 82, 255)
GILT = (143, 123, 79, 255)
BLANK = (239, 233, 220, 255)
SLOT = (211, 204, 185, 255)
SLOT_DARK = (116, 109, 94, 255)
VERMILION = (181, 68, 44, 255)


def slot(draw, x, y, result=False):
    pad = 1
    draw.rectangle((x - pad, y - pad, x + 16 + pad, y + 16 + pad), fill=SLOT_DARK)
    draw.rectangle((x, y, x + 15, y + 15), fill=SLOT)
    draw.line((x, y, x + 15, y), fill=(244, 239, 226, 255))
    draw.line((x, y, x, y + 15), fill=(244, 239, 226, 255))
    if result:
        draw.rectangle((x - 3, y - 3, x + 18, y + 18), outline=GILT, width=1)
        # 結果は拾い直しなので、朱は小さな一点に留める。
        draw.point((x + 17, y - 2), fill=VERMILION)


def player_inventory(draw):
    for row in range(3):
        for col in range(9):
            slot(draw, 8 + col * 18, 84 + row * 18)
    for col in range(9):
        slot(draw, 8 + col * 18, 142)


def base(texture_dir: Path, name, input_slots, result_slot, marks):
    img = Image.new('RGBA', (176, 166), PAPER)
    draw = ImageDraw.Draw(img)
    # 灰青の器の外縁と古金の罫。
    draw.rectangle((0, 0, 175, 165), outline=GROUND, width=3)
    draw.rectangle((4, 4, 171, 161), outline=GILT, width=1)
    # 欠けた角。
    for x, y, sx, sy in [(0, 0, 1, 1), (175, 0, -1, 1), (0, 165, 1, -1), (175, 165, -1, -1)]:
        for i in range(7):
            draw.point((x + sx * i, y + sy * (6 - i)), fill=GROUND)
    # 綴じ目。
    for y in range(12, 158, 18):
        draw.rectangle((4, y, 8, y + 1), fill=GILT)
    # 入力/結果スロット。
    for xy in input_slots:
        slot(draw, *xy)
    if result_slot:
        slot(draw, *result_slot, result=True)
    player_inventory(draw)
    # 器ごとの不完全な円と継ぎ目。
    for cx, cy in marks:
        r = 8
        draw.arc((cx - r, cy - r, cx + r, cy + r), 20, 310, fill=GILT, width=1)
    # 用途アイコン。文字でなく、欠けた形で slot の役割を示す。
    icon_rows = {
        'salvage_forge.png': [(8, 48, 'template'), (26, 48, 'base'), (44, 48, 'addition')],
        'naming_stand.png': [(27, 47, 'material'), (76, 47, 'tag')],
    }.get(name, [])
    for x, y, kind in icon_rows:
        cx, cy = x + 8, y + 8
        if kind == 'template':
            draw.arc((cx - 4, cy - 4, cx + 4, cy + 4), 30, 300, fill=SLOT_DARK, width=1)
        elif kind == 'base':
            draw.polygon([(cx, cy - 4), (cx + 4, cy), (cx, cy + 4), (cx - 4, cy)], outline=SLOT_DARK)
        elif kind == 'addition':
            draw.line((cx - 4, cy + 3, cx + 4, cy - 3), fill=SLOT_DARK, width=1)
            draw.point((cx + 4, cy - 3), fill=GILT)
        elif kind == 'material':
            draw.rectangle((cx - 3, cy - 2, cx + 3, cy + 3), outline=SLOT_DARK)
            draw.point((cx + 3, cy - 3), fill=GILT)
        elif kind == 'tag':
            draw.rectangle((cx - 4, cy - 3, cx + 3, cy + 3), outline=SLOT_DARK)
            draw.point((cx + 4, cy), fill=GILT)
    # 紙の繊維。読む面を濁らない程度の薄さに留める。
    for x, y, length in [(18, 14, 22), (92, 19, 34), (121, 72, 20), (36, 70, 28), (138, 10, 18)]:
        draw.line((x, y, x + length, y), fill=(217, 211, 193, 255), width=1)
    texture_dir.mkdir(parents=True, exist_ok=True)
    # vanillaのGuiGraphics.blitはtexture canvasを256x256と仮定する。正確sizeで保存すると
    # UVがずれて全体が引き伸ばされ、装飾枠とスロット座標が大きくずれる（Issue #584）。
    # 描画内容は176x166のまま、透明な256x256 canvasの左上へ載せて保存する。
    canvas = Image.new('RGBA', (256, 256), (0, 0, 0, 0))
    canvas.paste(img, (0, 0))
    canvas.save(texture_dir / name)
    print(name)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        '--output-root',
        type=Path,
        default=ASSET_ROOT,
        help='assets/understory相当の出力root。検証時は一時directoryを渡す',
    )
    args = parser.parse_args()
    texture_dir = args.output_root / 'textures/gui/container'
    # salvage forge: template/base/addition + result。鎚・欠片・余白の三角形をスロットへ入れる。
    base(texture_dir, 'salvage_forge.png', [(8, 48), (26, 48), (44, 48)], (98, 48), [(73, 55), (132, 55)])
    base(texture_dir, 'naming_stand.png', [(27, 47), (76, 47)], (134, 47), [(55, 55), (108, 55)])


if __name__ == '__main__':
    main()
