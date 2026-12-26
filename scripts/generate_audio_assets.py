#!/usr/bin/env python3
"""The Understory の自作音源を procedural synthesis で生成する。

外部サンプルは使わない。出力は deterministic で、再生成しても同じ音源系列になる。
"""
from __future__ import annotations

import argparse
import subprocess
import tempfile
from pathlib import Path

import numpy as np
from scipy.io import wavfile
from scipy import signal

from asset_ogg import normalize_ogg_file

ROOT = Path(__file__).resolve().parents[1]
ASSET_ROOT = ROOT / "mod/src/main/resources/assets/understory"
SR = 44100
MASTER = 0.72


def t(duration: float) -> np.ndarray:
    return np.arange(int(SR * duration)) / SR


def envelope(n: int, attack: float = 0.01, release: float = 0.08) -> np.ndarray:
    env = np.ones(n)
    a = max(1, int(SR * attack))
    r = max(1, int(SR * release))
    env[:a] *= np.linspace(0.0, 1.0, a)
    env[-r:] *= np.linspace(1.0, 0.0, r)
    return env


def norm(x: np.ndarray, peak: float = MASTER) -> np.ndarray:
    m = np.max(np.abs(x)) if x.size else 0.0
    return x if m == 0 else x / m * peak


def stereo(x: np.ndarray, spread: float = 0.006) -> np.ndarray:
    delay = int(SR * spread)
    left = x.copy()
    right = np.concatenate([np.zeros(delay), x[:-delay] if delay else x])
    if len(right) < len(x):
        right = np.pad(right, (0, len(x) - len(right)))
    return np.column_stack([left, right[: len(x)]])


def bp_noise(duration: float, low: float, high: float, rng: np.random.Generator, order: int = 3) -> np.ndarray:
    x = rng.standard_normal(int(SR * duration))
    sos = signal.butter(order, [low, high], btype="bandpass", fs=SR, output="sos")
    return signal.sosfilt(sos, x)


def lp_noise(duration: float, cutoff: float, rng: np.random.Generator, order: int = 4) -> np.ndarray:
    x = rng.standard_normal(int(SR * duration))
    sos = signal.butter(order, cutoff, btype="lowpass", fs=SR, output="sos")
    return signal.sosfilt(sos, x)


def hp_noise(duration: float, cutoff: float, rng: np.random.Generator, order: int = 3) -> np.ndarray:
    x = rng.standard_normal(int(SR * duration))
    sos = signal.butter(order, cutoff, btype="highpass", fs=SR, output="sos")
    return signal.sosfilt(sos, x)


def tone(freq: float, duration: float, shape: str = "sine", phase: float = 0.0) -> np.ndarray:
    tt = t(duration)
    arg = 2 * np.pi * freq * tt + phase
    if shape == "sine":
        return np.sin(arg)
    if shape == "triangle":
        return signal.sawtooth(arg, width=0.5)
    return signal.sawtooth(arg)


def bell(freq: float, duration: float, raspy: float = 0.22, rng: np.random.Generator | None = None) -> np.ndarray:
    rng = rng or np.random.default_rng(4)
    tt = t(duration)
    x = np.zeros_like(tt)
    for partial, amp, decay in [(1.0, 1.0, 1.8), (2.01, 0.45, 1.1), (2.94, 0.28, 0.8), (4.17, 0.14, 0.55)]:
        detune = 1.0 + rng.normal(0.0, 0.0015)
        x += amp * np.sin(2 * np.pi * freq * partial * detune * tt) * np.exp(-tt / decay)
    x += raspy * bp_noise(duration, 700, 2600, rng) * np.exp(-tt / 0.25)
    return norm(x * envelope(len(x), 0.004, min(0.8, duration * 0.25)), 0.62)


def pluck(freq: float, duration: float = 1.6, brightness: float = 0.45) -> np.ndarray:
    tt = t(duration)
    x = np.sin(2 * np.pi * freq * tt) * np.exp(-tt / 0.75)
    x += brightness * np.sin(2 * np.pi * freq * 2.0 * tt + 0.3) * np.exp(-tt / 0.42)
    x += 0.12 * np.sin(2 * np.pi * freq * 3.01 * tt) * np.exp(-tt / 0.25)
    return x


def paper_swish(duration: float, rng: np.random.Generator, low: int = 800, high: int = 6800, roughness: float = 0.45) -> np.ndarray:
    x = bp_noise(duration, low, high, rng)
    tt = t(duration)
    am = 0.55 + roughness * np.sin(2 * np.pi * (5.0 + rng.uniform(0, 3)) * tt + rng.uniform(0, 6.28))
    crackle = hp_noise(duration, 4200, rng) * rng.uniform(0.04, 0.1)
    return norm((x * am + crackle) * envelope(len(x), 0.01, 0.05), 0.56)


def wood_creak(duration: float, rng: np.random.Generator, base: float = 92.0, amount: float = 0.65) -> np.ndarray:
    tt = t(duration)
    freq = base * (1.0 - amount * tt / max(duration, 0.01))
    phase = 2 * np.pi * np.cumsum(freq) / SR
    x = np.sin(phase) + 0.35 * np.sin(2 * phase + 0.4)
    x += 0.12 * bp_noise(duration, 160, 900, rng)
    x *= 0.5 + 0.5 * np.sin(2 * np.pi * (3.0 + rng.uniform(0, 2)) * tt)
    return norm(x * envelope(len(x), 0.025, 0.12), 0.58)


def thump(duration: float, rng: np.random.Generator, freq: float = 82.0, paper: float = 0.0) -> np.ndarray:
    tt = t(duration)
    x = np.sin(2 * np.pi * freq * tt) * np.exp(-tt / 0.18)
    x += 0.3 * bp_noise(duration, 120, 850, rng) * np.exp(-tt / 0.08)
    if paper:
        x += paper * paper_swish(duration, rng, 1200, 6500, 0.2) * np.exp(-tt / 0.4)
    return norm(x * envelope(len(x), 0.002, 0.08), 0.62)


def reverse_swell(duration: float, rng: np.random.Generator, bright: bool = False) -> np.ndarray:
    x = lp_noise(duration, 900 if not bright else 1800, rng)
    tt = t(duration)
    swell = (tt / duration) ** 2.2
    tone_part = np.sin(2 * np.pi * (150 + 210 * tt / duration) * tt) * 0.18
    return norm((x * 0.32 + tone_part) * swell * envelope(len(x), 0.02, 0.16), 0.62)


def wood_clap(rng, freq=1050.0, decay=0.07):
    # 拍子木の一打——硬質な木の打撃。アタックの窄まったnoiseと短い共振だけを残す。
    dur = 0.3
    tt = t(dur)
    burst = bp_noise(dur, 1600, 4300, rng, order=2) * np.exp(-tt / 0.018) * 0.42
    body = np.sin(2 * np.pi * freq * tt) * np.exp(-tt / decay) * 0.5
    body += np.sin(2 * np.pi * freq * 2.76 * tt) * np.exp(-tt / (decay * 0.55)) * 0.16
    return burst + body


def moon_cue_open(rng):
    # 01開幕の知らせ——月の静寂を割る一拍と、澄んだ高い尾（月齢SE音色）。
    dur = 2.1
    out = np.zeros(int(SR * dur))
    hit = wood_clap(rng, 990, 0.09)
    i = int(0.22 * SR)
    out[i : i + len(hit)] += hit[: len(out) - i]
    tail = bell(1046, 1.7, 0.04, rng) * 0.20
    j = int(0.4 * SR)
    out[j : j + len(tail)] += tail[: len(out) - j]
    return out * envelope(len(out), 0.004, 0.55)


