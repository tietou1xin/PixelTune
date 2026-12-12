"""旋律提取调参台：在真实歌曲上比较不同策略，同时回归合成集准确率。

指标（真实歌曲没有人工标注，用可解释的代理指标）：
  * notes/s        音符密度（人声通常 1.5–3.5）
  * mean_step      相邻音符平均音程（旋律通常小，跳进少）
  * small_step     音程 ≤2 半音的比例（越高越像人声）
  * in_vocal_band  落在 55–84（G3–C6）的比例
  * mid_explain    所选音高对 200–2000Hz 频带谱峰的“解释度”
  * contrast       所选音高显著度 / 每帧最强显著度
"""
from __future__ import annotations

import json
import os
import sys

import numpy as np

sys.path.insert(0, os.path.dirname(__file__))

from chipcore import dsp  # noqa: E402
from chipcore.analysis import (FPS, harmonic_salience, smooth_pitch,  # noqa: E402
                                track_pitch)
from chipcore.transcribe import segment_notes  # noqa: E402
from tune import NAMES, _norm, evaluate_config, gt_pitch_series, score  # noqa: E402

REAL = "/tmp/pt/gem_ref.wav"


# --------------------------------------------------------------------------- #
def mid_band_peaks(ls: np.ndarray, lo: int = 55, hi: int = 91, top: int = 6) -> np.ndarray:
    """每帧 200–2000Hz 内最强的几个半音（作为“人声候选”）。"""
    a, b = lo - 21, hi - 21 + 1
    band = ls[:, a:b]
    idx = np.argsort(band, axis=1)[:, -top:]
    return idx + a + 21  # 转成 MIDI 音高


def mid_explain(S: np.ndarray, ls: np.ndarray, midi: np.ndarray) -> float:
    """所选音高（含 2/3/4 次谐波）覆盖了多少中频强峰。"""
    peaks = mid_band_peaks(ls)
    total = 0.0
    frames = 0
    for t in range(len(midi)):
        p = midi[t]
        if np.isnan(p):
            continue
        p = int(round(p))
        harm = {p, p + 12, p + 19, p + 24}
        hit = sum(1 for q in peaks[t] if int(q) in harm)
        total += hit / peaks.shape[1]
        frames += 1
    return total / max(1, frames)


def song_metrics(path: str, S: np.ndarray, ls: np.ndarray, midi: np.ndarray,
                 notes) -> dict:
    valid = [n for n in notes if 0 <= n.pitch <= 127]
    steps = [abs(valid[i].pitch - valid[i - 1].pitch) for i in range(1, len(valid))]
    in_band = np.mean([55 <= n.pitch <= 84 for n in valid]) if valid else 0.0
    voiced = np.array([p for p in midi if not np.isnan(p)])
    conf = 0.0
    if len(voiced):
        # 对比度：所选音高的显著度 / 帧内最大显著度
        vals = []
        for t in range(len(midi)):
            p = midi[t]
            if np.isnan(p):
                continue
            row = S[t]
            vals.append(row[int(round(p)) - 21] / (row.max() + 1e-6))
        conf = float(np.mean(vals)) if vals else 0.0
    return {
        "notes_per_s": round(len(valid) / (len(midi) / FPS), 2),
        "mean_step": round(float(np.mean(steps)) if steps else 0.0, 2),
        "small_step": round(float(np.mean([s <= 2 for s in steps])) if steps else 0.0, 2),
        "in_vocal_band": round(float(in_band), 2),
        "mid_explain": round(mid_explain(S, ls, midi), 2),
        "contrast": round(conf, 2),
    }


# --------------------------------------------------------------------------- #
def soft_prior(S: np.ndarray, center: float = 70.0, sigma: float = 9.0,
               weight: float = 0.25) -> np.ndarray:
    p = np.arange(S.shape[1]) + 21
    g = np.exp(-0.5 * ((p - center) / sigma) ** 2).astype(np.float32)
    return S + weight * g[None, :]


def attenuate_to_bass(ls: np.ndarray, amount: float = 12.0) -> np.ndarray:
    out = ls.copy()
    out[:, : 55 - 21] -= amount
    return out


def build_salience(ls: np.ndarray, bass_atten: float = 0.0, flux_w: float = 0.0,
                   octave_suppress: float = 0.2) -> np.ndarray:
    src = ls
    if bass_atten > 0:
        src = ls.copy()
        # 低频（<150Hz，MIDI 55 以下）衰减，减少贝斯谐波对旋律的污染
        src[:, : 55 - 21] -= bass_atten
    S = _norm(harmonic_salience(src, octave_suppress=octave_suppress))
    if flux_w > 0:
        F = np.maximum(0.0, np.diff(ls, axis=0, prepend=ls[:1]))
        F = _norm(dsp.smooth_time(F, 3))
        S = (1 - flux_w) * S + flux_w * F
    return S


