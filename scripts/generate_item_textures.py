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


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        '--output-root',
        type=Path,
        default=ASSET_ROOT,
        help='assets/understory相当の出力root。検証時は一時directoryを渡す',
    )
    args = parser.parse_args()
    scratched_record(args.output_root / 'textures/item')


if __name__ == '__main__':
    main()
