#!/usr/bin/env python3
"""HG-0109d: 音のserver発火(se.server_fired)とclient到達echo(se.fired)をwall時刻で照合する。

measurement JSONLを読み、同じsound_idで最も近い時刻のペアを作り、到達遅延の統計を出す。
時刻はどちらもserver wall時計の行タイムスタンプ（se.firedはserver受信時刻）なので、
遅延には server→client の音到達 + client処理 + client→server のecho返信が含まれる。
つまりこの値は「音の体験到達までの往復相当の健全性指標」であって片道latencyではない——
大きく悪化したときに気づくための相対指標として使う。

使い方: python3 scripts/align_sound_events.py <measurement.jsonl> [--window-ms 2000]
"""
import json
import sys
from statistics import mean, median


def load_rows(path):
    rows = []
    with open(path, encoding="utf-8") as handle:
        for line in handle:
            line = line.strip()
            if not line:
                continue
            try:
                rows.append(json.loads(line))
            except json.JSONDecodeError:
                continue
    return rows


def row_time(row):
    ts = row.get("ts")
    if isinstance(ts, dict) and "wall_ms" in ts:
        return ts["wall_ms"]
    for key in ("wall_ms", "wall_time_ms", "wall", "time_ms", "timestamp_ms"):
        if key in row:
            return row[key]
    return None


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    path = sys.argv[1]
    window_ms = 2000
    if "--window-ms" in sys.argv:
        window_ms = int(sys.argv[sys.argv.index("--window-ms") + 1])

    rows = load_rows(path)
    fired_server = []
    fired_client = []
    for row in rows:
        event = row.get("event", "")
        t = row_time(row)
        if t is None:
            continue
        data = row.get("data", {})
        sound_id = data.get("sound_id", "")
        if event == "se.server_fired":
            fired_server.append((t, sound_id))
        elif event == "se.fired":
            fired_client.append((t, sound_id))

    print(f"se.server_fired: {len(fired_server)} rows / se.fired: {len(fired_client)} rows")

    used_client = set()
    latencies = []
    unmatched_server = 0
    for t_server, sound in sorted(fired_server):
        best = None
        best_delta = None
        for index, (t_client, csound) in enumerate(fired_client):
            if index in used_client or csound != sound:
                continue
            delta = t_client - t_server
            if 0 <= delta <= window_ms and (best_delta is None or delta < best_delta):
                best = index
                best_delta = delta
        if best is not None:
            used_client.add(best)
            latencies.append((sound, best_delta))
        else:
            unmatched_server += 1

    unmatched_client = len(fired_client) - len(used_client)
    print(f"paired: {len(latencies)} / unmatched server fire: {unmatched_server} / unmatched client echo: {unmatched_client}")

    if latencies:
        values = [delta for _sound, delta in latencies]
        values_sorted = sorted(values)
        p95 = values_sorted[min(len(values_sorted) - 1, int(len(values_sorted) * 0.95))]
        print(f"latency ms: mean={mean(values):.0f} median={median(values):.0f} p95={p95} max={max(values)}")
        by_sound = {}
        for sound, delta in latencies:
            by_sound.setdefault(sound, []).append(delta)
        print("per sound:")
        for sound, ds in sorted(by_sound.items()):
            print(f"  {sound}: n={len(ds)} mean={mean(ds):.0f} max={max(ds)}")
    else:
        print("照合可能なペアなし——server fireまたはclient echoが記録されていないか、windowが短すぎる")
    return 0


if __name__ == "__main__":
    sys.exit(main())