def moon_cue_pose(rng):
    # 01見得の一打——満月窓の開きを刺す鋭い拍。高い泛音を短く残す。
    dur = 1.1
    out = np.zeros(int(SR * dur))
    hit = wood_clap(rng, 1240, 0.05)
    out[: len(hit)] += hit
    shimmer = bell(1568, 0.85, 0.02, rng) * 0.10
    out[: len(shimmer)] += shimmer[: len(out)]
    return out * envelope(len(out), 0.003, 0.3)


def wave_cue_open(rng):
    # 02開幕の知らせ——帆が一気に張る布音と低い波のうねり（波/帆音色）。
    dur = 1.9
    tt = t(dur)
    cloth = bp_noise(dur, 380, 3200, rng, order=3) * np.exp(-((tt - 0.28) / 0.13) ** 2) * 0.4
    snap = hp_noise(0.14, 2300, rng) * envelope(int(0.14 * SR), 0.004, 0.06) * 0.22
    swell = lp_noise(dur, 200, rng) * (0.35 + 0.65 * np.sin(np.pi * tt / dur) ** 2) * 0.16
    out = cloth + swell + wood_creak(dur, rng, 96, 0.4) * 0.14
    i = int(0.3 * SR)
    out[i : i + len(snap)] += snap[: len(out) - i]
    return out * envelope(len(out), 0.01, 0.45)


def wave_cue_bridge(rng):
    # 02幕間のツナギ——波に乗った船材の連打が次第に詰まり、貨物室の開放を繋ぐ。
    dur = 3.8
    out = lp_noise(dur, 170, rng) * 0.10
    for idx, center in enumerate([0.25, 0.8, 1.32, 1.8, 2.22, 2.6, 2.94]):
        creak = wood_creak(0.5, rng, 150 + idx * 24, 0.55) * (0.16 + idx * 0.02)
        i = int(center * SR)
        out[i : i + len(creak)] += creak[: len(out) - i]
    snap = hp_noise(0.2, 2000, rng) * envelope(int(0.2 * SR), 0.004, 0.1) * 0.2
    i = int(3.3 * SR)
    out[i : i + len(snap)] += snap[: len(out) - i]
    return out * envelope(len(out), 0.01, 0.4)


def wave_cue_pose(rng):
    # 02見得の一打——郵袋投擲の予備動作を刺す帆の裂け音。低い重量の尾を引く。
    dur = 1.0
    tt = t(dur)
    crack = bp_noise(dur, 900, 4600, rng, order=2) * np.exp(-tt / 0.06) * 0.42
    weight = np.sin(2 * np.pi * 74 * tt) * np.exp(-tt / 0.3) * 0.2
    return (crack + weight) * envelope(len(crack), 0.002, 0.24)



def loopify(x: np.ndarray, fade: float = 0.05) -> np.ndarray:
    """loop境界のclick除去——末尾と先頭の間だけ50msの微crossfadeを掛ける。
    音符はmodulo配置で境界をまたいで自然に続くため大掛かりなcrossfadeは不要で、
    noise床のDC跳びだけを丸める。reading BGMは書物を開いている間鳴り続けるため、
    boss loopのようなenvelopeの端絞り（境界ごとの音量dip）は掛けない。"""
    n = int(SR * fade)
    if len(x) <= 2 * n:
        return x
    w = np.linspace(0.0, 1.0, n)
    tail = x[-n:].copy()
    x[-n:] = tail * (1.0 - w) + x[:n] * w
    return x


def reading_loop_base(rng, dur=32.0):
    """reading loop共通の静かな部屋の床——薄いlp noiseをごく小さく。"""
    return lp_noise(dur, 150, rng) * 0.008


def reading_ehon(rng):
    # 絵本の子守歌——オルゴールのような澄んだ高音がゆっくり応答する。32秒（640tick）。
    dur = 32.0
    x = reading_loop_base(rng, dur)
    scale = [523.25, 587.33, 659.25, 783.99, 880.0, 1046.5]
    seq = [0, 2, 4, 2, 3, 5, 4, 2, 0, 2, 3, 1]
    for idx, step in enumerate(seq * 2):
        start = 1.0 + idx * 1.28
        f = scale[step % len(scale)]
        # オルゴール——減衰の速い純粋な倍音少なめの音
        note_len = 1.9
        local = t(note_len)
        note = (np.sin(2 * np.pi * f * local) + 0.25 * np.sin(2 * np.pi * f * 2.0 * local)) \
            * np.exp(-local / 0.55) * 0.035
        i = int((start % dur) * SR)
        for k in range(len(note)):
            x[(i + k) % len(x)] += note[k]
    return loopify(x) * 1.0


def reading_shokan(rng):
    # 書簡の朗読BGM——温かい琴型のpluckが間を持って並ぶ。32秒。
    dur = 32.0
    x = reading_loop_base(rng, dur)
    scale = [261.63, 293.66, 329.63, 392.0, 440.0]
    seq = [0, 2, 1, 3, 2, 4, 3, 2]
    for idx, step in enumerate(seq * 2):
        start = 0.8 + idx * 1.9
        note = pluck(scale[step % len(scale)], 2.4, 0.3) * 0.028
        i = int((start % dur) * SR)
        for k in range(len(note)):
            x[(i + k) % len(x)] += note[k]
    return loopify(x) * 1.0


def reading_gikyoku(rng):
    # 演目の囃子——拍子木型の木の音が型を刻み、間に笛めいた高い音が入る。32秒。
    dur = 32.0
    x = reading_loop_base(rng, dur)
    # 拍子——4秒の型を8回。「タン……タンタン……タン」のような間のある打ち方
    for rep in range(8):
        base_t = rep * 4.0
        for offset, f in [(0.0, 900.0), (2.2, 900.0), (2.55, 1100.0)]:
            clap = wood_clap(rng, f, 0.09) * 0.05
            i = int(((base_t + offset) % dur) * SR)
            for k in range(len(clap)):
                x[(i + k) % len(x)] += clap[k]
    # 笛めいた音——長めの息のトーンが2回
    for start, f in [(5.0, 659.25), (21.0, 587.33)]:
        note_len = 3.4
        local = t(note_len)
        vibrato = 1.0 + 0.004 * np.sin(2 * np.pi * 5.0 * local)
        tone_ = np.sin(2 * np.pi * f * np.cumsum(vibrato) / SR) \
            * np.sin(np.pi * local / note_len) ** 1.2 * 0.022
        i = int((start % dur) * SR)
        for k in range(len(tone_)):
            x[(i + k) % len(x)] += tone_[k]
    return loopify(x) * 1.0


def reading_nisshi(rng):
    # 日誌・坑道の労働歌——低いpluckの反復リズムと、作業の咳払いのような中音。32秒。
    dur = 32.0
    x = reading_loop_base(rng, dur)
    # 労働の拍——2拍系の低い反復
    for bar in range(16):
        base_t = bar * 2.0
        for offset, f in [(0.0, 130.81), (1.0, 146.83)]:
            note = pluck(f, 0.9, 0.35) * 0.03
            i = int(((base_t + offset) % dur) * SR)
            for k in range(len(note)):
                x[(i + k) % len(x)] += note[k]
    # 歌のような中音のフレーズが2回——労働歌の気配
    scale = [196.0, 220.0, 261.63, 293.66]
    for phrase_start in [4.0, 18.0]:
        for idx, step in enumerate([0, 2, 3, 1, 2]):
            note = pluck(scale[step], 1.4, 0.4) * 0.02
            i = int(((phrase_start + idx * 0.85) % dur) * SR)
            for k in range(len(note)):
                x[(i + k) % len(x)] += note[k]
    return loopify(x) * 1.0


