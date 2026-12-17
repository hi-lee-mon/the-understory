#!/usr/bin/env python3
"""HG-0109d: ClientPerfSamplerのCSVを分析し、shader行列台帳へ転記できる統計を出す。

使い方: python3 scripts/analyze_perf_log.py <perf.csv> [--label <シナリオ名>]
出力: frame ms mean/p95/p99/max・fps mean/min・実体数 max・行数と測定秒数。
先頭2秒はshader切替や画面遷移の過渡を含みやすいため --skip-head-ms で落とせる。
"""
import sys
from client_perf_common import analyze_frame_csv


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

    try:
        stats = analyze_frame_csv(path, skip_head_ms=skip_head_ms)
    except ValueError as exc:
        print(exc)
        return 1
    header = f"[{label}] " if label else ""
    print(f"{header}{stats['frames']} frame / {stats['seconds']:.1f} s")
    print(f"frame ms: mean={stats['frame_mean_ms']:.1f} p95={stats['frame_p95_ms']:.1f} p99={stats['frame_p99_ms']:.1f} max={stats['frame_max_ms']:.1f}")
    print(f"fps: mean={stats['fps_mean']:.0f} min={stats['fps_min']} max={stats['fps_max']}")
    print(f"entities: max={stats['entities_max']}")
    print()
    print("台帳転記用:")
    print(f"| {label or '(シナリオ)'} | {stats['fps_mean']:.0f} | {stats['frame_mean_ms']:.1f} | {stats['frame_p95_ms']:.1f} | {stats['frame_max_ms']:.1f} | {stats['entities_max']} |")
    return 0


if __name__ == "__main__":
    sys.exit(main())