def run_variant(name: str, *, lo: int, hi: int, bass_atten: float = 0.0,
                flux_w: float = 0.0, octave_suppress: float = 0.2,
                rest_cost: float = 0.55, lam_step: float = 0.35,
                lam_jump: float = 0.8, smooth: int = 5) -> dict:
    """在真实歌曲上跑一遍，并在 6 首合成曲上回归准确率。"""
    x, sr = dsp.read_wav(REAL)
    if sr != dsp.ANALYSIS_SR:
        x = dsp.resample(x, sr, dsp.ANALYSIS_SR)
    mag = dsp.stft_mag(x)
    harm, _ = dsp.hpss(mag)
    ls = dsp.log_spec(harm)
    db = 20 * np.log10(mag.sum(1) + 1e-9)
    S = build_salience(ls, bass_atten, flux_w, octave_suppress)
    tr = track_pitch(S, lo, hi, rest_cost=rest_cost, lam_step=lam_step, lam_jump=lam_jump)
    tr.midi = smooth_pitch(tr.midi, smooth)
    notes = segment_notes(tr, db)
    m = song_metrics(REAL, S, ls, tr.midi, notes)

    # 合成集回归（用同一套参数）
    tot_exact = tot_n = 0
    per = []
    for tn in NAMES:
        truth = json.load(open(os.path.join(os.path.dirname(__file__), "testdata", f"{tn}.json")))
        tx, tsr = dsp.read_wav(os.path.join(os.path.dirname(__file__), "testdata", f"{tn}.wav"))
        if tsr != dsp.ANALYSIS_SR:
            tx = dsp.resample(tx, tsr, dsp.ANALYSIS_SR)
        tmag = dsp.stft_mag(tx)
        tharm, _ = dsp.hpss(tmag)
        tls = dsp.log_spec(tharm)
        tS = build_salience(tls, bass_atten, flux_w, octave_suppress)
        ttr = track_pitch(tS, lo, hi, rest_cost=rest_cost, lam_step=lam_step, lam_jump=lam_jump)
        ttr.midi = smooth_pitch(ttr.midi, smooth)
        sc = score(ttr.midi, gt_pitch_series(truth, len(ttr.midi)))
        tot_exact += sc["exact"] * sc["n"]
        tot_n += sc["n"]
        per.append((tn[:5], round(sc["exact"] * 100)))
    m["synth_exact"] = round(tot_exact / max(1, tot_n) * 100, 1)
    m["synth_per"] = per
    print(f"{name:34s} " + "  ".join(f"{k}={v}" for k, v in m.items() if k != "synth_per")
          + f"  synth={per}")
    return m


def run_custom(name: str, fn) -> dict:
    """通用：fn(ls, S) -> (midi, notes)"""
    x, sr = dsp.read_wav(REAL)
    if sr != dsp.ANALYSIS_SR:
        x = dsp.resample(x, sr, dsp.ANALYSIS_SR)
    mag = dsp.stft_mag(x)
    harm, _ = dsp.hpss(mag)
    ls = dsp.log_spec(harm)
    db = 20 * np.log10(mag.sum(1) + 1e-9)
    S = _norm(harmonic_salience(ls, octave_suppress=0.2))
    midi, notes = fn(ls, S, db)
    m = song_metrics(REAL, S, ls, midi, notes)
    # 合成集回归
    tot = n = 0
    per = []
    for tn in NAMES:
        truth = json.load(open(os.path.join(os.path.dirname(__file__), "testdata", f"{tn}.json")))
        tx, tsr = dsp.read_wav(os.path.join(os.path.dirname(__file__), "testdata", f"{tn}.wav"))
        if tsr != dsp.ANALYSIS_SR:
            tx = dsp.resample(tx, tsr, dsp.ANALYSIS_SR)
        tmag = dsp.stft_mag(tx)
        tharm, _ = dsp.hpss(tmag)
        tls = dsp.log_spec(tharm)
        tdb = 20 * np.log10(tmag.sum(1) + 1e-9)
        tS = _norm(harmonic_salience(tls, octave_suppress=0.2))
        tmidi, _ = fn(tls, tS, tdb)
        sc = score(tmidi, gt_pitch_series(truth, len(tmidi)))
        tot += sc["exact"] * sc["n"]
        n += sc["n"]
        per.append((tn[:5], round(sc["exact"] * 100)))
    m["synth_exact"] = round(tot / max(1, n) * 100, 1)
    print(f"{name:34s} " + "  ".join(f"{k}={v}" for k, v in m.items())
          + f"  synth={per}")
    return m


def octave_fix(midi, S, voiced_min: float = 0.0):
    out = midi.copy()
    T = len(out)
    for t in range(T):
        p = out[t]
        if np.isnan(p):
            continue
        i = int(round(p)) - 21
        cand = [i]
        for d in (-12, 12):
            j = i + d
            if 0 <= j < S.shape[1]:
                cand.append(j)
        # 选“基频+谐波”总能量最高的八度
        best, bestv = i, -1e9
        for j in cand:
            v = S[t, j]
            for h in (12, 19, 24):
                if j + h < S.shape[1]:
                    v += 0.4 * S[t, j + h]
            if v > bestv:
                best, bestv = j, v
        out[t] = best + 21
    return out