def reading_aria(rng):
    # 歌姫・詩系——glideする人声めいたsineの重なりと空気。32秒。
    dur = 32.0
    x = reading_loop_base(rng, dur)
    phrases = [(2.0, [440.0, 523.25, 587.33, 523.25]), (17.0, [392.0, 440.0, 523.25, 440.0])]
    for start, freqs in phrases:
        pos = start
        for f in freqs:
            note_len = 2.6
            local = t(note_len)
            vibrato = 1.0 + 0.006 * np.sin(2 * np.pi * 4.5 * local)
            voice = (np.sin(2 * np.pi * f * np.cumsum(vibrato) / SR)
                     + 0.3 * np.sin(2 * np.pi * f * 2.0 * np.cumsum(vibrato) / SR)) \
                * np.sin(np.pi * local / note_len) ** 1.4 * 0.02
            i = int((pos % dur) * SR)
            for k in range(len(voice)):
                x[(i + k) % len(x)] += voice[k]
            pos += 2.1
    # 空気——ごく薄いhp noise
    air = hp_noise(dur, 6000, rng) * 0.003
    x = x + air
    return loopify(x) * 1.0


def reading_sekkei(rng):
    # 静けさと紙音中心——薄い紙擦れ・部屋の静けさ・わずかな共鳴。音量と密度を大きく下げる。32秒。
    dur = 32.0
    x = lp_noise(dur, 120, rng) * 0.005
    # 紙擦れが数回——めくる・置くの気配
    for start in [3.0, 9.5, 16.0, 23.5, 28.5]:
        swish = paper_swish(0.5, rng) * 0.012
        i = int((start % dur) * SR)
        for k in range(len(swish)):
            x[(i + k) % len(x)] += swish[k]
    # わずかな共鳴——遠い部屋の響き
    for start, f in [(6.0, 220.0), (19.0, 174.61)]:
        note_len = 4.0
        local = t(note_len)
        reso = np.sin(2 * np.pi * f * local) * np.sin(np.pi * local / note_len) ** 2.0 * 0.006
        i = int((start % dur) * SR)
        for k in range(len(reso)):
            x[(i + k) % len(x)] += reso[k]
    return loopify(x) * 1.0


def write_ogg(out_dir: Path, rel: str, data: np.ndarray, sr: int = SR) -> None:
    data = np.asarray(data)
    if data.ndim == 1:
        data = data[:, None]
    data = norm(data, MASTER)
    pcm = np.clip(data, -1.0, 1.0)
    pcm = (pcm * 32767).astype(np.int16)
    path = out_dir / rel
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as tmp:
        wavfile.write(tmp.name, sr, pcm)
        wav_path = tmp.name
    try:
        subprocess.run(
            ["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-i", wav_path, "-c:a", "libvorbis", "-q:a", "4", str(path)],
            check=True,
        )
    finally:
        Path(wav_path).unlink(missing_ok=True)
    normalize_ogg_file(path)
    print(rel)


def mono_asset(fn, *args):
    return norm(fn(*args), MASTER)


def stereo_asset(fn, *args, spread: float = 0.004):
    x = norm(fn(*args), MASTER)
    return stereo(x, spread)


def page_turn(rng):
    a = paper_swish(0.18, rng, 900, 7600, 0.7)
    b = paper_swish(0.11, rng, 1400, 8200, 0.55) * 0.35
    out = a.copy()
    out[int(0.11 * SR) : int(0.11 * SR) + len(b)] += b[: max(0, len(out) - int(0.11 * SR))]
    return out


def page_open(rng):
    x = wood_creak(0.34, rng, 120, 0.25) * 0.55
    y = paper_swish(0.28, rng, 650, 5200, 0.3) * 0.5
    n = max(len(x), len(y))
    out = np.zeros(n)
    out[: len(x)] += x
    out[int(0.05 * SR) : int(0.05 * SR) + len(y)] += y[: max(0, n - int(0.05 * SR))]
    return out


def page_close(rng):
    x = thump(0.28, rng, 96, 0.35) * 0.7
    y = wood_creak(0.22, rng, 150, 0.35) * 0.3
    out = np.zeros(max(len(x), len(y)))
    out[: len(y)] += y
    out[int(0.08 * SR) : int(0.08 * SR) + len(x)] += x[: max(0, len(out) - int(0.08 * SR))]
    return out


def naming_write(rng):
    dur = 0.62
    tt = t(dur)
    x = np.zeros(int(SR * dur))
    # 名を記す短い筆致。鉛筆ほど硬くせず、乾いた筆が紙を走る擦れにする。
    for center, width, hi, gain in [(0.07, 0.045, 3600, 0.18), (0.19, 0.065, 3000, 0.22), (0.34, 0.055, 3900, 0.16), (0.47, 0.075, 2800, 0.19)]:
        stroke = bp_noise(dur, 700, hi, rng, order=2) * np.exp(-((tt - center) / width) ** 2) * gain
        stroke *= 0.65 + 0.35 * np.sin(2 * np.pi * rng.uniform(28, 42) * tt)
        x += stroke
    lift = hp_noise(0.08, 2600, rng) * envelope(int(0.08 * SR), 0.004, 0.045) * 0.035
    i = int(0.52 * SR)
    x[i : i + len(lift)] += lift[: len(x) - i]
    return x * envelope(len(x), 0.006, 0.11)


def page_bind(rng):
    dur = 1.0
    tt = t(dur)
    x = np.zeros(int(SR * dur))
    # 糸で頁を綴じる。爪弾きのような高域クリックは置かず、
    # 布/紙をゆっくり擦る低域ノイズと、最後に糸が締まる鈍い一打だけで作る。
    for center, width, gain in [(0.11, 0.13, 0.20), (0.36, 0.18, 0.28), (0.62, 0.13, 0.18)]:
        shape = np.clip(1.0 - np.abs(tt - center) / width, 0.0, 1.0) ** 2
        burst = lp_noise(dur, 620, rng, order=4) * shape * gain
        x += burst
    tension = np.sin(2 * np.pi * 132 * tt) * np.exp(-((tt - 0.73) / 0.16) ** 2) * 0.018
    x += tension
    knot = thump(0.30, rng, 58, 0.0) * 0.12
    i = int(0.76 * SR)
    x[i : i + len(knot)] += knot[: len(x) - i]
    sos = signal.butter(4, 950, btype="lowpass", fs=SR, output="sos")
    x = signal.sosfilt(sos, x)
    return x * envelope(len(x), 0.025, 0.24)


def notify_pickup(rng):
    low = bell(880, 0.9, 0.08, rng) * 0.45
    high = bell(1320, 0.65, 0.04, rng) * 0.2
    x = low.copy()
    x[: len(high)] += high
    return x


def invite_pop(rng):
    dur = 0.34
    tt = t(dur)
    freq = 280 + 260 * np.minimum(tt / 0.09, 1.0)
    phase = 2 * np.pi * np.cumsum(freq) / SR
    x = np.sin(phase) * np.exp(-tt / 0.12) * 0.42
    x += paper_swish(dur, rng, 1500, 7200, 0.25) * 0.22
    return x


def bin_insert(rng):
    x = thump(0.42, rng, 96, 0.4)
    creak = wood_creak(0.24, rng, 140, 0.3) * 0.22
    x[: len(creak)] += creak
    return x


def bin_lid(rng):
    return wood_creak(0.38, rng, 118, 0.48)


def bin_arrive(rng):
    x = thump(0.48, rng, 76, 0.55)
    ring = 0.2 * bell(430, 0.7, 0.16, rng)
    out = np.zeros(max(len(x), len(ring)))
    out[: len(x)] += x
    out[: len(ring)] += ring
    return out


