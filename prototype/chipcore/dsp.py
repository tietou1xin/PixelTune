"""PixelTune 原型 — 基础 DSP（仅依赖 numpy）。

所有模块都是纯函数，便于与 Android 端 Kotlin 实现逐项对齐。
"""
from __future__ import annotations

import array
import wave

import numpy as np

ANALYSIS_SR = 22050
N_FFT = 2048
HOP = 512

# MIDI 21 (A0, 27.5Hz) .. 108 (C8, 4186Hz)
MIDI_LO, MIDI_HI = 21, 108
N_PITCH = MIDI_HI - MIDI_LO + 1


# --------------------------------------------------------------------------- #
# WAV I/O
# --------------------------------------------------------------------------- #
def read_wav(path: str) -> tuple[np.ndarray, int]:
    with wave.open(path, "rb") as w:
        n_ch = w.getnchannels()
        sw = w.getsampwidth()
        sr = w.getframerate()
        n = w.getnframes()
        raw = w.readframes(n)
    if sw == 1:
        data = (np.frombuffer(raw, dtype=np.uint8).astype(np.float32) - 128.0) / 128.0
    elif sw == 2:
        data = np.frombuffer(raw, dtype="<i2").astype(np.float32) / 32768.0
    elif sw == 3:
        b = np.frombuffer(raw, dtype=np.uint8).reshape(-1, 3).astype(np.int32)
        v = b[:, 0] | (b[:, 1] << 8) | (b[:, 2] << 16)
        v = np.where(v >= 1 << 23, v - (1 << 24), v)
        data = v.astype(np.float32) / float(1 << 23)
    elif sw == 4:
        data = np.frombuffer(raw, dtype="<i4").astype(np.float32) / float(1 << 31)
    else:
        raise ValueError(f"unsupported sample width {sw}")
    if n_ch > 1:
        data = data.reshape(-1, n_ch).mean(axis=1)
    return np.ascontiguousarray(data, dtype=np.float32), sr


def write_wav(path: str, samples: np.ndarray, sr: int = 44100, stereo: bool = True) -> None:
    x = np.clip(np.asarray(samples, dtype=np.float32), -1.0, 1.0)
    if stereo and x.ndim == 1:
        x = np.stack([x, x], axis=1)
    if x.ndim == 1:
        pcm = (x * 32767.0).astype("<i2")
        n_ch = 1
    else:
        pcm = (x * 32767.0).astype("<i2").reshape(-1)
        n_ch = x.shape[1]
    with wave.open(path, "wb") as w:
        w.setnchannels(n_ch)
        w.setsampwidth(2)
        w.setframerate(sr)
        w.writeframes(pcm.tobytes())


