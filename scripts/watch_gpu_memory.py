#!/usr/bin/env python3
"""GPU memory補助sampler。

使い方:
  python3 scripts/watch_gpu_memory.py --pid <java_pid> --out work/shader_matrix/runs/<name>_gpu.csv [--interval-ms 1000] [--duration-sec 40]
  python3 scripts/watch_gpu_memory.py selftest

Windowsでは `GPU Process Memory` 性能カウンターの `Local Usage`/`Dedicated Usage` を対象PID単位で読む。
Linuxでは `nvidia-smi --query-compute-apps` を試す。取れない環境では明確に失敗し、値を推測しない。
"""
import csv
import json
import os
import shutil
import subprocess
import sys
import time
from pathlib import Path


def parse_windows_counter_json(text, pid):
    try:
        data = json.loads(text.strip() or "[]")
    except json.JSONDecodeError as exc:
        raise ValueError(f"PowerShell JSONを読めません: {exc}") from exc
    rows = data if isinstance(data, list) else [data]
    local = 0
    dedicated = 0
    matched = False
    prefix = f"pid_{pid}_"
    for row in rows:
        instance = str(row.get("InstanceName", ""))
        path = str(row.get("Path", "")).lower()
        if not instance.startswith(prefix):
            continue
        matched = True
        value = int(float(row.get("CookedValue", 0)))
        if "local usage" in path:
            local += value
        elif "dedicated usage" in path:
            dedicated += value
    if not matched:
        raise ValueError(f"GPU Process Memoryにpid {pid}の行がありません")
    return local, dedicated


def windows_powershell_command(pid):
    return (
        "$samples = Get-Counter -Counter '\\GPU Process Memory(*)\\Local Usage','\\GPU Process Memory(*)\\Dedicated Usage' "
        "-MaxSamples 1 -ErrorAction Stop; "
        f"$rows = @($samples.CounterSamples | Where-Object {{ $_.InstanceName -like 'pid_{pid}_*' }} "
        "| Select-Object Path,InstanceName,CookedValue); "
        "$rows | ConvertTo-Json -Compress"
    )


def windows_sample(pid):
    shell = shutil.which("pwsh") or shutil.which("powershell")
    if shell is None:
        raise RuntimeError("PowerShellが見つかりません")
    output = subprocess.check_output(
        [shell, "-NoProfile", "-Command", windows_powershell_command(pid)],
        text=True, stderr=subprocess.STDOUT,
    )
    return parse_windows_counter_json(output, pid), "windows-performance-counter"


def parse_nvidia_smi_csv(text, pid):
    used_mib = 0
    matched = False
    for line in text.splitlines():
        parts = [part.strip() for part in line.split(",")]
        if len(parts) < 2:
            continue
        try:
            row_pid = int(parts[0])
        except ValueError:
            continue
        if row_pid == pid:
            matched = True
            if parts[1].isdigit():
                used_mib += int(parts[1])
    if not matched:
        raise ValueError(f"nvidia-smiにpid {pid}の行がありません")
    if used_mib == 0:
        raise ValueError(f"nvidia-smiでpid {pid}のVRAM数値を読めません（[N/A]の可能性）")
    bytes_used = used_mib * 1024 * 1024
    return bytes_used, bytes_used


def linux_sample(pid):
    smi = shutil.which("nvidia-smi")
    if smi is None:
        raise RuntimeError("nvidia-smiが見つかりません。AMD/Intel/MacはOS付属工具での手動記録にしてください")
    output = subprocess.check_output(
        [smi, "--query-compute-apps=pid,used_memory", "--format=csv,noheader,nounits"],
        text=True, stderr=subprocess.STDOUT,
    )
    return parse_nvidia_smi_csv(output, pid), "nvidia-smi"


def sample(pid):
    if os.name == "nt":
        return windows_sample(pid)
    if sys.platform.startswith("linux"):
        return linux_sample(pid)
    raise RuntimeError("このOSの自動VRAM取得は未対応です。Activity Monitor等で手動記録してください")


def write_csv(path, pid, interval_ms, duration_sec):
    rows = max(1, round(duration_sec * 1000 / interval_ms))
    path.parent.mkdir(parents=True, exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="") as handle:
        writer = csv.writer(handle, lineterminator="\n")
        writer.writerow(["wall_ms", "local_usage_bytes", "dedicated_usage_bytes", "source"])
        for _ in range(rows):
            (local, dedicated), source = sample(pid)
            writer.writerow([int(time.time() * 1000), local, dedicated, source])
            handle.flush()
            time.sleep(interval_ms / 1000.0)


def selftest():
    sample_json = json.dumps([
        {"Path": r"\\pc\gpu process memory(pid_123_luid_0)\local usage", "InstanceName": "pid_123_luid_0", "CookedValue": 104857600},
        {"Path": r"\\pc\gpu process memory(pid_123_luid_0)\dedicated usage", "InstanceName": "pid_123_luid_0", "CookedValue": 134217728},
        {"Path": r"\\pc\gpu process memory(pid_999_luid_0)\local usage", "InstanceName": "pid_999_luid_0", "CookedValue": 1},
    ])
    local, dedicated = parse_windows_counter_json(sample_json, 123)
    if local != 104857600 or dedicated != 134217728:
        raise AssertionError((local, dedicated))
    nvidia = "123, 200\n999, 300\n"
    local, dedicated = parse_nvidia_smi_csv(nvidia, 123)
    if local != 200 * 1024 * 1024 or dedicated != local:
        raise AssertionError((local, dedicated))
    try:
        parse_windows_counter_json(sample_json, 555)
    except ValueError:
        pass
    else:
        raise AssertionError("missing pid should fail")
    print("gpu memory watcher selftest passed: Windows counter JSON and nvidia-smi parsing are verified")
    return 0


def main():
    args = sys.argv[1:]
    if args == ["selftest"]:
        return selftest()
    pid = None
    out = None
    interval_ms = 1000
    duration_sec = 40
    index = 0
    while index < len(args):
        if args[index] == "--pid":
            pid = int(args[index + 1])
            index += 2
        elif args[index] == "--out":
            out = Path(args[index + 1])
            index += 2
        elif args[index] == "--interval-ms":
            interval_ms = int(args[index + 1])
            index += 2
        elif args[index] == "--duration-sec":
            duration_sec = float(args[index + 1])
            index += 2
        else:
            print(f"unknown argument: {args[index]}", file=sys.stderr)
            return 2
    if pid is None or out is None:
        print(__doc__)
        return 2
    try:
        write_csv(out, pid, interval_ms, duration_sec)
    except Exception as exc:
        print(f"GPU memory取得に失敗しました: {exc}", file=sys.stderr)
        print("VRAM欄は推測で埋めず、手順書の手動fallbackを使ってください", file=sys.stderr)
        return 1
    print(f"GPU memory CSVを書きました: {out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
