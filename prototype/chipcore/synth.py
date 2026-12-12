"""PixelTune 原型 — NES 风格芯片合成器。

设计要点（与 AUDIO_ENGINE.md 对齐）：
* 方波用**加性合成的带限波表**，从根本上避免混叠（等效于高质量过采样，
  但开销小一个数量级，且结果确定）。
* 三角波使用硬件 32 级台阶波形；Game Boy 波表声道使用 4-bit 波形。
* 音高按 NES 2A03 的周期量化，保留真实硬件的微小音准偏移。
* 包络逐分段线性（起止均为 0），杜绝爆音；不做后置 EQ 伪装 8-bit。
* 混音使用 NES 的近似非线性公式。
"""
from __future__ import annotations

from dataclasses import dataclass

import numpy as np

CPU_HZ = 1789773.0
TABLE = 4096

# NES noise 周期表（CPU cycles）
NOISE_PERIODS = [4, 8, 16, 32, 64, 96, 128, 160, 202, 254, 380, 508, 762, 1016, 2034, 4068]


@dataclass
class ChipNote:
    channel: str                 # pulse1 | pulse2 | pulse3 | triangle | wave | noise
    start: float
    dur: float
    pitch: int = 60
    volume: int = 12             # 0..15
    duty: float = 0.5
    noise_period: int = 8        # NOISE_PERIODS 索引
    noise_short: bool = False
    vibrato_cents: float = 0.0
    sweep_cents: float = 0.0


def nes_pulse_hz(pitch: int) -> tuple[float, int]:
    f = 440.0 * 2.0 ** ((pitch - 69) / 12.0)
    period = int(round(CPU_HZ / (16.0 * f))) - 1
    period = max(8, min(2047, period))
    return CPU_HZ / (16.0 * (period + 1)), period


def nes_triangle_hz(pitch: int) -> tuple[float, int]:
    f = 440.0 * 2.0 ** ((pitch - 69) / 12.0)
    period = int(round(CPU_HZ / (32.0 * f))) - 1
    period = max(2, min(2047, period))
    return CPU_HZ / (32.0 * (period + 1)), period