def background_removed(ls: np.ndarray, k: int = 65, strength: float = 0.7) -> np.ndarray:
    """减去 1.5s 滚动中值，抑制持续铺底/和弦，保留变化的旋律。"""
    from chipcore.dsp import _median_axis_time
    bg = _median_axis_time(ls, k)
    out = ls - strength * bg
    return out.astype(np.float32)


def note_octave_fix(notes, ls_spec, midi_track):
    """音符级八度校正：整体比较 p 与 p±12 的谐波能量，避免逐帧抖动。"""
    fixed = []
    for nt in notes:
        t0 = int(nt.start * FPS)
        t1 = max(t0 + 1, int((nt.start + nt.dur) * FPS))
        t1 = min(t1, len(midi_track))
        def score_pitch(p):
            v = 0.0
            for t in range(t0, t1):
                i = p - 21
                row = ls_spec[t]
                if 0 <= i < len(row):
                    v += row[i]
                    for h in (12, 19):
                        if i + h < len(row):
                            v += 0.35 * row[i + h]
            return v / max(1, t1 - t0)
        best_p, best_v = nt.pitch, score_pitch(nt.pitch)
        for d in (-12, 12):
            cand = nt.pitch + d
            if 40 <= cand <= 96:
                v = score_pitch(cand)
                if v > best_v * 1.15:
                    best_p, best_v = cand, v
        fixed.append(nt.__class__(best_p, nt.start, nt.dur, nt.velocity, nt.source))
    return fixed


if __name__ == "__main__":
    base = dict(lo=36, hi=96)
    run_variant("V0 current (36-96)", **base)
    run_variant("V1 vocal range (55-84)", lo=55, hi=84)
    run_variant("V2 range+bass atten", lo=55, hi=84, bass_atten=12)
    run_variant("V3 +flux 0.25", lo=55, hi=84, bass_atten=12, flux_w=0.25)
    run_variant("V4 +flux 0.4", lo=55, hi=84, bass_atten=12, flux_w=0.4)
    run_variant("V5 wider 48-88 +bass+flux", lo=48, hi=88, bass_atten=12, flux_w=0.25)
    run_variant("V6 55-84, bigger step penalty", lo=55, hi=84, bass_atten=12,
                flux_w=0.25, lam_step=0.55, lam_jump=1.2)

    def soft(ls, S, db):
        S2 = soft_prior(S, 70, 9, 0.25)
        tr = track_pitch(S2, 36, 96)
        tr.midi = smooth_pitch(tr.midi, 5)
        return tr.midi, segment_notes(tr, db)

    def twopass(ls, S, db):
        tr = track_pitch(S, 36, 96)
        tr.midi = smooth_pitch(tr.midi, 5)
        vals = tr.midi[~np.isnan(tr.midi)]
        med = float(np.median(vals)) if len(vals) else 70
        lo, hi = int(max(21, med - 14)), int(min(108, med + 14))
        S2 = soft_prior(S, med, 8, 0.2)
        tr2 = track_pitch(S2, lo, hi)
        tr2.midi = smooth_pitch(tr2.midi, 5)
        return tr2.midi, segment_notes(tr2, db)

    def soft_oct(ls, S, db):
        S2 = soft_prior(S, 70, 9, 0.25)
        tr = track_pitch(S2, 36, 96)
        tr.midi = smooth_pitch(octave_fix(smooth_pitch(tr.midi, 5), S2), 5)
        return tr.midi, segment_notes(tr, db)

    run_custom("V7 soft prior 70/9/0.25", soft)
    run_custom("V8 two-pass register", twopass)
    run_custom("V9 soft prior + octave fix", soft_oct)

    def bg(ls, S, db):
        ls2 = background_removed(ls)
        S2 = _norm(harmonic_salience(ls2, octave_suppress=0.2))
        tr = track_pitch(S2, 36, 96)
        tr.midi = smooth_pitch(tr.midi, 5)
        return tr.midi, segment_notes(tr, db)

    def bg_range(ls, S, db):
        ls2 = background_removed(ls)
        S2 = _norm(harmonic_salience(ls2, octave_suppress=0.2))
        tr = track_pitch(S2, 55, 84)
        tr.midi = smooth_pitch(tr.midi, 5)
        return tr.midi, segment_notes(tr, db)

    def range_oct(ls, S, db):
        ls2 = attenuate_to_bass(ls, 12)
        S2 = _norm(harmonic_salience(ls2, octave_suppress=0.2))
        tr = track_pitch(S2, 55, 84)
        tr.midi = smooth_pitch(tr.midi, 5)
        notes = segment_notes(tr, db)
        notes = note_octave_fix(notes, ls2, tr.midi)
        return tr.midi, notes

    run_custom("V10 background removal", bg)
    run_custom("V11 bg removal + 55-84", bg_range)
    run_custom("V12 55-84 + note octave fix", range_oct)
    run_variant("V13 55-84 + bass + flux .15", lo=55, hi=84, bass_atten=12, flux_w=0.15)
    run_variant("V16 55-84 + bass, continuity .5", lo=55, hi=84, bass_atten=12,
                lam_step=0.5, lam_jump=1.0)