def transit_close(rng):
    return page_close(rng)


def transit_break(rng):
    x = reverse_swell(2.7, rng, True) * 0.65
    tt = t(2.7)
    fall = np.sin(2 * np.pi * (310 - 190 * tt / 2.7) * tt) * np.exp(-tt / 1.1) * 0.18
    x += fall
    tail = lp_noise(2.7, 500, rng) * np.exp(-tt / 0.7) * 0.12
    return x + tail


def transit_land(rng):
    x = thump(0.65, rng, 62, 0.1) * 0.58
    splash = bp_noise(1.25, 450, 2800, rng) * np.exp(-t(1.25) / 0.48) * 0.28
    n = max(len(x), len(splash))
    out = np.zeros(n)
    out[: len(x)] += x
    out[: len(splash)] += splash
    return out


def transit_open(rng):
    return wood_creak(0.48, rng, 96, -0.22)


def curtain_fall(rng):
    dur = 2.0
    tt = t(dur)
    cloth = lp_noise(dur, 430, rng) * (0.3 + 0.7 * np.sin(np.pi * tt / dur) ** 2) * 0.55
    weight = np.sin(2 * np.pi * (72 - 18 * tt / dur) * tt) * np.exp(-tt / 1.2) * 0.25
    return cloth + weight


def bell_kyoukai(rng):
    return bell(392, 3.8, 0.3, rng)


def bell_great(rng):
    return bell(196, 6.8, 0.34, rng)


def bell_final(rng):
    x = bell(147, 7.5, 0.1, rng)
    # 第三領域の澄んだ尾。かすれを薄く、泛音を長く残す。
    tt = t(7.5)
    x += 0.08 * np.sin(2 * np.pi * 1176 * tt) * np.exp(-tt / 4.2)
    return x


def forge_final(rng):
    x = thump(0.9, rng, 58, 0.0)
    metallic = bell(620, 2.4, 0.2, rng) * 0.25
    n = max(len(x), len(metallic))
    out = np.zeros(n)
    out[: len(x)] += x
    out[: len(metallic)] += metallic
    return out


def songstress_attack(rng):
    dur = 1.35
    tt = t(dur)
    freq = 520 + 180 * np.sin(2 * np.pi * 1.7 * tt)
    phase = 2 * np.pi * np.cumsum(freq) / SR
    voice = np.sin(phase) * 0.48 + np.sin(phase * 2.01) * 0.14
    breath = bp_noise(dur, 700, 2800, rng) * 0.12
    return (voice + breath) * envelope(len(voice), 0.06, 0.45)


def silence_dome(rng):
    dur = 1.9
    tt = t(dur)
    x = lp_noise(dur, 1400, rng) * (1 - tt / dur) ** 2.8 * 0.45
    falling = np.sin(2 * np.pi * (460 - 280 * tt / dur) * tt) * (1 - tt / dur) ** 2 * 0.2
    return x + falling


def wave_bed(rng):
    dur = 22.0
    tt = t(dur)
    # 波は常時ドローンでなく、沖の低いうねりと寄せる白波を分ける。
    swell_shape = 0.35 + 0.65 * (0.5 + 0.5 * np.sin(2 * np.pi * tt / 5.7 - 0.8)) ** 2
    base = lp_noise(dur, 260, rng) * 0.11 * swell_shape
    surf = np.zeros_like(base)
    for center in [1.8, 6.4, 11.6, 16.5, 20.3]:
        width = 1.15 + rng.uniform(0, 0.55)
        envv = np.exp(-((tt - center) / width) ** 2)
        surf += bp_noise(dur, 620, 3400, rng) * envv * rng.uniform(0.26, 0.36)
    lap = np.zeros_like(base)
    for center in rng.uniform(1.0, 21.0, 12):
        width = rng.uniform(0.08, 0.18)
        lap += hp_noise(dur, 3600, rng) * np.exp(-((tt - center) / width) ** 2) * rng.uniform(0.025, 0.055)
    x = base + surf + lap
    # 端で急に切れないよう、再発火前提の擬似ループとして両端を長めにフェード。
    return x * envelope(len(x), 1.2, 1.7)


def forest_bed(rng):
    dur = 24.0
    tt = t(dur)
    # 夜の森は常時ドローンでなく、ほぼ静寂へ薄い風と散発的な葉擦れを置く。
    # 常時鳴る低音床は置かない。ガウス尾で隙間が埋まらないよう、葉擦れは有限長窓で切る。
    x = np.zeros(int(SR * dur))
    for center in rng.uniform(0.8, 23.2, 11):
        width = rng.uniform(0.35, 1.0)
        shape = np.clip(1.0 - np.abs(tt - center) / width, 0.0, 1.0) ** 2
        rustle = bp_noise(dur, 900, 3300, rng, order=2) * shape
        x += rustle * rng.uniform(0.025, 0.045)
    # 遠くで折れる小枝。音数を絞り、森の静けさを残す。
    for center, freq in [(5.4, 420), (17.8, 360)]:
        idx = (tt >= center) & (tt < center + 0.55)
        local = tt[idx] - center
        twig_noise = lp_noise(0.55, 900, rng)[: len(local)]
        x[idx] += (twig_noise * np.exp(-local / 0.08) * 0.035
                   + np.sin(2 * np.pi * freq * local) * np.exp(-local / 0.05) * 0.008)
    return x * envelope(len(x), 1.0, 1.8)


def beat_bed(rng):
    dur = 18.0
    x = lp_noise(dur, 240, rng) * 0.07
    for start in [0.4, 3.55, 6.7, 9.85, 13.1, 16.25]:
        hit = thump(0.55, rng, 72, 0.05) * 0.45
        i = int(start * SR)
        x[i : i + len(hit)] += hit[: len(x) - i]
    return x * envelope(len(x), 0.6, 1.0)


def forge_bed(rng):
    dur = 22.0
    x = lp_noise(dur, 180, rng) * 0.08
    for start in [1.0, 8.1, 15.2]:
        hit = forge_final(rng) * 0.38
        i = int(start * SR)
        x[i : i + len(hit)] += hit[: len(x) - i]
    return x * envelope(len(x), 0.8, 1.2)


def moonroot_open(rng):
    x = wood_creak(0.8, rng, 82, -0.35) * 0.8
    fibers = paper_swish(0.45, rng, 300, 2400, 0.8) * 0.18
    x[: len(fibers)] += fibers[: len(x)]
    return x


def moonroot_close(rng):
    x = wood_creak(0.65, rng, 96, 0.48) * 0.82
    hit = thump(0.32, rng, 72, 0.0) * 0.28
    x[: len(hit)] += hit
    return x


def moon_phase(rng):
    x = bell(1046, 1.5, 0.05, rng) * 0.32
    sweep = reverse_swell(1.2, rng, True) * 0.22
    n = max(len(x), len(sweep))
    out = np.zeros(n)
    out[: len(sweep)] += sweep
    out[int(0.2 * SR) : int(0.2 * SR) + len(x)] += x[: max(0, n - int(0.2 * SR))]
    return out


def nomi_talk(rng):
    dur = 0.78
    x = np.zeros(int(SR * dur))
    for start, f0, f1, length in [(0.02, 740, 910, 0.13), (0.20, 680, 540, 0.16), (0.43, 820, 760, 0.11), (0.58, 600, 720, 0.14)]:
        tt = t(length)
        freq = np.linspace(f0, f1, len(tt))
        phase = 2 * np.pi * np.cumsum(freq) / SR
        y = (np.sin(phase) + 0.2 * np.sin(2 * phase)) * envelope(len(tt), 0.015, 0.04) * 0.36
        i = int(start * SR)
        x[i : i + len(y)] += y
    x += bp_noise(dur, 900, 3400, rng) * 0.035
    return x


