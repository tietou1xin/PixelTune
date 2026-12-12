"""分离驱动 demo：验证"先分离、再转录"能否救密集流行混音。

流程：
  旋律 = 分离人声 + Crepe（整曲，时间基准与原曲一致）
  和声 = 分离伴奏上做"小节级 + 低音根音锚定 + Viterbi 平滑"的和弦识别，
         并自动搜索"每小节几拍 + 下拍相位"（不硬编码目标歌曲）
  低音 = 和弦根音（下拍起音，最稳）
  鼓   = 原混音的打击分量 onset（不依赖 BPM）

仅用于桌面验证，不进入 Android 包。

用法：
  python3 separated_demo.py <mix.wav> <vocals.wav> <accompaniment.wav> <crepe_midi.npy> <out_prefix>
输出：
  <out_prefix>_full.wav       整曲 8-bit
  <out_prefix>_chords.txt     逐小节和弦诊断
"""
from __future__ import annotations

import os
import sys

import numpy as np

sys.path.insert(0, ".")

from chipcore import arrange as arrange_mod  # noqa: E402
from chipcore import dsp  # noqa: E402
from chipcore.analysis import (NOTE_NAMES, PitchTrack, chroma_from_logspec,  # noqa: E402
                               detect_drums, detect_key, estimate_tempo,
                               harmonic_salience, smooth_pitch, track_beats,
                               track_pitch)
from chipcore.pipeline import _normalize  # noqa: E402
from chipcore.synth import ChipNote, NesSynth, finalize  # noqa: E402
from chipcore.transcribe import Note, limit_density, merge_repeats  # noqa: E402

FPS = dsp.ANALYSIS_SR / dsp.HOP  # 43.066 帧/秒（分析帧率）
CREPE_FPS = 44100 / 256          # torchcrepe 默认 hop=256 @44.1k


# --------------------------------------------------------------------------- #
# Crepe 逐帧音高 → 音符（直接用 crepe 原生帧率，避免二次重采样误差）
# --------------------------------------------------------------------------- #
def crepe_to_notes(midi: np.ndarray, fps: float = CREPE_FPS,
                   min_dur: float = 0.10) -> list[Note]:
    notes: list[Note] = []
    T = len(midi)
    t = 0
    while t < T:
        p = midi[t]
        if np.isnan(p):
            t += 1
            continue
        start = t
        while t + 1 < T and not np.isnan(midi[t + 1]) and abs(midi[t + 1] - p) < 0.6:
            t += 1
        dur = (t - start + 1) / fps
        if dur >= min_dur:
            notes.append(Note(int(round(p)), start / fps, dur, 0.78, "melody"))
        t += 1
    return notes


# --------------------------------------------------------------------------- #
# 真实节拍网格量化：秒 ↔ 节拍索引（线性插值），在节拍域量化再映回秒
# --------------------------------------------------------------------------- #
def quantize_to_beats(notes: list[Note], beat_times: np.ndarray,
                      subdiv: int = 4) -> list[Note]:
    if len(notes) == 0 or len(beat_times) < 2:
        return notes
    # 建立 秒→拍索引 的映射（拍索引 i 对应 beat_times[i]）
    beat_idx = np.arange(len(beat_times))

    def sec_to_beat(s: float) -> float:
        return float(np.interp(s, beat_times, beat_idx))

    def beat_to_sec(b: float) -> float:
        return float(np.interp(b, beat_idx, beat_times))

    out: list[Note] = []
    for n in notes:
        b0 = sec_to_beat(n.start)
        b1 = sec_to_beat(n.end)
        q0 = round(b0 * subdiv) / subdiv
        q1 = max(q0 + 1.0 / subdiv, round(b1 * subdiv) / subdiv)
        s = max(0.0, beat_to_sec(q0))
        e = max(s + 0.03, beat_to_sec(q1))
        out.append(Note(n.pitch, s, e - s, n.velocity, n.source))
    out.sort(key=lambda x: x.start)
    # 去重叠
    for i in range(1, len(out)):
        if out[i].start < out[i - 1].end:
            out[i - 1].dur = max(0.03, out[i].start - out[i - 1].start)
    return out


# --------------------------------------------------------------------------- #
# 小节级和弦识别：层级搜索 + 低音根音锚定 + Viterbi 平滑
# --------------------------------------------------------------------------- #
CHORD_TEMPLATES: list[tuple[int, str, np.ndarray]] = []
for _r in range(12):
    for _q, _third in (("maj", 4), ("min", 3)):
        _t = np.zeros(12)
        _t[_r] = 1.0
        _t[(_r + _third) % 12] = 1.0
        _t[(_r + 7) % 12] = 1.0
        CHORD_TEMPLATES.append((_r, _q, _t / np.linalg.norm(_t)))


