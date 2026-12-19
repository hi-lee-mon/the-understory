#!/usr/bin/env python3
"""C2-08: affinity配達物を指す縁の羅針盤の32方向assetをdeterministic生成する。"""
from __future__ import annotations

import argparse
import json
import math
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
ASSET_ROOT = ROOT / "mod/src/main/resources/assets/understory"
SOURCE_EDGE_COMPASS_MODEL = ROOT / "work/assets/generator_inputs/models/item/edge_compass.json"
TARGET_TYPE_AFFINITY = 3.0
SCALE = 4
SIZE = 16 * SCALE
CENTER = SIZE / 2.0


def rotate_point(center: float, dx: float, dy: float) -> tuple[float, float]:
    return center + dx, center + dy


def direction(index: int) -> tuple[float, float]:
    # vanilla compass frameの並びに合わせる: 00=南/下、08=西/左、16=北/上、24=東/右。
    theta = index / 32.0 * math.tau
    return -math.sin(theta), math.cos(theta)


def polygon_centered(points: list[tuple[float, float]]) -> list[tuple[float, float]]:
    return [(CENTER + x, CENTER + y) for x, y in points]


def draw_compass(index: int) -> Image.Image:
    image = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)

    # 港の金属を連想させる暗い外枠と、夜の紙色の内面。vanilla textureは複製しない。
    draw.ellipse((3, 3, SIZE - 4, SIZE - 4), fill=(63, 45, 32, 255), outline=(25, 19, 15, 255), width=2 * SCALE)
    draw.ellipse((8, 8, SIZE - 9, SIZE - 9), fill=(22, 32, 42, 255), outline=(102, 77, 48, 255), width=SCALE)
    draw.arc((5, 5, SIZE - 6, SIZE - 6), 205, 320, fill=(139, 103, 57, 190), width=SCALE)
    draw.arc((6, 6, SIZE - 7, SIZE - 7), 25, 140, fill=(20, 15, 12, 180), width=SCALE)

    # 四方位の小さな刻み。数字や文字は入れず、道具らしい記号だけに留める。
    for angle in (0.0, math.pi / 2.0, math.pi, math.pi * 1.5):
        x = math.cos(angle)
        y = math.sin(angle)
        x1, y1 = rotate_point(CENTER, x * 22.0, y * 22.0)
        x2, y2 = rotate_point(CENTER, x * 26.0, y * 26.0)
        draw.line((x1, y1, x2, y2), fill=(177, 142, 88, 210), width=SCALE)

    dx, dy = direction(index)
    px, py = -dy, dx

    # 届いた手紙を連想させる金色の凧形針。通常compassの赤い菱形針とも、
    # recovery compassの青緑の細い針とも色と形の両方で分ける。
    front = polygon_centered([
        (dx * 23.0, dy * 23.0),
        (-dx * 2.0 + px * 5.5, -dy * 2.0 + py * 5.5),
        (-dx * 5.5, -dy * 5.5),
        (-dx * 2.0 - px * 5.5, -dy * 2.0 - py * 5.5),
    ])
    draw.polygon(front, fill=(219, 157, 52, 255), outline=(43, 28, 17, 255))

    tail = polygon_centered([
        (-dx * 15.0, -dy * 15.0),
        (-dx * 1.0 + px * 3.5, -dy * 1.0 + py * 3.5),
        (-dx * 5.0, -dy * 5.0),
        (-dx * 1.0 - px * 3.5, -dy * 1.0 - py * 3.5),
    ])
    draw.polygon(tail, fill=(225, 211, 176, 255), outline=(43, 28, 17, 255))

    highlight_start = rotate_point(CENTER, dx * 4.0 + px * 1.2, dy * 4.0 + py * 1.2)
    highlight_end = rotate_point(CENTER, dx * 18.0, dy * 18.0)
    draw.line((*highlight_start, *highlight_end), fill=(255, 224, 128, 210), width=SCALE)

    radius = 3.0 * SCALE / 2.0
    draw.ellipse((CENTER - radius, CENTER - radius, CENTER + radius, CENTER + radius),
                 fill=(112, 76, 38, 255), outline=(28, 20, 15, 255), width=SCALE)

    return image.resize((16, 16), Image.Resampling.LANCZOS)


def write_models_and_textures(texture_dir: Path, model_dir: Path) -> None:
    texture_dir.mkdir(parents=True, exist_ok=True)
    model_dir.mkdir(parents=True, exist_ok=True)
    for index in range(32):
        name = f"affinity_compass_{index:02d}"
        draw_compass(index).save(texture_dir / f"{name}.png")
        model = {
            "parent": "minecraft:item/generated",
            "textures": {"layer0": f"understory:item/{name}"},
        }
        (model_dir / f"{name}.json").write_text(json.dumps(model, indent=2, ensure_ascii=False) + "\n")

    base = {
        "parent": "minecraft:item/generated",
        "textures": {"layer0": "understory:item/affinity_compass_16"},
    }
    (model_dir / "affinity_compass.json").write_text(json.dumps(base, indent=2, ensure_ascii=False) + "\n")


def affinity_model_for_threshold(angle: float) -> str:
    if angle in (0.0, 0.984375):
        return "understory:item/affinity_compass"
    steps = math.ceil(angle / 0.03125)
    # angle .015625は半stepでframe17、.484375からはframe00へ戻るvanilla compass表と同じ並び。
    frame = (16 + steps) % 32
    return f"understory:item/affinity_compass_{frame:02d}"


def update_edge_compass_overrides(model_dir: Path) -> None:
    data = json.loads(SOURCE_EDGE_COMPASS_MODEL.read_text())
    overrides = [
        row for row in data["overrides"]
        if row.get("predicate", {}).get("understory:target_type") != TARGET_TYPE_AFFINITY
    ]
    angles = [0.0]
    angles.extend((i * 2 + 1) * 0.015625 for i in range(0, 32))
    for angle in angles:
        overrides.append({
            "predicate": {
                "angle": angle,
                "understory:target_type": TARGET_TYPE_AFFINITY,
            },
            "model": affinity_model_for_threshold(angle),
        })
    data["overrides"] = overrides
    model_dir.mkdir(parents=True, exist_ok=True)
    (model_dir / "edge_compass.json").write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--output-root",
        type=Path,
        default=ASSET_ROOT,
        help="assets/understory相当の出力root。検証時は一時directoryを渡す",
    )
    args = parser.parse_args()
    texture_dir = args.output_root / "textures/item"
    model_dir = args.output_root / "models/item"
    write_models_and_textures(texture_dir, model_dir)
    update_edge_compass_overrides(model_dir)


if __name__ == "__main__":
    main()