# --------------------------------------------------------------------------- #
# 重采样（加窗 sinc，48 抽头）
# --------------------------------------------------------------------------- #
def resample(x: np.ndarray, src_sr: int, dst_sr: int, taps: int = 32) -> np.ndarray:
    if src_sr == dst_sr:
        return np.asarray(x, dtype=np.float32)
    x = np.asarray(x, dtype=np.float64)
    ratio = dst_sr / src_sr
    n_out = int(np.floor(len(x) * ratio))
    if n_out <= 0:
        return np.zeros(0, dtype=np.float32)
    t_out = np.arange(n_out, dtype=np.float64) / ratio
    i0 = np.floor(t_out).astype(np.int64)
    frac = t_out - i0

    # 半带截止，避免降采样混叠
    cutoff = min(1.0, ratio) * 0.92
    offsets = np.arange(-taps // 2, taps // 2, dtype=np.float64)
    # 距离矩阵：n_out x taps
    dist = (t_out[:, None] - (i0[:, None] + offsets[None, :]))
    sinc = cutoff * np.sinc(cutoff * dist)
    window = 0.54 + 0.46 * np.cos(np.pi * dist / (taps / 2))
    window = np.where(np.abs(dist) <= taps / 2, window, 0.0)
    kernel = sinc * window
    kernel /= np.maximum(np.sum(kernel, axis=1, keepdims=True), 1e-9)

    idx = np.clip(i0[:, None] + offsets[None, :].astype(np.int64), 0, len(x) - 1)
    out = np.sum(x[idx] * kernel, axis=1)
    return out.astype(np.float32)


# --------------------------------------------------------------------------- #
# STFT / 谱处理
# --------------------------------------------------------------------------- #
def hann(n: int) -> np.ndarray:
    return (0.5 - 0.5 * np.cos(2.0 * np.pi * np.arange(n) / (n - 1))).astype(np.float32)


def stft_mag(x: np.ndarray, n_fft: int = N_FFT, hop: int = HOP,
             win: np.ndarray | None = None) -> np.ndarray:
    x = np.asarray(x, dtype=np.float32)
    if win is None:
        win = hann(n_fft)
    pad = n_fft // 2
    if len(x) < n_fft:
        x = np.pad(x, (0, n_fft - len(x)))
    xp = np.pad(x, (pad, pad), mode="reflect")
    n_frames = 1 + (len(xp) - n_fft) // hop
    frames = np.lib.stride_tricks.sliding_window_view(xp, n_fft)[::hop][:n_frames]
    out = np.empty((n_frames, n_fft // 2 + 1), dtype=np.float32)
    chunk = 512
    for i in range(0, n_frames, chunk):
        block = frames[i:i + chunk] * win[None, :]
        out[i:i + chunk] = np.abs(np.fft.rfft(block, axis=1)).astype(np.float32)
    return out


def midi_hz(p: float) -> float:
    return 440.0 * 2.0 ** ((p - 69.0) / 12.0)


def semitone_bins(sr: int = ANALYSIS_SR, n_fft: int = N_FFT) -> list[tuple[int, int]]:
    """每个半音对应的 FFT bin 区间（±50 cents）。"""
    bin_hz = sr / n_fft
    ranges = []
    for p in range(MIDI_LO, MIDI_HI + 1):
        lo = midi_hz(p - 0.5) / bin_hz
        hi = midi_hz(p + 0.5) / bin_hz
        i0 = int(np.floor(lo))
        i1 = int(np.ceil(hi))
        i0 = max(0, min(i0, n_fft // 2))
        i1 = max(i0 + 1, min(i1, n_fft // 2 + 1))
        ranges.append((i0, i1))
    return ranges


_BIN_CACHE: dict[tuple[int, int], list[tuple[int, int]]] = {}


def log_spec(mag: np.ndarray, sr: int = ANALYSIS_SR, n_fft: int = N_FFT) -> np.ndarray:
    """(frames, 88) 半音谱，单位 dB，逐帧减去中位数。"""
    key = (sr, n_fft)
    if key not in _BIN_CACHE:
        _BIN_CACHE[key] = semitone_bins(sr, n_fft)
    ranges = _BIN_CACHE[key]
    out = np.empty((mag.shape[0], N_PITCH), dtype=np.float32)
    for i, (a, b) in enumerate(ranges):
        out[:, i] = np.max(mag[:, a:b], axis=1)
    out = 20.0 * np.log10(out + 1e-7)
    out -= np.median(out, axis=1, keepdims=True)
    return out


def _median_axis_time(S: np.ndarray, k: int, chunk: int = 256) -> np.ndarray:
    pad = k // 2
    Sp = np.pad(S, ((pad, pad), (0, 0)), mode="reflect")
    win = np.lib.stride_tricks.sliding_window_view(Sp, k, axis=0)
    out = np.empty_like(S)
    for i in range(0, S.shape[0], chunk):
        out[i:i + chunk] = np.median(win[i:i + chunk], axis=-1)
    return out


def _median_axis_freq(S: np.ndarray, k: int, chunk: int = 256) -> np.ndarray:
    pad = k // 2
    Sp = np.pad(S, ((0, 0), (pad, pad)), mode="reflect")
    win = np.lib.stride_tricks.sliding_window_view(Sp, k, axis=1)
    out = np.empty_like(S)
    for i in range(0, S.shape[0], chunk):
        out[i:i + chunk] = np.median(win[i:i + chunk], axis=-1)
    return out


def hpss(mag: np.ndarray, k: int = 9) -> tuple[np.ndarray, np.ndarray]:
    """轻量谐波/打击分离，返回 (harmonic, percussive) 幅度谱。"""
    H = _median_axis_time(mag, k)
    P = _median_axis_freq(mag, k)
    h2 = H * H
    p2 = P * P
    mask = h2 / (h2 + p2 + 1e-9)
    return mag * mask, mag * (1.0 - mask)


def smooth_time(S: np.ndarray, k: int) -> np.ndarray:
    """沿时间轴（axis 0）做移动平均，支持 2D。"""
    if k <= 1 or S.size == 0:
        return S
    pad = k // 2
    Sp = np.pad(S, ((pad, pad), (0, 0)), mode="edge")
    acc = np.zeros_like(S)
    for i in range(k):
        acc += Sp[i:i + S.shape[0]]
    return (acc / k).astype(np.float32)


def moving_average(x: np.ndarray, k: int) -> np.ndarray:
    if k <= 1:
        return x
    pad = k // 2
    xp = np.pad(x, (pad, pad), mode="edge")
    ker = np.ones(k, dtype=np.float32) / k
    return np.convolve(xp, ker, mode="same")[pad:pad + len(x)].astype(np.float32)
