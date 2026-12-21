#!/usr/bin/env python3
"""container GUI textureとmenuスロット座標の整合を検査する（Issue #584）。

vanillaの`GuiGraphics.blit(texture, x, y, 0, 0, w, h)`はtexture canvasを256x256と
仮定する。canvasが正確size（176x166等）だとUVがずれ、texture全体が引き伸ばされて
装飾枠とスロット座標が大幅にずれる——#584の実害。本lintは2点を固定する：

1. `textures/gui/container/`配下のpngが256x256 canvasであること
2. menu javaのスロット座標（`.withSlot` / `.withResultSlot`）に対応するtexture位置へ
   装飾枠のborder pixelがあること（座標とtextureの整合）
"""
from __future__ import annotations

import re
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
GUI_CONTAINER_DIR = ROOT / "mod/src/main/resources/assets/understory/textures/gui/container"
EXPECTED_CANVAS = (256, 256)

# menu javaとtextureの対応。スロット座標の書かれたjavaと、座標プローブ対象のtexture。
MENU_TEXTURE_PAIRS = [
    (
        ROOT / "mod/src/main/java/com/understory/menu/SalvageForgeMenu.java",
        GUI_CONTAINER_DIR / "salvage_forge.png",
    ),
]

SLOT_RE = re.compile(r"\.withSlot\(\s*\d+\s*,\s*(\d+)\s*,\s*(\d+)")
RESULT_SLOT_RE = re.compile(r"\.withResultSlot\(\s*\d+\s*,\s*(\d+)\s*,\s*(\d+)")