def beast_growl(rng):
    dur = 1.25
    tt = t(dur)
    freq = 74 + 12 * np.sin(2 * np.pi * 5.2 * tt)
    phase = 2 * np.pi * np.cumsum(freq) / SR
    x = signal.sawtooth(phase) * 0.42
    x += lp_noise(dur, 420, rng) * 0.28
    x *= 0.7 + 0.3 * np.sin(2 * np.pi * 8 * tt)
    return x * envelope(len(x), 0.06, 0.35)


def wolf_howl(rng):
    dur = 2.8
    tt = t(dur)
    freq = 310 + 260 * np.sin(np.pi * np.clip(tt / dur, 0, 1)) ** 1.2
    freq += 18 * np.sin(2 * np.pi * 5.1 * tt)
    phase = 2 * np.pi * np.cumsum(freq) / SR
    x = np.sin(phase) * 0.55 + np.sin(phase * 2.01) * 0.16
    x += lp_noise(dur, 650, rng) * 0.08
    moon_tail = bell(932, dur, 0.03, rng) * 0.08
    return x + moon_tail


def foreign_noise(rng):
    dur = 1.1
    x = bp_noise(dur, 300, 1900, rng)
    tt = t(dur)
    x *= 0.35 + 0.65 * (np.sin(2 * np.pi * 13 * tt) > 0)
    x += reverse_swell(dur, rng, True) * 0.16
    return x


def foreign_echo(rng):
    base = pluck(392, 2.0) + pluck(466.16, 2.0) * 0.4
    # かすれた昔の音。短い反復を遅れて重ねる。
    x = base.copy()
    for delay, amp in [(0.28, 0.35), (0.58, 0.18)]:
        i = int(delay * SR)
        if i < len(x):
            x[i:] += base[: len(x) - i] * amp
    return x * 0.75


def reforge_pickup(rng):
    a = page_bind(rng) * 0.65
    b = notify_pickup(rng) * 0.3
    out = np.zeros(max(len(a), len(b)))
    out[: len(a)] += a
    out[: len(b)] += b
    return out


def rescue_return(rng):
    bell_part = bell_great(rng) * 0.34
    forest = forest_bed(rng)
    x = bell_part.copy()
    n = min(len(x), len(forest))
    x[:n] += forest[:n] * 0.3
    return x


def amb_music(rng):
    dur = 64.0
    tt = t(dur)
    x = lp_noise(dur, 180, rng) * 0.025
    chords = [(0, [220, 277.18, 329.63]), (16, [196, 246.94, 293.66]), (32, [174.61, 220, 261.63]), (48, [220, 261.63, 329.63])]
    for start, freqs in chords:
        length = 18.0
        local = t(length)
        for f in freqs:
            pad = (np.sin(2 * np.pi * f * local) + 0.2 * np.sin(2 * np.pi * f * 2.01 * local)) * 0.018
            pad *= np.sin(np.pi * local / length) ** 1.5
            i = int(start * SR)
            x[i : i + len(pad)] += pad[: len(x) - i]
    return x * envelope(len(x), 3.0, 5.0)


def theme01_music(rng):
    dur = 72.0
    base = amb_music(rng)
    x = np.zeros(int(SR * dur))
    n = min(len(x), len(base))
    x[:n] = base[:n]
    # 月の静けさ: ゆっくりした五声音階の鐘/琴。
    scale = [440, 523.25, 587.33, 659.25, 783.99, 880]
    pattern = [0, 2, 4, 3, 1, 2, 5, 4, 0, 1, 3, 2]
    for idx, step in enumerate(pattern * 2):
        start = 3.0 + idx * 2.65
        f = scale[step] * (0.5 if idx % 5 == 0 else 1.0)
        note = pluck(f, 2.8, 0.2) * 0.045
        i = int(start * SR)
        if i < len(x):
            x[i : i + len(note)] += note[: len(x) - i]
    return x * envelope(len(x), 4.0, 6.0)


def village_music(rng):
    dur = 58.0
    x = np.zeros(int(SR * dur))
    # 温かいが少し寂しい村。短い琴型の応答。
    scale = [261.63, 293.66, 329.63, 392.0, 440.0, 523.25]
    seq = [0, 2, 3, 2, 4, 3, 1, 2, 0, 2, 5, 3]
    for idx, step in enumerate(seq * 2):
        start = 2.0 + idx * 2.2
        note = pluck(scale[step], 2.2, 0.28) * 0.04
        i = int(start * SR)
        x[i : i + len(note)] += note[: len(x) - i]
    pad = amb_music(rng)[: len(x)] * 0.8
    return (x + pad) * envelope(len(x), 3.0, 5.0)


def boss01_music(rng):
    dur = 76.0
    tt = t(dur)
    x = lp_noise(dur, 130, rng) * 0.04
    pulse_freqs = [110, 110, 130.81, 98]
    for bar in range(19):
        start = bar * 4.0
        f = pulse_freqs[bar % len(pulse_freqs)]
        for beat in [0, 1.5, 2.5]:
            hit = thump(0.5, rng, f, 0.0) * 0.055
            i = int((start + beat) * SR)
            x[i : i + len(hit)] += hit[: len(x) - i]
        # 月の欠片のような高音の緊張。
        shimmer = pluck(880 if bar % 2 else 932.33, 2.2, 0.1) * 0.018
        i = int((start + 2.8) * SR)
        x[i : i + len(shimmer)] += shimmer[: len(x) - i]
    return x * envelope(len(x), 1.5, 5.0)


def boss01_intro_music(rng):
    # 開戦の立ち上がり——4.0秒（80tick）。loopの1小節目頭（110Hzのthump）へ着地する緊張の上昇。
    # 低いriserが徐々に密度を増し、2発のthumpが加速しながら近づき、高音のshimmerが月の光のように張る。
    dur = 4.0
    tt = t(dur)
    x = lp_noise(dur, 130, rng) * (0.02 + 0.10 * (tt / dur) ** 2)
    # 加速する2発のthump——loopの拍動を先取りするが、頭の一打はloopへ譲る。
    for hit_time, f in [(1.0, 98.0), (2.6, 110.0)]:
        hit = thump(0.45, rng, f, 0.0) * 0.05
        i = int(hit_time * SR)
        x[i : i + len(hit)] += hit[: len(x) - i]
    # 月の欠片の高音が終盤で張り出し、loop冒頭のshimmerへ橋渡しする。
    shimmer = pluck(932.33, 2.0, 0.12) * 0.02
    i = int(2.9 * SR)
    x[i : i + len(shimmer)] += shimmer[: len(x) - i]
    # 立ち上がりは即座に、終端はclickを避ける短い減衰だけ——loopの頭が拍を引き継ぐ。
    return x * envelope(len(x), 0.05, 0.35)


def boss01_outro_music(rng):
    # 終結の余韻——9.0秒（180tick）。最後の一打のあと、月の光が雲へ戻るように高音から沈んでいく。
    dur = 9.0
    tt = t(dur)
    x = lp_noise(dur, 130, rng) * np.exp(-tt / 3.2) * 0.05
    # 終止の一打——loopより深い98Hzで長く減衰する。
    final = thump(1.4, rng, 98.0, 0.0) * 0.055
    i = int(0.25 * SR)
    x[i : i + len(final)] += final[: len(x) - i]
    # 下降していく低音——月欠狼の息遣いが遠ざかる。
    freq = 110 - 45 * (tt / dur)
    phase = 2 * np.pi * np.cumsum(freq) / SR
    tone = np.sin(phase) * np.exp(-tt / 2.8) * 0.05
    x += tone
    # 高音のshimmerが2回だけ残り、最後は倍音だけが消えていく。
    for hit_time, f in [(1.8, 880.0), (4.2, 932.33)]:
        shimmer = pluck(f, 3.0, 0.1) * 0.016
        i = int(hit_time * SR)
        x[i : i + len(shimmer)] += shimmer[: len(x) - i]
    return x * envelope(len(x), 0.02, 2.8)



