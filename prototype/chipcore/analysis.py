"""PixelTune 原型 — 音乐分析：显著度、音高追踪、节拍、调性、和弦、鼓点。"""
from __future__ import annotations

from dataclasses import dataclass, field

import numpy as np

from .dsp import (ANALYSIS_SR, HOP, MIDI_HI, MIDI_LO, N_FFT, N_PITCH, moving_average,
                  smooth_time, midi_hz)

FPS = ANALYSIS_SR / HOP  # 43.066 帧/秒


def frame_times(n_frames: int) -> np.ndarray:
    return np.arange(n_frames, dtype=np.float64) * HOP / ANALYSIS_SR


# --------------------------------------------------------------------------- #
# 音高显著度
# --------------------------------------------------------------------------- #
def harmonic_salience(logspec: np.ndarray,
                      weights: tuple[float, ...] = (1.0, 0.55, 0.40, 0.28, 0.20, 0.15),
                      octave_suppress: float = 0.20) -> np.ndarray:
    """logspec: (frames, N_PITCH) dB → 谐波求和显著度 (frames, N_PITCH)。"""
    S = np.zeros_like(logspec, dtype=np.float32)
    for h, w in enumerate(weights, start=1):
        shift = int(round(12.0 * np.log2(h)))
        if shift == 0:
            S += w * logspec
        else:
            S[:, :N_PITCH - shift] += w * logspec[:, shift:]
    # 抑制“低八度幽灵”：p 处刻意避开 p+12 的强谐波能量
    if octave_suppress > 0:
        h1 = np.zeros_like(S)
        h1[:, :-12] = np.maximum(S[:, 12:], 0.0)
        S = S - octave_suppress * h1
    S = smooth_time(S, 3) if S.size else S
    return S


# --------------------------------------------------------------------------- #
# Viterbi 单音音高追踪
# --------------------------------------------------------------------------- #
@dataclass
class PitchTrack:
    midi: np.ndarray          # 每帧音高，NaN = 静音
    salience: np.ndarray      # 每帧显著度 0..1
    confidence: float         # 0..1


def track_pitch(S: np.ndarray, pitch_lo: int = 36, pitch_hi: int = 96,
                rest_cost: float = 0.55, lam_step: float = 0.35,
                lam_jump: float = 0.8, onset_frames: np.ndarray | None = None,
                onset_relax: float = 0.3) -> PitchTrack:
    """在 (frames, N_PITCH) 显著度上做 Viterbi，返回逐帧音高（含 rest）。"""
    T = S.shape[0]
    a = max(0, pitch_lo - MIDI_LO)
    b = min(N_PITCH, pitch_hi - MIDI_LO + 1)
    obs = S[:, a:b].astype(np.float64)
    n_p = obs.shape[1]
    N = n_p + 1
    rest = n_p

    scale = np.percentile(obs, 95, axis=1, keepdims=True) + 1e-6
    e = -(obs / scale)                      # 最优音高约 -1，安静处 ~0

    idx = np.arange(n_p)
    dist = np.abs(idx[:, None] - idx[None, :])
    trans = lam_step * dist + lam_jump * ((dist > 2) & (dist != 12)).astype(np.float64)
    trans_full = np.full((N, N), 0.2, dtype=np.float64)
    trans_full[:n_p, :n_p] = trans

    cost = np.empty((T, N), dtype=np.float64)
    back = np.empty((T, N), dtype=np.int16)
    cost[0, :n_p] = e[0]
    cost[0, rest] = -rest_cost
    back[0] = 0

    for t in range(1, T):
        prev = cost[t - 1]
        M = prev[:, None] + trans_full
        b_idx = np.argmin(M, axis=0)
        back[t] = b_idx
        cost[t] = M[b_idx, np.arange(N)] + np.append(e[t], -rest_cost)

    states = np.empty(T, dtype=np.int16)
    states[-1] = int(np.argmin(cost[-1]))
    for t in range(T - 1, 0, -1):
        states[t - 1] = back[t, states[t]]

    midi = np.full(T, np.nan, dtype=np.float64)
    voiced = states != rest
    midi[voiced] = states[voiced] + MIDI_LO + a

    # 置信度：被选音高的归一化显著度均值（相对每帧最强）
    best = np.max(obs, axis=1)
    chosen = np.where(voiced, obs[np.arange(T), np.clip(states, 0, n_p - 1)], 0.0)
    conf = float(np.mean(chosen / (best + 1e-6))) if T else 0.0
    return PitchTrack(midi=midi, salience=np.abs(e[np.arange(T), np.clip(states, 0, n_p - 1)]),
                      confidence=conf)