def _bar_chroma_scores(chroma: np.ndarray, beat_times: np.ndarray,
                       bass_pc: np.ndarray, bar_beats: int, offset: int,
                       bass_weight: float = 0.35) -> tuple[np.ndarray, list[tuple[int, int]]]:
    """返回 (每小节×24模板得分, 每小节(起始拍,结束拍))。含低音根音锚定加分。"""
    spans: list[tuple[int, int]] = []
    i = offset
    while i + bar_beats <= len(beat_times):
        spans.append((i, i + bar_beats))
        i += bar_beats
    if not spans:
        return np.zeros((0, 24)), []
    scores = np.zeros((len(spans), 24))
    for bi, (b0, b1) in enumerate(spans):
        f0 = int(beat_times[b0] * FPS)
        f1 = int(beat_times[min(b1, len(beat_times) - 1)] * FPS)
        f1 = min(f1, chroma.shape[0])
        if f1 <= f0:
            continue
        c = chroma[f0:f1].mean(axis=0)
        n = np.linalg.norm(c) + 1e-9
        cn = c / n
        # 该小节的低音音级（众数）
        seg = bass_pc[f0:f1]
        seg = seg[seg >= 0]
        root_hint = int(np.bincount(seg, minlength=12).argmax()) if len(seg) else -1
        for ti, (r, q, tpl) in enumerate(CHORD_TEMPLATES):
            sc = float(np.dot(cn, tpl))
            if root_hint >= 0 and r == root_hint:
                sc += bass_weight
            scores[bi, ti] = sc
    return scores, spans


def _viterbi_chords(scores: np.ndarray, switch_penalty: float = 0.25) -> list[int]:
    """标准一阶 Viterbi：留在原和弦 +switch_penalty，切换 0。O(n·K²)。"""
    n = scores.shape[0]
    if n == 0:
        return []
    K = scores.shape[1]
    sc = scores - scores.max(axis=1, keepdims=True)  # 每小节归一化
    cost = np.full((n, K), -np.inf)
    back = np.zeros((n, K), dtype=int)
    cost[0] = sc[0]
    for t in range(1, n):
        prev = cost[t - 1]
        for k in range(K):
            trans = prev + np.where(np.arange(K) == k, switch_penalty, 0.0)
            j = int(np.argmax(trans))
            cost[t, k] = sc[t, k] + trans[j]
            back[t, k] = j
    seq = [int(cost[-1].argmax())]
    for t in range(n - 1, 0, -1):
        seq.append(int(back[t, seq[-1]]))
    return seq[::-1]


def detect_bar_chords(chroma: np.ndarray, beat_times: np.ndarray,
                      bass_pc: np.ndarray) -> tuple[list[dict], int, int]:
    """自动搜索每小节拍数与相位，返回 (逐小节和弦, bar_beats, offset)。"""
    best = None
    for bar_beats in (4, 6, 8):
        for offset in range(bar_beats):
            scores, spans = _bar_chroma_scores(chroma, beat_times, bass_pc,
                                               bar_beats, offset)
            if scores.shape[0] < 4:
                continue
            # 目标：每小节最佳模板得分均值 − 切换率惩罚（鼓励稳定小节）
            seq = _viterbi_chords(scores)
            fit = float(scores[np.arange(len(seq)), seq].mean())
            switches = sum(1 for i in range(1, len(seq)) if seq[i] != seq[i - 1])
            switch_rate = switches / max(1, len(seq) - 1)
            objective = fit - 0.15 * switch_rate
            if best is None or objective > best[0]:
                best = (objective, bar_beats, offset, scores, spans, seq)
    if best is None:
        return [], 4, 0
    _, bar_beats, offset, scores, spans, seq = best
    chords: list[dict] = []
    for bi, ti in enumerate(seq):
        r, q, _ = CHORD_TEMPLATES[ti]
        b0, b1 = spans[bi]
        chords.append({
            "root": r, "quality": q,
            "start": float(beat_times[b0]),
            "end": float(beat_times[min(b1, len(beat_times) - 1)]),
            "conf": float(scores[bi, ti]),
        })
    return chords, bar_beats, offset


# --------------------------------------------------------------------------- #
def load_mono(path: str) -> np.ndarray:
    x, sr = dsp.read_wav(path)
    if x.ndim > 1:
        x = x.mean(axis=1)
    if sr != dsp.ANALYSIS_SR:
        x = dsp.resample(x, sr, dsp.ANALYSIS_SR)
    return np.asarray(x, dtype=np.float32)