def boss02_music(rng):
    # 座礁船のloop——72.0秒（1440tick）。狼の月光な緊張とは対照的に、
    # 深い船の心臓（55Hz台の一拍）の上を、群れの慌ただしさ（倍速の中音thump群）と
    # 波のうねり・船体のきしみが覆う。包囲される船上戦の密度。
    dur = 72.0
    tt = t(dur)
    # 波のうねり——ゆっくり増幅する水位がloopを通して呼吸する。
    swell = lp_noise(dur, 90, rng) * (0.03 + 0.02 * np.sin(2 * np.pi * tt / 18.0) ** 2)
    x = swell
    pulse_freqs = [55.0, 55.0, 61.74, 49.0]
    for bar in range(18):
        start = bar * 4.0
        f = pulse_freqs[bar % len(pulse_freqs)]
        # 船の心臓——小節の頭に深い一拍。
        heart = thump(0.8, rng, f, 0.0) * 0.06
        i = int(start * SR)
        x[i : i + len(heart)] += heart[: len(x) - i]
        # 群れの慌ただしさ——倍速の中音が3連で這い回る。
        for step, f2 in [(1.0, 220.0), (1.5, 246.94), (2.0, 220.0), (3.0, 196.0)]:
            hit = thump(0.22, rng, f2, 0.0) * 0.028
            i = int((start + step) * SR)
            x[i : i + len(hit)] += hit[: len(x) - i]
        # 船体のきしみ——2小節ごとに高い金属音が短く歪む。
        if bar % 2 == 1:
            creak_dur = 0.9
            ct = t(creak_dur)
            cfreq = 620 + 90 * np.sin(2 * np.pi * ct / 0.35)
            phase = 2 * np.pi * np.cumsum(cfreq) / SR
            creak = np.sin(phase) * np.exp(-ct / 0.5) * 0.012
            i = int((start + 2.6) * SR)
            x[i : i + len(creak)] += creak[: len(x) - i]
    return x * envelope(len(x), 1.5, 5.0)


def boss02_intro_music(rng):
    # 開戦——4.0秒（80tick）。水が船内へなだれ込むようにうねりが立ち上がり、
    # 群れの足音が密集し、最後に船の心臓がloopの一拍を先取りする。
    dur = 4.0
    tt = t(dur)
    x = lp_noise(dur, 90, rng) * (0.025 + 0.09 * (tt / dur) ** 2)
    # 這い寄る群れ——間隔を詰めながら4発。
    for hit_time, f in [(0.8, 196.0), (1.6, 220.0), (2.2, 220.0), (2.7, 246.94)]:
        hit = thump(0.22, rng, f, 0.0) * 0.03
        i = int(hit_time * SR)
        x[i : i + len(hit)] += hit[: len(x) - i]
    # 船の心臓の予鳴り——loop冒頭の55Hzへ着地する深い一打。
    heart = thump(0.6, rng, 55.0, 0.0) * 0.05
    i = int(3.2 * SR)
    x[i : i + len(heart)] += heart[: len(x) - i]
    return x * envelope(len(x), 0.05, 0.35)


def boss02_outro_music(rng):
    # 終結——10.0秒（200tick）。心臓が止まり、群れが散り、船体が静かな水深へ沈む。
    # 狼のoutroが光へ戻る上昇なら、船は水へ戻る下降。
    dur = 10.0
    tt = t(dur)
    x = lp_noise(dur, 90, rng) * np.exp(-tt / 3.5) * 0.05
    # 最後の心臓——深く長く減衰する一拍。
    final = thump(1.6, rng, 49.0, 0.0) * 0.055
    i = int(0.25 * SR)
    x[i : i + len(final)] += final[: len(x) - i]
    # 散りゆく群れ——間隔を開きながら3発、次第に弱く。
    for hit_time, f, amp in [(1.4, 220.0, 0.024), (2.6, 196.0, 0.016), (4.4, 174.61, 0.010)]:
        hit = thump(0.3, rng, f, 0.0) * amp
        i = int(hit_time * SR)
        x[i : i + len(hit)] += hit[: len(x) - i]
    # 沈降する船体の共鳴——きしみが一度だけ低く長く外れていく。
    ct = t(3.5)
    cfreq = 480 - 160 * (ct / 3.5)
    phase = 2 * np.pi * np.cumsum(cfreq) / SR
    creak = np.sin(phase) * np.exp(-ct / 1.8) * 0.014
    i = int(2.0 * SR)
    x[i : i + len(creak)] += creak[: len(x) - i]
    # 波が残る——静かなうねりが最後まで漂う。
    x += lp_noise(dur, 60, rng) * np.exp(-tt / 5.0) * 0.02
    return x * envelope(len(x), 0.02, 3.0)

def remnant_warp(rng):
    dur = 1.35
    tt = t(dur)
    # 低い共鳴が途中でわずかに外れ、場そのものが淀む。
    freq = 92 - 38 * (tt / dur)
    phase = 2 * np.pi * np.cumsum(freq) / SR
    tone = np.sin(phase) * np.exp(-tt / 0.9) * 0.34
    overtone = np.sin(phase * 2.03 + 0.4) * np.exp(-tt / 0.45) * 0.11
    mud = lp_noise(dur, 420, rng) * np.exp(-tt / 1.0) * 0.2
    reverse = reverse_swell(0.45, rng) * 0.35
    out = tone + overtone + mud
    out[: len(reverse)] += reverse[: len(out)]
    return out * envelope(len(out), 0.02, 0.25)


def harvest_song(rng):
    dur = 68.0
    x = np.zeros(int(SR * dur))
    # 「みのりのうた」——素朴な収穫の踊りが、少し欠けた音で終わる。
    phrases = [
        [523.25, 587.33, 659.25, 587.33, 523.25, 440.0],
        [659.25, 783.99, 880.0, 783.99, 659.25, 587.33],
        [523.25, 659.25, 587.33, 440.0, 493.88, 523.25],
        [659.25, 587.33, 523.25, 440.0, 392.0, 415.3],
    ]
    pos = 1.5
    for rep in range(3):
        for phrase in phrases:
            for f in phrase:
                note = pluck(f * (0.5 if rep == 0 else 1.0), 1.7, 0.36) * 0.06
                i = int(pos * SR)
                x[i : i + len(note)] += note[: len(x) - i]
                pos += 0.62
            pos += 0.55
        pos += 1.1
    pad = stereo_asset(amb_music, rng)[:, 0] * 0.55
    n = min(len(x), len(pad))
    x[:n] += pad[:n]
    return x * envelope(len(x), 1.2, 4.5)


def letter_peel(rng):
    dur = 0.52
    tt = t(dur)
    x = paper_swish(dur, rng, 900, 7200, 0.42) * 0.44
    # 糊付けの封を剥がす短い抵抗。引き裂きではなく、粘着がゆっくり離れる擦れにする。
    for center, width, gain in [(0.10, 0.045, 0.16), (0.24, 0.060, 0.21), (0.39, 0.055, 0.13)]:
        shape = np.exp(-((tt - center) / width) ** 2)
        x += hp_noise(dur, 2600, rng) * shape * gain
    low = np.sin(2 * np.pi * 168 * tt) * np.exp(-tt / 0.30) * 0.025
    return (x + low) * envelope(len(x), 0.006, 0.13)


