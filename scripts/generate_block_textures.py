#!/usr/bin/env python3
"""命名台などblock用の小さなtextureを生成する。"""
import argparse
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
ASSET_ROOT = ROOT / 'mod/src/main/resources/assets/understory'

INK = (43, 46, 51, 255)
PAPER = (230, 225, 211, 255)
BLANK = (239, 233, 220, 255)
GROUND = (62, 74, 82, 255)
GROUND_DARK = (38, 46, 54, 255)
GILT = (143, 123, 79, 255)
WOOD = (92, 76, 55, 255)
SHADOW = (53, 55, 54, 255)


def noisy_fill(d, color, seed_shift=0):
    for y in range(16):
        for x in range(16):
            v = ((x * 7 + y * 11 + seed_shift) % 5) - 2
            d.point((x, y), fill=tuple(max(0, min(255, c + v)) for c in color[:3]) + (color[3],))


def naming_stand_side(path: Path):
    img = Image.new('RGBA', (16, 16), GROUND)
    d = ImageDraw.Draw(img)
    noisy_fill(d, GROUND, 1)
    d.rectangle((0, 0, 15, 2), fill=GROUND_DARK)
    d.rectangle((0, 3, 15, 3), fill=GILT)
    d.rectangle((0, 12, 15, 15), fill=SHADOW)
    d.line((2, 5, 13, 5), fill=INK, width=1)
    d.line((3, 7, 12, 7), fill=(78, 89, 94, 255), width=1)
    # 古い接ぎ目。完全な矩形へ見えないよう角を欠く。
    d.line((1, 9, 5, 9), fill=GILT, width=1)
    d.line((5, 9, 5, 11), fill=GILT, width=1)
    d.point((0, 0), fill=(30, 35, 40, 255))
    d.point((15, 15), fill=(30, 35, 40, 255))
    img.save(path / 'naming_stand_side.png')
    print('naming_stand_side.png')


def naming_stand_top(path: Path):
    img = Image.new('RGBA', (16, 16), WOOD)
    d = ImageDraw.Draw(img)
    noisy_fill(d, WOOD, 5)
    d.rectangle((0, 0, 15, 1), fill=GROUND_DARK)
    d.rectangle((0, 14, 15, 15), fill=GROUND_DARK)
    d.rectangle((0, 0, 1, 15), fill=GROUND_DARK)
    d.rectangle((14, 0, 15, 15), fill=GROUND_DARK)
    d.line((2, 2, 13, 2), fill=GILT, width=1)
    d.line((2, 13, 13, 13), fill=GILT, width=1)
    d.line((2, 2, 2, 13), fill=GILT, width=1)
    d.line((13, 2, 13, 13), fill=GILT, width=1)
    # 中央へ名を預ける器の窪み。色だけでなく四角い段差にする。
    d.rectangle((5, 5, 10, 10), fill=(70, 61, 48, 255))
    d.rectangle((6, 6, 9, 9), fill=(48, 45, 40, 255))
    # blockはsolid render layerのまま使うため、破れは透明ではなく暗い欠けで描く。
    d.point((13, 2), fill=INK)
    img.save(path / 'naming_stand_top.png')
    print('naming_stand_top.png')


def naming_paper(path: Path):
    img = Image.new('RGBA', (16, 16), PAPER)
    d = ImageDraw.Draw(img)
    noisy_fill(d, PAPER, 9)
    d.rectangle((0, 0, 15, 15), outline=INK)
    # 頁の行と古金の綴じ目。右下端を破れた紙らしく欠かす。
    for y in (4, 7, 10):
        d.line((3, y, 11, y), fill=(106, 110, 112, 255), width=1)
    d.line((2, 1, 2, 14), fill=GILT, width=1)
    d.polygon([(12, 15), (15, 15), (15, 12)], fill=BLANK)
    d.line((12, 15, 15, 12), fill=INK, width=1)
    img.save(path / 'naming_paper.png')
    print('naming_paper.png')


def naming_gilt(path: Path):
    img = Image.new('RGBA', (16, 16), GILT)
    d = ImageDraw.Draw(img)
    noisy_fill(d, GILT, 13)
    d.line((0, 0, 15, 15), fill=(101, 84, 52, 255), width=1)
    d.line((15, 0, 0, 15), fill=(177, 153, 98, 255), width=1)
    d.rectangle((0, 0, 15, 15), outline=INK)
    img.save(path / 'naming_gilt.png')
    print('naming_gilt.png')


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        '--output-root',
        type=Path,
        default=ASSET_ROOT,
        help='assets/understory相当の出力root。検証時は一時directoryを渡す',
    )
    args = parser.parse_args()
    texture_dir = args.output_root / 'textures/block'
    texture_dir.mkdir(parents=True, exist_ok=True)
    naming_gilt(texture_dir)
    naming_paper(texture_dir)
    naming_stand_side(texture_dir)
    naming_stand_top(texture_dir)


if __name__ == '__main__':
    main()