def smooth_pitch(midi: np.ndarray, k: int = 5) -> np.ndarray:
    """滑窗众数滤波：对颤音/抖动稳健（比中值更少造成半音偏移）。"""
    out = midi.copy()
    half = k // 2
    T = len(midi)
    for t in range(T):
        if np.isnan(midi[t]):
            out[t] = np.nan
            continue
        seg = midi[max(0, t - half):t + half + 1]
        seg = seg[~np.isnan(seg)]
        if len(seg) == 0:
            out[t] = np.nan
            continue
        vals, counts = np.unique(np.round(seg), return_counts=True)
        # 与当前帧更接近的候选优先（避免边缘偏移）
        score = counts - 0.15 * np.abs(vals - midi[t])
        out[t] = vals[int(np.argmax(score))]
    return out


def fill_octave_doubling(midi: np.ndarray) -> np.ndarray:
    """去掉 12 半音的整段倍频跳变（旋律常见的八度误判）。"""
    out = midi.copy()
    T = len(out)
    last = np.nan
    for t in range(T):
        if np.isnan(out[t]):
            continue
        if not np.isnan(last) and abs(out[t] - last - 12) < 0.5:
            # 只在后续继续维持时才切换
            nxt = out[t:t + 6]
            nxt = nxt[~np.isnan(nxt)]
            if len(nxt) >= 4 and np.median(nxt) - last > 6:
                out[t:t + 6] = np.where(np.isnan(out[t:t + 6]), np.nan, out[t:t + 6] - 12)
        last = out[t]
    return out


# --------------------------------------------------------------------------- #
# Onset / Tempo / Beat
# --------------------------------------------------------------------------- #
def onset_envelope(mag: np.ndarray, sr: int = ANALYSIS_SR, n_fft: int = N_FFT,
                   fmin: float = 30.0, fmax: float = 8000.0) -> np.ndarray:
    freqs = np.fft.rfftfreq(n_fft, 1.0 / sr)
    band = (freqs >= fmin) & (freqs <= fmax)
    # 增益归一化：使包络与原曲音量无关（否则 tempo 估计会随电平漂移）
    ref = float(np.percentile(mag, 99)) + 1e-9
    M = np.log1p(mag[:, band].astype(np.float64) / ref * 10.0)
    flux = np.maximum(0.0, np.diff(M, axis=0, prepend=M[:1, :]))
    O = flux.sum(axis=1)
    O = np.maximum(0.0, O - moving_average(O.astype(np.float32), 21))
    O -= O.min()
    denom = np.max(O) + 1e-9
    return (O / denom).astype(np.float32)


@dataclass
class TempoInfo:
    bpm: float
    confidence: float
    beat_times: np.ndarray = field(default_factory=lambda: np.zeros(0))