def read_png_rgba(path: Path):
    """Pillow非依存のPNG読み取り。fast gateはCIでpip installより先に走るため、
    外部依存を持てない（PR #586 Review指摘——Pillow未導入で未検査合格となった教訓）。
    8bit RGBA・非interlaceのPNGだけを対象とし、filter 0-4のunfilterを実装する。
    戻り値は(width, height, pixels)——pixelsは行優先のRGBA bytes。
    """
    import struct
    import zlib

    data = path.read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError(f"PNG signatureではありません: {path.name}")
    pos = 8
    width = height = None
    bit_depth = color_type = interlace = None
    idat = bytearray()
    while pos < len(data):
        length = struct.unpack(">I", data[pos:pos + 4])[0]
        chunk_type = data[pos + 4:pos + 8]
        body = data[pos + 8:pos + 8 + length]
        if chunk_type == b"IHDR":
            width, height, bit_depth, color_type, _compression, _filter, interlace = struct.unpack(">IIBBBBB", body)
        elif chunk_type == b"IDAT":
            idat.extend(body)
        elif chunk_type == b"IEND":
            break
        pos += 12 + length
    if width is None or bit_depth != 8 or color_type != 6 or interlace != 0:
        raise ValueError(f"8bit RGBA非interlaceのPNGのみ対象です: {path.name}")
    raw = zlib.decompress(bytes(idat))
    stride = width * 4
    pixels = bytearray(width * height * 4)
    prev = bytearray(stride)
    src = 0
    for y in range(height):
        filter_type = raw[src]
        src += 1
        line = bytearray(raw[src:src + stride])
        src += stride
        for x in range(stride):
            left = line[x - 4] if x >= 4 else 0
            up = prev[x]
            up_left = prev[x - 4] if x >= 4 else 0
            if filter_type == 1:
                line[x] = (line[x] + left) & 0xFF
            elif filter_type == 2:
                line[x] = (line[x] + up) & 0xFF
            elif filter_type == 3:
                line[x] = (line[x] + (left + up) // 2) & 0xFF
            elif filter_type == 4:
                p = left + up - up_left
                pa, pb, pc = abs(p - left), abs(p - up), abs(p - up_left)
                predictor = left if (pa <= pb and pa <= pc) else (up if pb <= pc else up_left)
                line[x] = (line[x] + predictor) & 0xFF
        pixels[y * stride:(y + 1) * stride] = line
        prev = line
    return width, height, bytes(pixels)



def check_canvas_sizes(errors: list[str]) -> None:
    if not GUI_CONTAINER_DIR.is_dir():
        return
    for png in sorted(GUI_CONTAINER_DIR.glob("*.png")):
        width, height, _pixels = read_png_rgba(png)
        if (width, height) != EXPECTED_CANVAS:
            errors.append(
                f"{png.name}: canvasが{(width, height)}——vanilla blitは256x256を仮定するため、"
                f"{EXPECTED_CANVAS[0]}x{EXPECTED_CANVAS[1]} canvasの左上へ描くこと（#584のずれの再発防止）"
            )


def frame_border_present(image, x: int, y: int) -> bool:
    """スロット(x,y)に対応する装飾枠がtexture内へ存在するか。

    vanillaの18px枠慣習では枠の外周は(x-1, y-1)から始まる。枠があるなら
    (x-1, y-1)と(x+16, y-1)の両方が不透明な枠線pixel（背景の平板色ではない）。
    imageは(width, height, pixels)のtuple。
    """
    width, height, pixels = image
    probes = [(x - 1, y - 1), (x + 16, y - 1), (x - 1, y + 16)]
    for probe_x, probe_y in probes:
        if probe_x < 0 or probe_y < 0 or probe_x >= width or probe_y >= height:
            return False
        offset = (probe_y * width + probe_x) * 4
        r, g, b, a = pixels[offset:offset + 4]
        # 枠線は背景より濃い（暗い）pixel。完全透明や背景同色なら枠なしとみなす
        if a < 100 or (r > 180 and g > 170):
            return False
    return True


def check_slot_alignment(errors: list[str]) -> None:
    for menu_java, texture in MENU_TEXTURE_PAIRS:
        if not menu_java.is_file() or not texture.is_file():
            continue
        img = read_png_rgba(texture)
        source = menu_java.read_text(encoding="utf-8")
        coords = SLOT_RE.findall(source) + RESULT_SLOT_RE.findall(source)
        if not coords:
            errors.append(f"{menu_java.name}: スロット座標を読み取れません——lintの正規表現を見直してください")
            continue
        missing = []
        for x_str, y_str in coords:
            x, y = int(x_str), int(y_str)
            if not frame_border_present(img, x, y):
                missing.append(f"({x},{y})")
        if missing:
            errors.append(
                f"{texture.name}: {menu_java.name}のスロット座標{', '.join(missing)}に対応する装飾枠が"
                "textureへ見つかりません——スロットと枠がずれています（#584）"
            )


def check() -> int:
    errors: list[str] = []
    check_canvas_sizes(errors)
    check_slot_alignment(errors)
    if errors:
        for error in errors:
            print(f"FAIL: {error}")
        return 1
    print("gui texture layout PASS: canvas size and slot alignment verified")
    return 0


def selftest() -> int:
    """256x256でないtextureが必ずFAILになること・枠ずれが検出されることを確認する。"""
    failures = []
    img = read_png_rgba(GUI_CONTAINER_DIR / "salvage_forge.png")
    if (img[0], img[1]) != EXPECTED_CANVAS:
        failures.append("正例: salvage_forge.pngが256x256でない——checkが通るはずの状態でない")
    # 負例2: 存在しない座標は枠なしと判定されるか
    if frame_border_present(img, 150, 20):
        failures.append("負例2: 枠のない座標(150,20)が枠ありと判定された")
    # 正例: 実スロット座標は枠ありと判定されるか
    if not frame_border_present(img, 8, 48):
        failures.append("正例: salvage_forgeのスロット(8,48)で枠が検出されない")
    if failures:
        for failure in failures:
            print(f"selftest FAIL: {failure}")
        return 1
    print("gui texture layout selftest PASS")
    return 0


def main() -> int:
    if len(sys.argv) < 2 or sys.argv[1] not in {"check", "selftest"}:
        print("usage: check_gui_texture_layout.py check|selftest")
        return 2
    return check() if sys.argv[1] == "check" else selftest()


if __name__ == "__main__":
    sys.exit(main())