def letters_swarm(rng):
    dur = 2.35
    tt = t(dur)
    x = lp_noise(dur, 1150, rng, order=3) * 0.11
    # 紙片がばらばらに舞う。周期のそろった翼音ではなく、複数の紙擦れが短く重なる。
    for idx in range(9):
        center = 0.10 + idx * 0.22 + rng.uniform(-0.06, 0.06)
        width = rng.uniform(0.045, 0.095)
        shape = np.exp(-((tt - center) / width) ** 2)
        x += bp_noise(dur, 900 + idx * 110, 5200, rng, order=2) * shape * rng.uniform(0.08, 0.18)
    flutter = 0.5 + 0.5 * np.sin(2 * np.pi * 7.3 * tt + rng.uniform(0, 6.28))
    x *= 0.75 + 0.25 * flutter
    return x * envelope(len(x), 0.05, 0.32)


def ship_sail(rng):
    dur = 1.25
    tt = t(dur)
    # 帆布が張る。布の擦れを主にし、船檣の軋みを低く重ねる。
    cloth = bp_noise(dur, 350, 3100, rng, order=3) * (tt / dur) ** 1.6 * 0.34
    snap = hp_noise(0.16, 2100, rng) * envelope(int(0.16 * SR), 0.004, 0.08) * 0.16
    out = cloth + wood_creak(dur, rng, 108, 0.30) * 0.20
    i = int(0.72 * SR)
    out[i : i + len(snap)] += snap[: len(out) - i]
    return out * envelope(len(out), 0.025, 0.26)


def letter_storm(rng):
    dur = 1.75
    tt = t(dur)
    x = lp_noise(dur, 1500, rng, order=3) * 0.10
    # 多数の手紙が同時に飛ぶ。群れ音より密で、着弾方向へ向かう一陣の紙嵐にする。
    for idx in range(15):
        center = 0.08 + idx * 0.095 + rng.uniform(-0.025, 0.035)
        width = rng.uniform(0.028, 0.070)
        shape = np.exp(-((tt - center) / width) ** 2)
        x += bp_noise(dur, 1200 + idx * 90, 7600, rng, order=2) * shape * rng.uniform(0.09, 0.18)
    rush = hp_noise(dur, 2600, rng) * (tt / dur) ** 2.0 * 0.055
    return (x + rush) * envelope(len(x), 0.015, 0.25)


def mailbag_throw(rng):
    dur = 1.35
    tt = t(dur)
    # 重い袋が空中へ投げられる。金属音は置かず、帆布と荷の低いうねりで重量を出す。
    cloth = lp_noise(dur, 760, rng, order=4) * np.sin(np.pi * np.clip(tt / dur, 0, 1)) * 0.30
    weight = np.sin(2 * np.pi * (82 - 24 * tt / dur) * tt) * np.exp(-tt / 0.75) * 0.12
    paper = paper_swish(dur, rng, 500, 3600, 0.25) * 0.16
    return (cloth + weight + paper) * envelope(len(cloth), 0.025, 0.28)


def letter_final(rng):
    dur = 2.2
    tt = t(dur)
    # 「届いた」の終止。鐘を主音にし、紙が光へ散る高域を後半へ薄く重ねる。
    x = bell(392.0, dur, 0.10, rng) * 0.52
    harmony = bell(587.33, dur, 0.06, rng)
    x += harmony[: len(x)] * 0.18
    shimmer = hp_noise(dur, 3600, rng) * np.exp(-((tt - 1.35) / 0.42) ** 2) * 0.045
    paper = paper_swish(0.45, rng, 1500, 7800, 0.18) * 0.10
    i = int(1.18 * SR)
    x[i : i + len(paper)] += paper[: len(x) - i]
    return (x + shimmer) * envelope(len(x), 0.012, 0.65)


def wave_harbor_bed(rng):
    dur = 26.0
    tt = t(dur)
    # 港の波。漂着浜より低く重く、岸壁・樽・帆のある「働いていた場所」の残響を混ぜる。
    swell_shape = 0.30 + 0.70 * (0.5 + 0.5 * np.sin(2 * np.pi * tt / 6.3 - 0.6)) ** 2
    base = lp_noise(dur, 230, rng) * 0.12 * swell_shape
    surf = np.zeros_like(base)
    for center in [1.5, 6.9, 12.8, 18.4, 23.7]:
        width = 1.25 + rng.uniform(0, 0.5)
        surf += bp_noise(dur, 480, 2900, rng) * np.exp(-((tt - center) / width) ** 2) * rng.uniform(0.22, 0.32)
    x = base + surf
    # 樽や船材へ当たる軽い木音。拍子にしないよう間隔をずらす。
    for center in [3.4, 9.7, 15.9, 21.6]:
        knock = thump(0.24, rng, rng.uniform(95, 132), 0.0) * rng.uniform(0.055, 0.085)
        i = int(center * SR)
        x[i : i + len(knock)] += knock[: len(x) - i]
    # 帆布のはためき。風が抜ける瞬間だけ高域を立て、常時ノイズにしない。
    for center, width, gain in [(5.1, 0.42, 0.055), (13.6, 0.55, 0.070), (20.2, 0.48, 0.050)]:
        shape = np.exp(-((tt - center) / width) ** 2)
        flutter = bp_noise(dur, 900, 4300, rng, order=2) * shape * gain
        flutter *= 0.55 + 0.45 * np.sin(2 * np.pi * rng.uniform(8.0, 11.0) * tt)
        x += flutter
    return x * envelope(len(x), 1.4, 1.9)


def whistle_far(rng):
    dur = 3.6
    tt = t(dur)
    # 遠方のかすれた汽笛。基音をわずかに揺らし、港の反響のような遅れ尾を置く。
    freq = 116 + 2.4 * np.sin(2 * np.pi * 4.7 * tt)
    phase = 2 * np.pi * np.cumsum(freq) / SR
    horn = np.sin(phase) * 0.42 + np.sin(phase * 1.505) * 0.18 + np.sin(phase * 2.02) * 0.07
    breath = lp_noise(dur, 620, rng) * 0.10
    gate = envelope(len(horn), 0.18, 1.05) * (0.78 + 0.22 * np.sin(np.pi * np.clip(tt / dur, 0, 1)))
    x = (horn + breath) * gate
    echo = x.copy() * 0.28
    delay = int(0.43 * SR)
    x[delay:] += echo[: len(x) - delay]
    sos = signal.butter(3, 900, btype="lowpass", fs=SR, output="sos")
    return signal.sosfilt(sos, x) * envelope(len(x), 0.08, 1.0)


def paper_drift(rng):
    dur = 1.6
    tt = t(dur)
    x = np.zeros(int(SR * dur))
    # 風で紙束の端がめくれる。単発の裂け音ではなく、乾いた複数枚の擦れを短く重ねる。
    for idx in range(7):
        center = 0.10 + idx * 0.20 + rng.uniform(-0.055, 0.055)
        width = rng.uniform(0.035, 0.085)
        shape = np.exp(-((tt - center) / width) ** 2)
        x += bp_noise(dur, 1000 + idx * 180, 6800, rng, order=2) * shape * rng.uniform(0.08, 0.16)
    gust = lp_noise(dur, 1400, rng) * np.sin(np.pi * np.clip(tt / dur, 0, 1)) ** 2 * 0.055
    return (x + gust) * envelope(len(x), 0.025, 0.32)


