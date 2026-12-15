#!/usr/bin/env python3
"""HG-0109d: ClientPerfSamplerのCSVを分析し、shader行列台帳へ転記できる統計を出す。

使い方: python3 scripts/analyze_perf_log.py <perf.csv> [--label <シナリオ名>]
出力: frame ms mean/p95/p99/max・fps mean/min・実体数 max・行数と測定秒数。
先頭2秒はshader切替や画面遷移の過渡を含みやすいため --skip-head-ms で落とせる。
"""
import csv
import sys
from statistics import mean


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    path = sys.argv[1]
    label = ""
    skip_head_ms = 0
    if "--label" in sys.argv:
        label = sys.argv[sys.argv.index("--label") + 1]
    if "--skip-head-ms" in sys.argv:
        skip_head_ms = int(sys.argv[sys.argv.index("--skip-head-ms") + 1])

    rows = []
    with open(path, encoding="utf-8") as handle:
        for row in csv.DictReader(handle):
            rows.append(row)
    if not rows:
        print("行なし")
        return 1

    start_wall = int(rows[0]["wall_ms"])
    frames = []
    fps_values = []
    entities = []
    for row in rows:
        elapsed = int(row["wall_ms"]) - start_wall
        if elapsed < skip_head_ms:
            continue
        nanos = int(row["frame_nanos"])
        if nanos > 0:
            frames.append(nanos / 1_000_000.0)
        fps_values.append(int(row["fps"]))
        entities.append(int(row["entities"]))

    if not frames:
        print("有効なframe行なし")
        return 1

    frames_sorted = sorted(frames)
    p95 = frames_sorted[min(len(frames_sorted) - 1, int(len(frames_sorted) * 0.95))]
    p99 = frames_sorted[min(len(frames_sorted) - 1, int(len(frames_sorted) * 0.99))]
    seconds = (int(rows[-1]["wall_ms"]) - start_wall) / 1000.0
    header = f"[{label}] " if label else ""
    print(f"{header}{len(frames)} frame / {seconds:.1f} s")
    print(f"frame ms: mean={mean(frames):.1f} p95={p95:.1f} p99={p99:.1f} max={max(frames):.1f}")
    print(f"fps: mean={mean(fps_values):.0f} min={min(fps_values)} max={max(fps_values)}")
    print(f"entities: max={max(entities)}")
    print()
    print("台帳転記用:")
    print(f"| {label or '(シナリオ)'} | {mean(fps_values):.0f} | {mean(frames):.1f} | {p95:.1f} | {max(frames):.1f} | {max(entities)} |")
    return 0


if __name__ == "__main__":
    sys.exit(main())
