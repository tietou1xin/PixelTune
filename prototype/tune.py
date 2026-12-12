"""调参辅助：帧级别比较音高轨迹与真值，快速评估算法参数。"""
from __future__ import annotations

import json
import os
import sys

import numpy as np

sys.path.insert(0, os.path.dirname(__file__))

from chipcore import dsp  # noqa: E402
from chipcore.analysis import (FPS, harmonic_salience, smooth_pitch,
                               track_pitch)  # noqa: E402

DATA = os.path.join(os.path.dirname(__file__), "testdata")
NAMES = ["piano_simple", "pop_song", "edm", "rock", "vocal", "complex"]


def gt_pitch_series(truth: dict, n_frames: int) -> np.ndarray:
    times = np.arange(n_frames) / FPS
    out = np.full(n_frames, np.nan)
    for nt in truth["melody"]:
        m = (times >= nt["start"]) & (times < nt["start"] + nt["dur"])
        out[m] = nt["pitch"]
    return out


def score(track_midi: np.ndarray, gt: np.ndarray) -> dict:
    active = ~np.isnan(gt)
    if not active.any():
        return {"exact": 0, "pc": 0, "oct": 0, "silent": 0, "n": 0}
    det = track_midi[active]
    g = gt[active]
    has = ~np.isnan(det)
    delta = det - g
    exact = np.sum(has & (np.abs(delta) < 0.5))
    octave = np.sum(has & (np.abs(delta) >= 0.5) & (np.abs((delta + 6) % 12 - 6) < 0.5))
    pc = exact + octave
    n = int(active.sum())
    return {"exact": exact / n, "pc": pc / n, "oct": octave / n,
            "silent": float(np.sum(~has)) / n, "n": n}


_CACHE: dict[str, tuple] = {}


def prepare(name: str):
    if name in _CACHE:
        return _CACHE[name]
    truth = json.load(open(os.path.join(DATA, f"{name}.json")))
    x, sr = dsp.read_wav(os.path.join(DATA, f"{name}.wav"))
    if sr != dsp.ANALYSIS_SR:
        x = dsp.resample(x, sr, dsp.ANALYSIS_SR)
    mag = dsp.stft_mag(x)
    harm, perc = dsp.hpss(mag)
    ls = dsp.log_spec(harm)
    _CACHE[name] = (truth, ls, mag, perc)
    return _CACHE[name]


def _norm(A: np.ndarray) -> np.ndarray:
    mn = A.min(axis=1, keepdims=True)
    mx = A.max(axis=1, keepdims=True)
    return ((A - mn) / (mx - mn + 1e-6)).astype(np.float32)


def make_salience(ls: np.ndarray, oct_suppress: float = 0.2, peak_w: float = 0.0) -> np.ndarray:
    S = harmonic_salience(ls, octave_suppress=oct_suppress)
    S = _norm(S)
    if peak_w > 0:
        L = ls
        prom = np.maximum(0.0, L - np.maximum(np.roll(L, 1, axis=1), np.roll(L, -1, axis=1)))
        S = (1.0 - peak_w) * S + peak_w * _norm(prom)
    return S


def evaluate_config(cfg: dict, verbose: bool = True) -> dict:
    tot = {"exact": 0.0, "pc": 0.0, "silent": 0.0, "n": 0}
    rows = []
    for name in NAMES:
        truth, ls, mag, perc = prepare(name)
        S = make_salience(ls, cfg.get("oct_suppress", 0.2), cfg.get("peak_w", 0.0))
        tr = track_pitch(S, cfg.get("lo", 36), cfg.get("hi", 96),
                         rest_cost=cfg.get("rest_cost", 0.55),
                         lam_step=cfg.get("lam_step", 0.35),
                         lam_jump=cfg.get("lam_jump", 0.8))
        tr.midi = smooth_pitch(tr.midi, cfg.get("smooth", 5))
        gt = gt_pitch_series(truth, len(tr.midi))
        sc = score(tr.midi, gt)
        rows.append((name, sc))
        tot["exact"] += sc["exact"] * sc["n"]
        tot["pc"] += sc["pc"] * sc["n"]
        tot["silent"] += sc["silent"] * sc["n"]
        tot["n"] += sc["n"]
    agg = {k: (tot[k] / max(1, tot["n"])) for k in ("exact", "pc", "silent")}
    if verbose:
        print(f"{cfg}  => exact {agg['exact']*100:5.1f}%  pc {agg['pc']*100:5.1f}%  "
              f"silent {agg['silent']*100:4.1f}%")
        for n, sc in rows:
            print(f"    {n:14s} exact {sc['exact']*100:5.1f}%  pc {sc['pc']*100:5.1f}%  "
                  f"oct {sc['oct']*100:4.1f}%  silent {sc['silent']*100:4.1f}%")
    return agg


if __name__ == "__main__":
    import itertools
    base = {"oct_suppress": 0.2}
    print("== baseline =="); evaluate_config(base)
    print("\n== octave suppress 0 =="); evaluate_config({"oct_suppress": 0.0})
    for pw in (0.3, 0.45, 0.6):
        print(f"\n== peak_w {pw} =="); evaluate_config({"oct_suppress": 0.0, "peak_w": pw})
    print("\n== peak_w .45, lo 48 =="); evaluate_config({"oct_suppress": 0.0, "peak_w": 0.45, "lo": 48})
    print("\n== peak_w .45, rest .45 =="); evaluate_config({"oct_suppress": 0.0, "peak_w": 0.45, "rest_cost": 0.45})