def _pulse_table(duty: float, f: float, sr: int) -> np.ndarray:
    """加性合成的带限脉冲波（均值归零），峰值归一化到 1。"""
    n_harm = int(min(500, max(1, (sr * 0.45) // max(f, 1.0))))
    spec = np.zeros(TABLE // 2 + 1, dtype=np.complex128)
    for n in range(1, n_harm + 1):
        a = (2.0 / (n * np.pi)) * np.sin(np.pi * n * duty)
        spec[n] = a * TABLE / 2.0
    wave = np.fft.irfft(spec, TABLE)
    wave -= wave.mean()
    peak = np.max(np.abs(wave))
    if peak > 1e-9:
        wave /= peak
    return wave.astype(np.float32)


_TRI_STEPS = np.array([15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1, 0,
                       0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15],
                      dtype=np.float64)


def _triangle_table() -> np.ndarray:
    s = _TRI_STEPS - _TRI_STEPS.mean()
    t = np.arange(TABLE) / TABLE * 32.0
    wave = np.interp(t, np.arange(32), s)
    peak = np.max(np.abs(wave)) + 1e-9
    return (wave / peak).astype(np.float32)


def _gb_wave_table(shape: str = "square") -> np.ndarray:
    if shape == "saw":
        s = np.array([0, 2, 4, 6, 8, 10, 12, 14] * 4, dtype=np.float64)
    elif shape == "sine":
        s = np.round(7.5 + 7.5 * np.sin(2 * np.pi * np.arange(32) / 32))
    else:
        s = np.array([15] * 16 + [0] * 16, dtype=np.float64)
    s = s - s.mean()
    t = np.arange(TABLE) / TABLE * 32.0
    wave = np.interp(t, np.arange(32), s)
    peak = np.max(np.abs(wave)) + 1e-9
    return (wave / peak).astype(np.float32)


class _TableCache:
    def __init__(self, sr: int):
        self.sr = sr
        self.pulse: dict[tuple[float, int], np.ndarray] = {}
        self.tri = _triangle_table()
        self.wave: dict[str, np.ndarray] = {}

    def pulse_wave(self, duty: float, period: int) -> np.ndarray:
        key = (round(duty, 3), period)
        if key not in self.pulse:
            f = CPU_HZ / (16.0 * (period + 1))
            self.pulse[key] = _pulse_table(duty, f, self.sr)
        return self.pulse[key]

    def gb_wave(self, shape: str) -> np.ndarray:
        if shape not in self.wave:
            self.wave[shape] = _gb_wave_table(shape)
        return self.wave[shape]


def adsr(n: int, sr: int, attack: float = 0.004, decay: float = 0.05,
         sustain: float = 0.8, release: float = 0.01) -> np.ndarray:
    """分段线性包络，起点 0、终点 0，天然无爆音。"""
    if n <= 0:
        return np.zeros(0, dtype=np.float32)
    dur = n / sr
    t = np.arange(n) / sr
    a = max(1e-4, min(attack, dur * 0.5))
    r = max(1e-4, min(release, dur - a))
    d = max(0.0, min(decay, dur - a - r))
    env = np.zeros(n, dtype=np.float32)
    ia = int(a * sr)
    env[:ia] = np.linspace(0.0, 1.0, ia, endpoint=False)
    i1 = min(n, ia + int(d * sr))
    if i1 > ia:
        env[ia:i1] = np.linspace(1.0, sustain, i1 - ia, endpoint=False)
    env[i1:] = sustain
    ir = int(r * sr)
    if ir > 0:
        env[-ir:] *= np.linspace(1.0, 0.0, ir, endpoint=True)
    return env


class NesSynth:
    def __init__(self, sr: int = 44100, seed: int = 0x5069):
        self.sr = sr
        self.tables = _TableCache(sr)
        self.seed = seed
        self._seq_cache: dict[bool, np.ndarray] = {}

    def lfsr_sequence(self, short: bool) -> np.ndarray:
        if short in self._seq_cache:
            return self._seq_cache[short]
        reg = 1
        steps = 93 if short else 32767
        out = np.empty(steps, dtype=np.float32)
        for i in range(steps):
            bit = (reg & 1) ^ ((reg >> 1) & 1)
            reg = (reg >> 1) | (bit << 14)
            out[i] = 1.0 if (reg & 1) else -1.0
        self._seq_cache[short] = out
        return out

    def _render_channel(self, notes: list[ChipNote], n: int, channel: str,
                        env_cfg: dict) -> np.ndarray:
        buf = np.zeros(n, dtype=np.float32)
        for ev in notes:
            s0 = max(0, min(n, int(round(ev.start * self.sr))))
            s1 = max(s0, min(n, int(round((ev.start + ev.dur) * self.sr))))
            if s1 <= s0:
                continue
            m = s1 - s0
            if channel == "noise":
                seq = self.lfsr_sequence(ev.noise_short)
                period_cycles = NOISE_PERIODS[max(0, min(15, ev.noise_period))]
                rate = CPU_HZ / period_cycles / self.sr
                idx = (np.arange(m) * rate).astype(np.int64) % len(seq)
                wave = seq[idx]
            else:
                if channel in ("pulse1", "pulse2", "pulse3"):
                    f, period = nes_pulse_hz(ev.pitch)
                    table = self.tables.pulse_wave(ev.duty, period)
                elif channel == "triangle":
                    f, period = nes_triangle_hz(ev.pitch)
                    table = self.tables.tri
                elif channel == "wave":
                    f = 440.0 * 2.0 ** ((ev.pitch - 69) / 12.0)
                    table = self.tables.gb_wave("square")
                else:
                    continue
                if ev.vibrato_cents > 0 or ev.sweep_cents != 0:
                    tt = np.arange(m) / self.sr
                    cents = np.zeros(m, dtype=np.float64)
                    if ev.vibrato_cents > 0:
                        cents += ev.vibrato_cents * np.sin(2 * np.pi * 5.5 * tt)
                    if ev.sweep_cents != 0:
                        k = max(1, int(0.35 * m))
                        cents[-k:] += np.linspace(0, ev.sweep_cents, k)
                    phase = np.cumsum(f * 2.0 ** (cents / 1200.0) / self.sr)
                else:
                    phase = np.arange(m) * (f / self.sr)
                pos = (phase % 1.0) * TABLE
                i0 = pos.astype(np.int64) % TABLE
                i1 = (i0 + 1) % TABLE
                frac = (pos - np.floor(pos)).astype(np.float32)
                wave = table[i0] * (1 - frac) + table[i1] * frac

            if channel == "triangle":
                env = adsr(m, self.sr, 0.0015, 0.0, 1.0, 0.004)
                gain = 1.0
            else:
                env = adsr(m, self.sr,
                           env_cfg.get("attack", 0.004),
                           env_cfg.get("decay", 0.05),
                           env_cfg.get("sustain", 0.8),
                           env_cfg.get("release", 0.012))
                gain = (ev.volume / 15.0) ** 1.3
            buf[s0:s1] += (wave * env * gain).astype(np.float32)
        return buf

    def render(self, events: list[ChipNote], duration: float,
               env_cfg: dict | None = None,
               channels_out: bool = False):
        env_cfg = env_cfg or {}
        n = int(round(duration * self.sr)) + 1
        by_ch: dict[str, list[ChipNote]] = {}
        for ev in events:
            by_ch.setdefault(ev.channel, []).append(ev)

        p1 = self._render_channel(by_ch.get("pulse1", []), n, "pulse1", env_cfg)
        p2 = self._render_channel(by_ch.get("pulse2", []), n, "pulse2", env_cfg)
        p3 = self._render_channel(by_ch.get("pulse3", []), n, "pulse3", env_cfg)
        tri = self._render_channel(by_ch.get("triangle", []), n, "triangle", env_cfg)
        wav = self._render_channel(by_ch.get("wave", []), n, "wave", env_cfg)
        noi = self._render_channel(by_ch.get("noise", []), n, "noise", env_cfg)

        V1 = np.clip(p1, -1, 1) * 15.0
        V2 = np.clip(p2, -1, 1) * 15.0
        V3 = np.clip(p3, -1, 1) * 15.0
        VT = np.clip(tri, -1, 1) * 15.0
        VW = np.clip(wav, -1, 1) * 15.0
        VN = np.clip(noi, -1, 1) * 15.0

        pulse_sum = V1 + V2 + V3 * 0.6
        pulse_out = np.where(pulse_sum > 0,
                             95.88 / (8128.0 / np.maximum(pulse_sum, 1e-6) + 100.0), 0.0)
        tnd_in = VT / 8227.0 + VN / 12241.0 + VW / 9000.0
        tnd_out = np.where(tnd_in > 0,
                           159.79 / (1.0 / np.maximum(tnd_in, 1e-9) + 100.0), 0.0)
        mix = (pulse_out + tnd_out).astype(np.float32)
        if channels_out:
            return mix, {"pulse1": p1, "pulse2": p2, "pulse3": p3,
                         "triangle": tri, "wave": wav, "noise": noi}
        return mix


def dc_block(x: np.ndarray, sr: int = 44100) -> np.ndarray:
    """用 O(n) 的移动平均做直流阻断（避免 Python 级 IIR 循环）。"""
    n = len(x)
    win = max(16, int(0.02 * sr))
    csum = np.cumsum(np.concatenate([np.zeros(1, dtype=np.float64), x.astype(np.float64)]))
    idx = np.arange(n)
    lo = np.maximum(0, idx - win + 1)
    mean = (csum[idx + 1] - csum[lo]) / (idx + 1 - lo)
    return (x - mean).astype(np.float32)


def soft_limit(x: np.ndarray, threshold: float = 0.98) -> np.ndarray:
    y = x.astype(np.float32).copy()
    over = np.abs(y) > threshold
    if np.any(over):
        y[over] = np.sign(y[over]) * (threshold + (1 - threshold) *
                                      np.tanh((np.abs(y[over]) - threshold) / (1 - threshold)))
    return y


def finalize(mix: np.ndarray, sr: int, fade_in: float = 0.005,
             fade_out: float = 0.30, peak_db: float = -1.0) -> np.ndarray:
    x = dc_block(np.asarray(mix, dtype=np.float32), sr)
    n_in = min(len(x), int(fade_in * sr))
    if n_in > 0:
        x[:n_in] *= np.linspace(0, 1, n_in, endpoint=False)
    n_out = min(len(x), int(fade_out * sr))
    if n_out > 0:
        x[-n_out:] *= np.linspace(1, 0, n_out, endpoint=True)
    peak = float(np.max(np.abs(x))) + 1e-9
    target = 10.0 ** (peak_db / 20.0)
    x = x * (target / peak)
    return soft_limit(x, 0.98)