def estimate_tempo(O: np.ndarray, fps: float = FPS,
                   bpm_range: tuple[float, float] = (60.0, 200.0)) -> tuple[float, float]:
    """自相关梳状评分 + 抛物线插值 + 节拍强度验证。

    返回 (bpm, confidence)。confidence 为最优候选相对次优候选的区分度。
    """
    n = len(O)
    if n < 8:
        return 120.0, 0.0
    # 轻度平滑：抑制颤音（5Hz 左右）引起的能量调制，避免倍频误判
    O = moving_average(O, 5)
    x = O.astype(np.float64) - O.mean()
    spec = np.fft.rfft(x, 2 * n)
    ac = np.fft.irfft(spec * np.conj(spec))[:n]
    ac /= (ac[0] + 1e-12)

    def ac_at(lag: float) -> float:
        if lag < 0 or lag >= n - 1:
            return 0.0
        i = int(np.floor(lag))
        f = lag - i
        return float(ac[i] * (1 - f) + ac[i + 1] * f)

    lo_lag = max(2, int(fps * 60.0 / bpm_range[1]))
    hi_lag = min(n - 2, int(fps * 60.0 / bpm_range[0]) + 1)
    cands: list[tuple[float, float]] = []
    for lag_i in range(lo_lag, hi_lag + 1):
        if ac[lag_i] < ac[lag_i - 1] or ac[lag_i] < ac[lag_i + 1]:
            continue
        denom = ac[lag_i - 1] - 2 * ac[lag_i] + ac[lag_i + 1]
        d = 0.5 * (ac[lag_i - 1] - ac[lag_i + 1]) / denom if abs(denom) > 1e-12 else 0.0
        lag = lag_i + float(np.clip(d, -0.5, 0.5))
        bpm = 60.0 * fps / lag
        if not (bpm_range[0] <= bpm <= bpm_range[1]):
            continue
        comb = sum(ac_at(lag * k) / k for k in range(1, 5))
        prior = float(np.exp(-0.5 * (np.log2(bpm / 120.0) / 0.75) ** 2))
        cands.append((comb * prior, bpm))
    if not cands:
        return 120.0, 0.0
    cands.sort(reverse=True)

    scored: list[tuple[float, float]] = []
    for comb_score, bpm in cands[:5]:
        beats = track_beats(O, bpm, fps)
        if len(beats) < 4:
            continue
        strength = float(np.mean(O[beats]))
        score = strength * (bpm / 120.0) ** 0.35 + 0.15 * comb_score
        scored.append((score, bpm))
    if not scored:
        return cands[0][1], 0.2
    scored.sort(reverse=True)
    best_score, best_bpm = scored[0]
    runner = scored[1][0] if len(scored) > 1 else 0.0
    conf = float(np.clip((best_score - runner) / (abs(best_score) + 1e-9) * 2.0, 0.0, 1.0))
    return float(best_bpm), conf


def track_beats(O: np.ndarray, bpm: float, fps: float = FPS,
                alpha: float = 100.0) -> np.ndarray:
    """Ellis 动态规划节拍追踪，返回节拍帧号。"""
    if bpm <= 0 or len(O) == 0:
        return np.zeros(0, dtype=np.int64)
    period = 60.0 * fps / bpm
    lo = max(1, int(round(period * 0.5)))
    hi = max(lo + 1, int(round(period * 2.0)))
    T = len(O)
    cum = np.array(O, dtype=np.float64)
    back = -np.ones(T, dtype=np.int64)
    logp = np.log(np.arange(1, hi + 1) / period)
    penalty = alpha * logp ** 2
    for t in range(lo, T):
        a = max(0, t - hi)
        b = t - lo + 1
        cand = np.arange(a, b)
        sc = cum[cand] - penalty[t - cand - 1]
        j = int(np.argmax(sc))
        cum[t] = O[t] + sc[j]
        back[t] = cand[j]
    # 局部极大值作为终点候选
    tail = cum[int(max(0, T - 2 * period)):]
    end = int(max(0, T - 2 * period) + np.argmax(tail))
    beats = [end]
    while back[beats[-1]] >= 0:
        beats.append(int(back[beats[-1]]))
    beats = np.array(beats[::-1], dtype=np.int64)
    # 回推前两个节拍，避免开头漏拍
    if len(beats) >= 2:
        step = beats[1] - beats[0]
        pre = []
        t = beats[0] - step
        while t >= 0:
            pre.append(int(t))
            t -= step
        if pre:
            beats = np.array(pre[::-1] + beats.tolist(), dtype=np.int64)
    return beats


# --------------------------------------------------------------------------- #
# 调性 / 和弦
# --------------------------------------------------------------------------- #
KRUMHANSL_MAJOR = np.array([6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88])
KRUMHANSL_MINOR = np.array([6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17])

NOTE_NAMES = ["C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"]


def chroma_from_logspec(logspec: np.ndarray, lo: int = 48, hi: int = 84,
                        weights: np.ndarray | None = None) -> np.ndarray:
    a = lo - MIDI_LO
    b = hi - MIDI_LO + 1
    lin = 10.0 ** (logspec[:, a:b] / 20.0)
    if weights is not None:
        lin = lin * weights[None, :]
    chroma = np.zeros((logspec.shape[0], 12), dtype=np.float64)
    for i in range(b - a):
        chroma[:, (lo + i) % 12] += lin[:, i]
    return chroma


