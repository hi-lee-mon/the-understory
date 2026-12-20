#!/usr/bin/env python3
"""S2-05の小物テクスチャを生成する。"""
import argparse
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
ASSET_ROOT = ROOT / 'mod/src/main/resources/assets/understory'


def scratched_record(texture_dir: Path):
    img = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for y in range(16):
        for x in range(16):
            dx = x - 7.5
            dy = y - 7.5
            r = (dx * dx + dy * dy) ** 0.5
            if r <= 7.2:
                d.point((x, y), fill=(24, 25, 29, 255))
            if 4.6 < r < 5.2 or 2.7 < r < 3.0:
                d.point((x, y), fill=(43, 46, 51, 255))
            if r < 2.2:
                d.point((x, y), fill=(143, 123, 79, 255))
            if r < 0.8:
                d.point((x, y), fill=(230, 225, 211, 255))
    for xy in [(3, 3, 5, 2), (10, 3, 12, 4), (2, 10, 4, 12), (11, 11, 13, 10), (4, 14, 6, 13)]:
        d.line(xy, fill=(166, 158, 137, 180), width=1)
    for x, y in [(0, 7), (1, 7), (15, 8), (14, 8), (7, 0), (8, 15)]:
        d.point((x, y), fill=(0, 0, 0, 0))
    texture_dir.mkdir(parents=True, exist_ok=True)
    img.save(texture_dir / 'scratched_record_harvest.png')
    print('scratched_record_harvest.png')




INK = (43, 46, 51, 255)
PAPER = (230, 225, 211, 255)
BLANK = (239, 233, 220, 255)
GROUND = (62, 74, 82, 255)
GROUND_DARK = (38, 46, 54, 255)
GILT = (143, 123, 79, 255)
VERMILION = (181, 68, 44, 255)
WOOD = (104, 82, 55, 255)
WOOD_LIGHT = (139, 111, 72, 255)
SHADOW = (72, 70, 65, 255)


def transparent_canvas():
    img = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    return img, ImageDraw.Draw(img)


def basket_icon(texture_dir: Path):
    img, d = transparent_canvas()
    # 持ち手。先に描いて籠の口へ隠す。
    d.arc((3, 0, 13, 9), 190, 350, fill=INK, width=2)
    d.arc((5, 1, 11, 7), 200, 340, fill=WOOD_LIGHT, width=1)
    # 台形の籠本体。編み目を横縦両方へ入れる。
    d.polygon([(2, 6), (14, 6), (12, 14), (4, 14)], fill=WOOD, outline=INK)
    d.line((3, 8, 13, 8), fill=WOOD_LIGHT, width=1)
    d.line((4, 11, 12, 11), fill=WOOD_LIGHT, width=1)
    for x0, x1 in ((4, 5), (7, 7), (10, 9), (12, 11)):
        d.line((x0, 6, x1, 14), fill=SHADOW, width=1)
    d.line((2, 6, 14, 6), fill=GILT, width=1)
    # 欠けた縁と拾い物らしい小さな月白の紙片。
    d.point((13, 6), fill=(0, 0, 0, 0))
    d.point((4, 13), fill=(0, 0, 0, 0))
    d.polygon([(7, 5), (10, 5), (11, 8), (8, 8)], fill=PAPER, outline=INK)
    d.line((8, 6, 10, 6), fill=GILT, width=1)
    texture_dir.mkdir(parents=True, exist_ok=True)
    img.save(texture_dir / 'picking_basket.png')
    print('picking_basket.png')


def pouch_base(d, wide=False, expanded=False):
    if wide:
        body = [(2, 7), (3, 5), (13, 5), (14, 7), (13, 14), (3, 14)]
    elif expanded:
        body = [(3, 7), (4, 5), (12, 5), (13, 7), (14, 13), (2, 13)]
    else:
        body = [(4, 7), (5, 5), (11, 5), (12, 7), (11, 14), (5, 14)]
    d.polygon(body, fill=GROUND, outline=INK)
    if expanded:
        # 拡張口。左右へ開いた襞と継ぎ目を形で出す。
        d.polygon([(3, 4), (5, 2), (11, 2), (13, 4), (12, 6), (4, 6)], fill=GROUND_DARK, outline=INK)
        d.line((5, 3, 7, 6), fill=BLANK, width=1)
        d.line((11, 3, 9, 6), fill=BLANK, width=1)
        d.line((6, 8, 10, 12), fill=GILT, width=1)
        d.line((10, 8, 6, 12), fill=GILT, width=1)
    else:
        # 口を縛った袋。首の括れと朱の結び目を小さく置く。
        d.polygon([(5, 4), (6, 2), (10, 2), (11, 4), (10, 6), (6, 6)], fill=GROUND_DARK, outline=INK)
        d.line((6, 5, 10, 5), fill=VERMILION, width=1)
        d.point((8, 4), fill=VERMILION)
    if wide:
        # 大型は横いっぱいの補強帯と二つの留めで識別する。
        d.line((3, 9, 13, 9), fill=GILT, width=1)
        d.point((6, 9), fill=INK)
        d.point((10, 9), fill=INK)
    else:
        # 通常/拡張は歪んだ輪郭と底部の継ぎ目で識別する。
        d.line((6, 12, 10, 12), fill=GILT, width=1)
        d.line((5, 9, 4, 10), fill=BLANK, width=1)
    # 完全な袋形にしない欠け。
    d.point((13 if wide else 11, 13 if wide else 13), fill=(0, 0, 0, 0))


def pouch_icon(texture_dir: Path, filename: str, *, wide=False, expanded=False):
    img, d = transparent_canvas()
    pouch_base(d, wide=wide, expanded=expanded)
    texture_dir.mkdir(parents=True, exist_ok=True)
    img.save(texture_dir / filename)
    print(filename)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        '--output-root',
        type=Path,
        default=ASSET_ROOT,
        help='assets/understory相当の出力root。検証時は一時directoryを渡す',
    )
    args = parser.parse_args()
    texture_dir = args.output_root / 'textures/item'
    scratched_record(texture_dir)
    basket_icon(texture_dir)
    pouch_icon(texture_dir, 'salvage_pouch.png')
    pouch_icon(texture_dir, 'salvage_pouch_large.png', wide=True)
    pouch_icon(texture_dir, 'salvage_pouch_expanded.png', expanded=True)


if __name__ == '__main__':
    main()
