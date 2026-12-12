"""PixelTune 原型评测：旋律准确率、BPM、音频质量，输出 TEST_RESULTS.md。"""
from __future__ import annotations

import json
import os
import sys
import time

import numpy as np

sys.path.insert(0, os.path.dirname(__file__))

from chipcore import arrange, dsp  # noqa: E402
from chipcore.pipeline import convert  # noqa: E402

HERE = os.path.dirname(__file__)
DATA = os.path.join(HERE, "testdata")
OUTDIR = os.path.join(HERE, "out")
DOCS = os.path.join(HERE, "..", "docs")


def note_match_accuracy(gt: list[dict], det: list[dict]) -> dict:
    """把检测到的音符与真值音符做重叠匹配，返回多种准确率。"""
    if not gt:
        return {"exact": 0.0, "pc": 0.0, "octave": 0.0, "n": 0}
    exact = pc = oct_tol = 0
    used = 0
    for g in gt:
        g0, g1 = g["start"], g["start"] + g["dur"]
        best, best_ov = None, 0.0
        for d in det:
            ov = min(g1, d["start"] + d["dur"]) - max(g0, d["start"])
            if ov > best_ov:
                best, best_ov = d, ov
        if best is None or best_ov < 0.3 * g["dur"]:
            continue
        used += 1
        delta = best["pitch"] - g["pitch"]
        if delta == 0:
            exact += 1
        if delta % 12 == 0:
            pc += 1
            oct_tol += 1
        elif abs(delta) in (1, 2):
            pc += 1
    n = max(1, len(gt))
    return {"exact": exact / n, "pc": pc / n, "octave": oct_tol / n,
            "matched": used / n, "n": len(gt)}


def chroma_corr(orig: np.ndarray, conv: np.ndarray, sr_o: int, sr_c: int) -> float:
    """原曲与转换结果的 12 维 chroma 序列相关性（旋律可辨识度的客观代理）。"""
    def chroma_of(x: np.ndarray, sr: int) -> np.ndarray:
        if sr != dsp.ANALYSIS_SR:
            x = dsp.resample(x, sr, dsp.ANALYSIS_SR)
        mag = dsp.stft_mag(x)
        ls = dsp.log_spec(mag)
        from chipcore.analysis import chroma_from_logspec
        return dsp.smooth_time(chroma_from_logspec(ls, 48, 84).astype(np.float32), 5)

    a = chroma_of(orig, sr_o)
    b = chroma_of(conv, sr_c)
    n = min(len(a), len(b))
    if n < 4:
        return 0.0
    a, b = a[:n], b[:n]
    a = (a - a.mean(axis=0)) / (a.std(axis=0) + 1e-9)
    b = (b - b.mean(axis=0)) / (b.std(axis=0) + 1e-9)
    return float(np.mean(np.sum(a * b, axis=1) / 12.0))


def audio_checks(x: np.ndarray, sr: int, expected_dur: float) -> dict:
    peak = float(np.max(np.abs(x)))
    diff = float(np.max(np.abs(np.diff(x)))) if len(x) > 1 else 0.0
    freqs = np.fft.rfftfreq(len(x), 1 / sr)
    spec = np.abs(np.fft.rfft(x))
    total = spec.sum() + 1e-9
    hi = spec[freqs > 8000].sum() / total
    dc = float(np.mean(x))
    return {
        "peak_db": round(20 * np.log10(peak + 1e-9), 2),
        "max_step": round(diff, 3),
        "hf_ratio": round(float(hi), 4),
        "dc": round(dc, 5),
        "clipped": bool(np.any(np.abs(x) >= 0.999)),
        "dur_out": round(len(x) / sr, 2),
        "dur_err": round(abs(len(x) / sr - expected_dur), 2),
    }