def detect_key(chroma: np.ndarray) -> tuple[int, str, float]:
    prof = chroma.sum(axis=0)
    if prof.sum() <= 0:
        return 0, "major", 0.0
    prof = prof / prof.sum()
    best = (-1e9, 0, "major")
    for root in range(12):
        for name, tmpl in (("major", KRUMHANSL_MAJOR), ("minor", KRUMHANSL_MINOR)):
            t = np.roll(tmpl, root)
            t = t / t.sum()
            sc = float(np.corrcoef(prof, t)[0, 1])
            if sc > best[0]:
                best = (sc, root, name)
    return best[1], best[2], float(best[0])


@dataclass
class Chord:
    root: int          # 0..11
    quality: str       # "maj" | "min" | ""
    start_beat: int
    end_beat: int
    confidence: float


MAJ_TEMPLATE = np.array([1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0])
MIN_TEMPLATE = np.array([1.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0])


def detect_chords(beat_chroma: np.ndarray, switch_penalty: float = 0.15) -> list[Chord]:
    """beat_chroma: (n_beats, 12)。返回逐拍和弦（做一阶平滑）。"""
    n = beat_chroma.shape[0]
    if n == 0:
        return []
    norms = beat_chroma / (np.linalg.norm(beat_chroma, axis=1, keepdims=True) + 1e-9)
    templates = []
    for root in range(12):
        for quality, tpl in (("maj", MAJ_TEMPLATE), ("min", MIN_TEMPLATE)):
            t = np.roll(tpl, root)
            t = t / (np.linalg.norm(t) + 1e-9)
            templates.append((root, quality, t))
    sims = np.stack([norms @ t for _, _, t in templates], axis=1)  # (n, 24)

    prev = np.argmax(sims[0])
    seq = [prev]
    for t in range(1, n):
        s = sims[t].copy()
        s[prev] += switch_penalty
        cur = int(np.argmax(s))
        seq.append(cur)
        prev = cur

    chords: list[Chord] = []
    start = 0
    for t in range(1, n + 1):
        if t == n or seq[t] != seq[start]:
            root, quality, _ = templates[seq[start]]
            conf = float(np.mean(sims[start:t, seq[start]]))
            chords.append(Chord(root, quality, start, t, conf))
            start = t
    return chords


# --------------------------------------------------------------------------- #
# 鼓点
# --------------------------------------------------------------------------- #
@dataclass
class DrumHit:
    time: float
    kind: str      # "kick" | "snare" | "hat"
    velocity: float


def detect_drums(perc_mag: np.ndarray, mag: np.ndarray, sr: int = ANALYSIS_SR,
                 n_fft: int = N_FFT) -> list[DrumHit]:
    freqs = np.fft.rfftfreq(n_fft, 1.0 / sr)
    low = (freqs >= 30) & (freqs < 150)
    mid = (freqs >= 150) & (freqs < 1200)
    high = freqs >= 5000

    P = np.log1p(perc_mag.astype(np.float64) * 10.0)
    flux = np.maximum(0.0, np.diff(P, axis=0, prepend=P[:1, :])).sum(axis=1)
    flux = np.maximum(0.0, flux - moving_average(flux.astype(np.float32), 9))
    if flux.max() <= 0:
        return []
    flux = flux / flux.max()

    # 自适应峰值
    w = 9
    local_mean = moving_average(flux.astype(np.float32), 2 * w + 1).astype(np.float64)
    local_dev = np.sqrt(np.maximum(0.0, moving_average((flux - local_mean) ** 2, 33))).astype(np.float64)
    thr = local_mean + 1.5 * local_dev
    min_gap = int(0.06 * FPS)

    hits: list[DrumHit] = []
    last = -min_gap
    mag_db = mag.astype(np.float64)
    for t in range(1, len(flux) - 1):
        if flux[t] < thr[t] or flux[t] < 0.08:
            continue
        if flux[t] < flux[t - 1] or flux[t] < flux[t + 1]:
            continue
        if t - last < min_gap:
            continue
        last = t
        e_low = float(mag_db[t, low].mean())
        e_mid = float(mag_db[t, mid].mean())
        e_high = float(mag_db[t, high].mean())
        total = e_low + e_mid + e_high + 1e-9
        if e_low / total > 0.55 or e_low > 2.2 * (e_mid + 1e-9):
            kind = "kick"
        elif e_high / total > 0.45:
            kind = "hat"
        else:
            kind = "snare"
        hits.append(DrumHit(time=float(frame_times(len(flux))[t]),
                            kind=kind,
                            velocity=float(min(1.0, flux[t] / (thr[t] + 1e-9) * 0.5))))
    return hits
