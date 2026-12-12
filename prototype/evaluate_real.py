"""真实音乐评测：比较原曲与被转换的 8-bit 输出的客观指标。

用法：
    python3 evaluate_real.py dist/real_satie_nes.wav prototype/testdata/real/satie_mono.wav
"""
from __future__ import annotations

import os
import sys

import numpy as np

sys.path.insert(0, os.path.dirname(__file__))

from chipcore import dsp  # noqa: E402
from chipcore.analysis import chroma_from_logspec, detect_key, estimate_tempo, onset_envelope  # noqa: E402
from chipcore.analysis import NOTE_NAMES  # noqa: E402


def analyse(path: str) -> dict:
    x, sr = dsp.read_wav(path)
    if sr != dsp.ANALYSIS_SR:
        x = dsp.resample(x, sr, dsp.ANALYSIS_SR)
    mag = dsp.stft_mag(x)
    harm, perc = dsp.hpss(mag)
    ls = dsp.log_spec(harm)
    chroma = chroma_from_logspec(ls, 48, 84)
    onset = onset_envelope(mag)
    bpm, _ = estimate_tempo(onset)
    root, mode, conf = detect_key(chroma)
    peak = float(np.max(np.abs(x)))
    return {
        "x": x, "sr": dsp.ANALYSIS_SR, "chroma": chroma, "bpm": bpm,
        "key": f"{NOTE_NAMES[root]} {mode}", "key_conf": conf,
        "peak": peak, "duration": len(x) / dsp.ANALYSIS_SR,
    }


def pc_profile(chroma: np.ndarray) -> np.ndarray:
    p = chroma.sum(axis=0)
    return p / (p.sum() + 1e-9)


def main() -> None:
    if len(sys.argv) < 3:
        print(__doc__)
        return
    out_path, ref_path = sys.argv[1], sys.argv[2]
    a = analyse(ref_path)
    b = analyse(out_path)

    n = min(len(a["chroma"]), len(b["chroma"]))
    ca, cb = a["chroma"][:n], b["chroma"][:n]
    # 逐帧相关（去均值）
    ca = (ca - ca.mean(0)) / (ca.std(0) + 1e-9)
    cb = (cb - cb.mean(0)) / (cb.std(0) + 1e-9)
    frame_corr = float(np.mean(np.sum(ca * cb, axis=1) / 12))

    pa, pb = pc_profile(a["chroma"]), pc_profile(b["chroma"])
    hist_corr = float(np.corrcoef(pa, pb)[0, 1])

    print(f"原曲      : {ref_path}")
    print(f"  BPM {a['bpm']:.1f}  调性 {a['key']} ({a['key_conf']:.2f})  时长 {a['duration']:.1f}s  峰值 {a['peak']:.3f}")
    print(f"8-bit 输出: {out_path}")
    print(f"  BPM {b['bpm']:.1f}  调和 {b['key']} ({b['key_conf']:.2f})  时长 {b['duration']:.1f}s  峰值 {b['peak']:.3f}")
    print(f"  BPM 偏差      : {abs(a['bpm'] - b['bpm']) / a['bpm'] * 100:.1f}%")
    print(f"  音级分布相关  : {hist_corr:.3f}")
    print(f"  逐帧 chroma 相关: {frame_corr:.3f}")

    x = b["x"]
    print(f"  DC {np.mean(x):+.5f}  最大跳变 {np.max(np.abs(np.diff(x))):.3f}  削波 {bool(np.any(np.abs(x) >= 0.999))}")


if __name__ == "__main__":
    main()