def main() -> None:
    mix_p, voc_p, acc_p, crepe_p, out_prefix = sys.argv[1:6]

    print("== 1) 节奏（原混音）==")
    mix = _normalize(load_mono(mix_p))
    duration = len(mix) / dsp.ANALYSIS_SR
    mag = dsp.stft_mag(mix)
    harm, perc = dsp.hpss(mag)
    O = dsp.moving_average(__import__("chipcore.analysis", fromlist=["x"]).onset_envelope(mag), 5)
    bpm, bpm_conf = estimate_tempo(O)
    beats = track_beats(O, bpm)
    beat_times = beats / FPS
    print(f"   BPM={bpm:.1f} conf={bpm_conf:.2f} beats={len(beat_times)} 时长={duration:.1f}s")
    drums = detect_drums(perc, mag)

    print("== 2) 和声（分离伴奏）==")
    acc = _normalize(load_mono(acc_p))
    amag = dsp.stft_mag(acc)
    aharm, _ = dsp.hpss(amag)
    als = dsp.log_spec(aharm)
    chroma = chroma_from_logspec(als, 48, 84)
    key_root, key_mode, key_conf = detect_key(chroma)
    print(f"   调性 {NOTE_NAMES[key_root]} {key_mode} conf={key_conf:.2f}")
    # 分离伴奏的低音轨迹 → 每帧低音音级（-1=无声）
    S_acc = harmonic_salience(als)
    bt = track_pitch(S_acc, 24, 55, rest_cost=0.95, lam_step=0.25, lam_jump=0.9)
    bt.midi = smooth_pitch(bt.midi, 7)
    bass_pc = np.where(np.isnan(bt.midi), -1, np.round(bt.midi).astype(int) % 12) \
        if len(bt.midi) else np.zeros(chroma.shape[0], int) - 1
    bass_pc = np.asarray(bass_pc, dtype=int)

    chords, bar_beats, offset = detect_bar_chords(chroma, beat_times, bass_pc)
    print(f"   小节={bar_beats} 检测拍 ({bar_beats*60/bpm:.2f}s)  相位偏移={offset} 拍")
    print(f"   逐小节和弦（前 24）：")
    line = "   " + " | ".join(
        f"{NOTE_NAMES[c['root']]}{'m' if c['quality']=='min' else ''}" for c in chords[:24])
    print(line)
    with open(out_prefix + "_chords.txt", "w") as f:
        f.write(f"BPM={bpm:.1f} bar_beats={bar_beats} offset={offset}\n")
        for i, c in enumerate(chords):
            f.write(f"bar{i:3d} t={c['start']:6.2f}-{c['end']:6.2f}s "
                    f"{NOTE_NAMES[c['root']]}{c['quality']} conf={c['conf']:.2f}\n")

    print("== 3) 旋律（分离人声 + Crepe，整曲）==")
    vmidi = np.load(crepe_p)
    mel = crepe_to_notes(vmidi, CREPE_FPS)
    mel = merge_repeats(mel, max_gap=0.05)
    mel = quantize_to_beats(mel, beat_times, subdiv=4)
    mel = limit_density(mel, 6)
    print(f"   旋律音符 {len(mel)}")

    print("== 4) 编曲 + 合成 ==")
    # 直接把 ChipNote 组装出来（旋律 + 和弦根音 bass + 琶音 + 鼓）
    style = arrange_mod.STYLES["nes"]
    params = arrange_mod.ArrangeParams(complexity=0.4)
    beat = 60.0 / bpm
    events: list[ChipNote] = []
    # 旋律（pulse1）
    for n in mel:
        p = arrange_mod._fold(n.pitch, 55, 88)
        events.append(ChipNote("pulse1", n.start, max(0.03, n.dur), p,
                               volume=int(np.clip(11 + n.velocity * 4, 10, 15)),
                               duty=style.duty_melody))
    # 低音（triangle）：每小节下拍起和弦根音
    for c in chords:
        if c["quality"] == "":
            continue
        root = arrange_mod._fold(36 + c["root"], 28, 50)
        s = c["start"]
        e = c["end"]
        events.append(ChipNote("triangle", s, min(e - s, beat) * 0.9, root,
                               volume=15, duty=0.5))
    # 琶音（pulse2）：每小节按和弦音走八分
    for c in chords:
        if c["quality"] == "" or c["conf"] < 0.3:
            continue
        third = 4 if c["quality"] == "maj" else 3
        base = arrange_mod._fold(60 + c["root"], 55, 79)
        tones = [base, base + 7, base + 12 + third, base + 7]
        s = c["start"]
        e = c["end"]
        step = beat / 2
        t = s
        i = 0
        while t < e - step * 0.4:
            events.append(ChipNote("pulse2", t, step * 0.9,
                                   arrange_mod._fold(tones[i % 4], 48, 86),
                                   volume=7, duty=style.duty_harmony))
            t += step
            i += 1
    # 鼓（noise）
    drum_map = {"kick": (15, 0.085, 14, False), "snare": (8, 0.065, 12, False),
                "hat": (3, 0.032, 9, True)}
    for h in drums:
        idx, dur, vol, short = drum_map.get(h.kind, (8, 0.06, 11, False))
        events.append(ChipNote("noise", h.time, dur, noise_period=idx,
                               noise_short=short, volume=vol))

    synth = NesSynth()
    mixout = synth.render(events, duration + 0.35, env_cfg=style.envelope)
    audio = finalize(mixout, 44100)
    dsp.write_wav(out_prefix + "_full.wav", audio, 44100)
    print(f"   wrote {out_prefix}_full.wav  ({len(audio)/44100:.1f}s, {len(events)} events)")


if __name__ == "__main__":
    main()
