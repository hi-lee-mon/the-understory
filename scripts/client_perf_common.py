#!/usr/bin/env python3
"""client performance CSVの共通reader。

F8 samplerのframe CSVと、GPU memory watcherのCSVを読む。
測定値の意味付けや合否判断は行わず、集計可能な値だけを返す。
"""
import csv
from statistics import mean


def analyze_frame_csv(path, skip_head_ms=0):
    rows = []
    with open(path, encoding="utf-8", newline="") as handle:
        for row in csv.DictReader(handle):
            rows.append(row)
    if not rows:
        raise ValueError(f"frame CSVに行がありません: {path}")
    required = {"wall_ms", "frame_nanos", "fps", "entities"}
    missing = required - set(rows[0])
    if missing:
        raise ValueError(f"frame CSVの列が不足しています: {path}: {sorted(missing)}")

    start_wall = int(rows[0]["wall_ms"])
    frames = []
    fps_values = []
    entities = []
    used_rows = 0
    for row in rows:
        elapsed = int(row["wall_ms"]) - start_wall
        if elapsed < skip_head_ms:
            continue
        used_rows += 1
        nanos = int(row["frame_nanos"])
        if nanos > 0:
            frames.append(nanos / 1_000_000.0)
        fps_values.append(int(row["fps"]))
        entities.append(int(row["entities"]))
    if not frames:
        raise ValueError(f"有効なframe行がありません: {path}")

    frames_sorted = sorted(frames)
    p95 = frames_sorted[min(len(frames_sorted) - 1, int(len(frames_sorted) * 0.95))]
    p99 = frames_sorted[min(len(frames_sorted) - 1, int(len(frames_sorted) * 0.99))]
    seconds = (int(rows[-1]["wall_ms"]) - start_wall) / 1000.0
    return {
        "frames": len(frames),
        "rows": used_rows,
        "seconds": seconds,
        "frame_mean_ms": mean(frames),
        "frame_p95_ms": p95,
        "frame_p99_ms": p99,
        "frame_max_ms": max(frames),
        "fps_mean": mean(fps_values),
        "fps_min": min(fps_values),
        "fps_max": max(fps_values),
        "entities_max": max(entities),
    }


def analyze_gpu_csv(path):
    rows = []
    with open(path, encoding="utf-8", newline="") as handle:
        for row in csv.DictReader(handle):
            rows.append(row)
    if not rows:
        raise ValueError(f"GPU CSVに行がありません: {path}")
    required = {"wall_ms", "local_usage_bytes", "dedicated_usage_bytes"}
    missing = required - set(rows[0])
    if missing:
        raise ValueError(f"GPU CSVの列が不足しています: {path}: {sorted(missing)}")
    local = [int(row["local_usage_bytes"]) for row in rows]
    dedicated = [int(row["dedicated_usage_bytes"]) for row in rows]
    mib = 1024.0 * 1024.0
    return {
        "rows": len(rows),
        "local_max_mib": max(local) / mib,
        "local_mean_mib": mean(local) / mib,
        "dedicated_max_mib": max(dedicated) / mib,
    }


def format_float(value, digits=1):
    if value is None:
        return ""
    return f"{value:.{digits}f}"
