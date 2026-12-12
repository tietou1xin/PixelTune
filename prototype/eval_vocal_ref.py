"""用 Demucs 分离出的人声作为硬参考，量化引擎旋律的真实误差。

用法：
  python3 eval_vocal_ref.py <vocals.wav> <engine_melody.csv> [--range 55 84]
"""
from __future__ import annotations

import csv
import sys

import numpy as np

sys.path.insert(0, ".")

from chipcore import dsp  # noqa: E402
from chipcore.analysis import harmonic_salience, track_pitch, smooth_pitch  # noqa: E402
from chipcore.transcribe import segment_notes  # noqa: E402


def vocal_melody(path: str, lo: int = 55, hi: int = 84) -> list:
    x, sr = dsp.read_wav(path)
    if sr != dsp.ANALYSIS_SR:
        x = dsp.resample(x, sr, dsp.ANALYSIS_SR)
    mag = dsp.stft_mag(x)
    harm, _ = dsp.hpss(mag)
    ls = dsp.log_spec(harm)
    ls2 = ls.copy()
    ls2[:, : lo - 21] -= 20  # 人声里残余的低频再压一档
    S = harmonic_salience(ls2)
    db = 20 * np.log10(mag.sum(1) + 1e-9)
    tr = track_pitch(S, lo, hi, lam_step=0.45, rest_cost=0.65)
    tr.midi = smooth_pitch(tr.midi, 5)
    return segment_notes(tr, db, min_dur=0.08)


def load_engine_csv(path: str) -> list:
    out = []
    with open(path) as f:
        for r in csv.DictReader(f):
            out.append((float(r["start_sec"]), float(r["dur_sec"]), int(r["midi"])))
    return out


def compare(ref_notes, eng) -> dict:
    ref = [(n.start, n.dur, n.pitch) for n in ref_notes]
    ok = covered = 0
    for a, b, c in eng:
        cand = [(s, d, p) for (s, d, p) in ref
                if min(a + b, s + d) - max(a, s) > 0.3 * b]
        if not cand:
            continue
        covered += 1
        if any((p - c) % 12 == 0 for (s, d, p) in cand):
            ok += 1
    cov = sum(1 for (s, d, p) in ref
              if any(min(s + d, a + b) - max(s, a) > 0.3 * d for (a, b, c) in eng))
    return {
        "engine_notes": len(eng),
        "vocal_notes": len(ref),
        "covered": covered,
        "agree": ok,
        "agree_rate": round(ok / max(1, covered) * 100, 1),
        "coverage": round(cov / max(1, len(ref)) * 100, 1),
    }


if __name__ == "__main__":
    vocals, csv_path = sys.argv[1], sys.argv[2]
    lo, hi = (int(sys.argv[sys.argv.index("--range") + 1]),
              int(sys.argv[sys.argv.index("--range") + 2])) if "--range" in sys.argv else (55, 84)
    ref = vocal_melody(vocals, lo, hi)
    eng = load_engine_csv(csv_path)
    print(f"人声参考 {len(ref)} 音符；引擎 {len(eng)} 音符")
    print(compare(ref, eng))
    print("前 15 个参考音:", [(round(n.start, 2), n.pitch) for n in ref[:15]])