def evaluate(name: str, style: str = "nes") -> dict:
    with open(os.path.join(DATA, f"{name}.json")) as f:
        truth = json.load(f)
    x, sr = dsp.read_wav(os.path.join(DATA, f"{name}.wav"))
    params = arrange.ArrangeParams(style=style, complexity=0.55, melody_retention=0.85)
    os.makedirs(OUTDIR, exist_ok=True)
    out = os.path.join(OUTDIR, f"{name}.{style}.wav")

    t0 = time.time()
    res = convert(x, sr, params, out, verbose=False)
    elapsed = time.time() - t0

    det = [n.as_dict() for n in res.events.melody]
    acc = note_match_accuracy(truth["melody"], det)
    bpm_err = abs(res.diagnostics.bpm - truth["bpm"]) / truth["bpm"]
    conv, csr = dsp.read_wav(out)
    checks = audio_checks(conv, csr, truth["duration"])
    cc = chroma_corr(x, conv, sr, csr)
    diag = res.diagnostics.as_dict()

    return {
        "name": name, "style": style, "bpm_true": truth["bpm"],
        "bpm_det": round(diag["bpm"], 1), "bpm_err": round(bpm_err, 4),
        "melody_exact": round(acc["exact"], 3), "melody_pc": round(acc["pc"], 3),
        "melody_matched": round(acc["matched"], 3),
        "melody_conf": diag["melody_conf"], "chroma_corr": round(cc, 3),
        "elapsed_s": round(elapsed, 2), "audio": checks,
        "channels": diag["channels"], "warnings": diag["warnings"],
        "key": diag["key"], "key_true": truth["key"],
        "notes_det": diag["melody_notes"], "notes_true": len(truth["melody"]),
    }


def to_markdown(rows: list[dict], extra: str = "") -> str:
    lines = ["# PixelTune — 转换质量测试记录", "",
             f"> 生成时间：{time.strftime('%Y-%m-%d %H:%M')} · 引擎：prototype/chipcore",
             "", "## 汇总", "",
             "| 曲目 | BPM 真值 | BPM 识别 | 误差 | 旋律精确 | 旋律同音级 | 匹配率 | chroma 相关 | 耗时 |",
             "| --- | --- | --- | --- | --- | --- | --- | --- | --- |"]
    for r in rows:
        lines.append(
            f"| {r['name']} | {r['bpm_true']} | {r['bpm_det']} | {r['bpm_err']*100:.1f}% | "
            f"{r['melody_exact']*100:.1f}% | {r['melody_pc']*100:.1f}% | "
            f"{r['melody_matched']*100:.0f}% | {r['chroma_corr']:.3f} | {r['elapsed_s']}s |")
    lines += ["", "## 音频检查", "",
              "| 曲目 | 峰值 dBFS | 最大样本跳变 | >8kHz 能量比 | DC | 削波 | 时长误差 |",
              "| --- | --- | --- | --- | --- | --- | --- |"]
    for r in rows:
        a = r["audio"]
        lines.append(f"| {r['name']} | {a['peak_db']} | {a['max_step']} | {a['hf_ratio']*100:.2f}% | "
                     f"{a['dc']} | {'⚠️ 是' if a['clipped'] else '否'} | {a['dur_err']}s |")
    lines += ["", "## 诊断", ""]
    for r in rows:
        lines.append(f"- **{r['name']}**：调性 {r['key']}（真值 {r['key_true']}），"
                     f"旋律音符 {r['notes_det']}/{r['notes_true']}，"
                     f"旋律置信度 {r['melody_conf']}，声道分布 {r['channels']}"
                     + (f"，警告 {r['warnings']}" if r["warnings"] else ""))
    if extra:
        lines += ["", extra]
    return "\n".join(lines) + "\n"


def main() -> None:
    names = sys.argv[1:] or ["piano_simple", "pop_song", "edm", "rock", "vocal", "complex"]
    rows = []
    for n in names:
        try:
            r = evaluate(n)
            rows.append(r)
            print(f"{n:14s} bpm {r['bpm_det']:6.1f} ({r['bpm_err']*100:4.1f}%)  "
                  f"melody exact {r['melody_exact']*100:5.1f}%  pc {r['melody_pc']*100:5.1f}%  "
                  f"corr {r['chroma_corr']:.3f}  {r['elapsed_s']}s")
        except Exception as e:  # noqa: BLE001
            print(f"{n}: FAILED {type(e).__name__}: {e}")
            import traceback
            traceback.print_exc()
    if rows:
        md = to_markdown(rows)
        os.makedirs(DOCS, exist_ok=True)
        with open(os.path.join(DOCS, "TEST_RESULTS.md"), "w") as f:
            f.write(md)
        with open(os.path.join(OUTDIR, "results.json"), "w") as f:
            json.dump(rows, f, indent=1)
        print("\nwrote docs/TEST_RESULTS.md")


if __name__ == "__main__":
    main()