def theme02_music(rng):
    dur = 68.0
    tt = t(dur)
    x = lp_noise(dur, 150, rng) * 0.022
    # 港の低いうねりを持つpad。解決しない五声の琴/鐘を疎らに置き、「出られなかった出航」の余白にする。
    chords = [(0, [174.61, 220.0, 293.66]), (17, [164.81, 196.0, 261.63]), (34, [146.83, 196.0, 246.94]), (51, [174.61, 220.0, 277.18])]
    for start, freqs in chords:
        length = 19.0
        local = t(length)
        for f in freqs:
            pad = (np.sin(2 * np.pi * f * local) + 0.16 * np.sin(2 * np.pi * f * 1.503 * local)) * 0.014
            pad *= np.sin(np.pi * local / length) ** 1.7
            i = int(start * SR)
            x[i : i + len(pad)] += pad[: len(x) - i]
    # 欠けた五声。最後は主音へ戻らず半音上の濁りへ置き、読まれなかったままの余韻にする。
    phrases = [
        (4.0, [293.66, 349.23, 440.0, 523.25]),
        (18.5, [261.63, 293.66, 392.0, 466.16]),
        (35.0, [220.0, 293.66, 349.23, 440.0]),
        (52.0, [261.63, 293.66, 349.23, 415.30]),
    ]
    for base_start, notes in phrases:
        for idx, f in enumerate(notes):
            start = base_start + idx * 2.35 + (0.35 if idx == 2 else 0.0)
            note = pluck(f, 3.2, 0.16) * 0.038
            bell_part = bell(f * 2.0, 2.4, 0.02, rng) * 0.010
            i = int(start * SR)
            x[i : i + len(note)] += note[: len(x) - i]
            j = int((start + 0.08) * SR)
            x[j : j + len(bell_part)] += bell_part[: len(x) - j]
    # 遠い波の呼吸をpadの下へ薄く残す。
    wave_shape = 0.5 + 0.5 * np.sin(2 * np.pi * tt / 9.0 - 0.8)
    x += lp_noise(dur, 260, rng) * 0.018 * wave_shape
    return x * envelope(len(x), 3.5, 5.5)


ASSETS = [
    ("ui/page_turn.ogg", stereo_asset, page_turn),
    ("ui/page_open.ogg", stereo_asset, page_open),
    ("ui/page_close.ogg", stereo_asset, page_close),
    ("ui/naming_write.ogg", stereo_asset, naming_write),
    ("ui/page_bind.ogg", stereo_asset, page_bind),
    ("ui/notify_pickup.ogg", stereo_asset, notify_pickup),
    ("world/bin_insert.ogg", mono_asset, bin_insert),
    ("world/bin_lid.ogg", mono_asset, bin_lid),
    ("world/bin_arrive.ogg", mono_asset, bin_arrive),
    ("world/invite_pop.ogg", mono_asset, invite_pop),
    ("event/transit_close.ogg", mono_asset, transit_close),
    ("event/transit_break.ogg", stereo_asset, transit_break),
    ("event/transit_land.ogg", mono_asset, transit_land),
    ("event/transit_open.ogg", mono_asset, transit_open),
    ("event/curtain_fall.ogg", stereo_asset, curtain_fall),
    ("world/bell_kyoukai.ogg", mono_asset, bell_kyoukai),
    ("event/bell_great.ogg", mono_asset, bell_great),
    ("event/bell_final.ogg", mono_asset, bell_final),
    ("event/forge_final.ogg", mono_asset, forge_final),
    ("mob/songstress_attack.ogg", mono_asset, songstress_attack),
    ("event/silence_dome.ogg", stereo_asset, silence_dome),
    ("ambient/wave_raspy_bed.ogg", stereo_asset, wave_bed),
    ("ambient/forest_moon_bed.ogg", stereo_asset, forest_bed),
    ("ambient/beat_bed.ogg", mono_asset, beat_bed),
    ("ambient/forge_bed.ogg", mono_asset, forge_bed),
    ("world/moonroot_open.ogg", mono_asset, moonroot_open),
    ("world/moonroot_close.ogg", mono_asset, moonroot_close),
    ("world/moon_phase.ogg", stereo_asset, moon_phase),
    ("mob/nomi_talk.ogg", mono_asset, nomi_talk),
    ("mob/beast_growl.ogg", mono_asset, beast_growl),
    ("mob/wolf_howl.ogg", mono_asset, wolf_howl),
    ("world/foreign_noise.ogg", mono_asset, foreign_noise),
    ("world/foreign_echo.ogg", mono_asset, foreign_echo),
    ("world/remnant_warp.ogg", mono_asset, remnant_warp),
    ("world/reforge_pickup.ogg", mono_asset, reforge_pickup),
    ("event/rescue_return.ogg", stereo_asset, rescue_return),
    ("music/amb_00.ogg", stereo_asset, amb_music),
    ("music/theme_01.ogg", stereo_asset, theme01_music),
    ("music/village.ogg", stereo_asset, village_music),
    ("music/boss_01.ogg", stereo_asset, boss01_music),
    ("music_disc/harvest_song.ogg", stereo_asset, harvest_song),
    ("event/letter_peel.ogg", mono_asset, letter_peel),
    ("mob/letters_swarm.ogg", mono_asset, letters_swarm),
    ("event/letter_final.ogg", mono_asset, letter_final),
    ("mob/mailbag_throw.ogg", mono_asset, mailbag_throw),
    ("mob/letter_storm.ogg", mono_asset, letter_storm),
    ("mob/ship_sail.ogg", mono_asset, ship_sail),
    ("ambient/wave_harbor_bed.ogg", stereo_asset, wave_harbor_bed),
    ("world/whistle_far.ogg", stereo_asset, whistle_far),
    ("world/paper_drift.ogg", mono_asset, paper_drift),
    ("music/theme_02.ogg", stereo_asset, theme02_music),
    ("music/boss_01_intro.ogg", stereo_asset, boss01_intro_music),
    ("music/boss_01_outro.ogg", stereo_asset, boss01_outro_music),
    ("music/boss_02.ogg", stereo_asset, boss02_music),
    ("music/boss_02_intro.ogg", stereo_asset, boss02_intro_music),
    ("music/boss_02_outro.ogg", stereo_asset, boss02_outro_music),
    ("event/moon_cue_open.ogg", mono_asset, moon_cue_open),
    ("event/moon_cue_pose.ogg", mono_asset, moon_cue_pose),
    ("event/wave_cue_open.ogg", mono_asset, wave_cue_open),
    ("event/wave_cue_bridge.ogg", mono_asset, wave_cue_bridge),
    ("event/wave_cue_pose.ogg", mono_asset, wave_cue_pose),
    ("music/reading_ehon.ogg", stereo_asset, reading_ehon),
    ("music/reading_shokan.ogg", stereo_asset, reading_shokan),
    ("music/reading_gikyoku.ogg", stereo_asset, reading_gikyoku),
    ("music/reading_nisshi.ogg", stereo_asset, reading_nisshi),
    ("music/reading_aria.ogg", stereo_asset, reading_aria),
    ("music/reading_sekkei.ogg", stereo_asset, reading_sekkei),
]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--output-root",
        type=Path,
        default=ASSET_ROOT,
        help="assets/understory相当の出力root。検証時は一時directoryを渡す",
    )
    args = parser.parse_args()
    out_dir = args.output_root / "sounds"
    out_dir.mkdir(parents=True, exist_ok=True)
    for idx, (rel, wrap, fn) in enumerate(ASSETS):
        rng = np.random.default_rng(20261212 + idx * 977)
        data = wrap(fn, rng)
        write_ogg(out_dir, rel, data)


if __name__ == "__main__":
    main()
