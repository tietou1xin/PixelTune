"""PixelTune 原型 — 音符分割、量化与音乐事件模型。"""
from __future__ import annotations

from dataclasses import dataclass, field

import numpy as np

from .analysis import PitchTrack, frame_times

PPQ = 48            # ticks per quarter note
GRID = PPQ // 4     # 16 分音符 = 12 ticks

MAJOR_SCALE = [0, 2, 4, 5, 7, 9, 11]
MINOR_SCALE = [0, 2, 3, 5, 7, 8, 10]


@dataclass
class Note:
    pitch: int
    start: float          # seconds
    dur: float            # seconds
    velocity: float = 0.8
    source: str = "melody"

    @property
    def end(self) -> float:
        return self.start + self.dur

    def as_dict(self) -> dict:
        return {"pitch": self.pitch, "start": round(self.start, 4),
                "dur": round(self.dur, 4), "vel": round(self.velocity, 3),
                "src": self.source}


@dataclass
class MusicEvents:
    bpm: float
    beat_times: np.ndarray
    melody: list[Note] = field(default_factory=list)
    bass: list[Note] = field(default_factory=list)
    chords: list = field(default_factory=list)
    drums: list = field(default_factory=list)
    key_root: int = 0
    key_mode: str = "major"
    duration: float = 0.0
    warnings: list[str] = field(default_factory=list)


# --------------------------------------------------------------------------- #
# 音高曲线 → 音符
# --------------------------------------------------------------------------- #
def segment_notes(track: PitchTrack, energy_db: np.ndarray, *,
                  min_dur: float = 0.06, max_gap: float = 0.046,
                  energy_drop_db: float = -30.0,
                  onset: np.ndarray | None = None,
                  onset_thr: float = 0.10) -> list[Note]:
    midi = track.midi
    T = len(midi)
    times = frame_times(T)
    if T == 0:
        return []
    frame_dur = times[1] - times[0] if T > 1 else 0.046
    gate = np.max(energy_db) + energy_drop_db
    voiced = (~np.isnan(midi)) & (energy_db > gate)

    if onset is not None and len(onset) >= T:
        peak = np.zeros(T, dtype=bool)
        for t in range(1, T - 1):
            if onset[t] >= onset_thr and onset[t] > onset[t - 1] and onset[t] >= onset[t + 1]:
                peak[t] = True
    else:
        peak = np.zeros(T, dtype=bool)

    notes: list[Note] = []
    t = 0
    while t < T:
        if not voiced[t]:
            t += 1
            continue
        p = midi[t]
        start_f = t
        while t + 1 < T:
            if not voiced[t + 1]:
                # 允许极短空洞（1 帧）延续
                if t + 2 < T and voiced[t + 2] and abs(midi[t + 2] - p) < 0.5:
                    t += 2
                    continue
                break
            if abs(midi[t + 1] - p) >= 0.5:
                break
            # 同音高再次起音 → 切分（保留原曲节奏的重复音）
            if peak[t + 1] and (t + 1 - start_f) >= 2:
                break
            t += 1
        end_f = t
        dur = (end_f - start_f + 1) * frame_dur
        if dur >= min_dur:
            seg_sal = float(np.mean(track.salience[start_f:end_f + 1]))
            notes.append(Note(pitch=int(round(p)),
                              start=float(times[start_f] - frame_dur / 2),
                              dur=float(dur),
                              velocity=float(np.clip(seg_sal, 0.15, 1.0))))
        t += 1
    return notes


def align_starts_to_onsets(notes: list[Note], onset: np.ndarray, fps: float,
                           window: float = 0.12) -> list[Note]:
    """把音符起点吸附到最近的 onset 峰，修正分析帧带来的时间滞后。"""
    if not notes or onset is None or len(onset) == 0:
        return notes
    T = len(onset)
    peaks = []
    for t in range(1, T - 1):
        if onset[t] > 0.08 and onset[t] > onset[t - 1] and onset[t] >= onset[t + 1]:
            peaks.append(t / fps)
    if not peaks:
        return notes
    peaks_arr = np.array(peaks)
    out = []
    for n in notes:
        idx = int(np.argmin(np.abs(peaks_arr - n.start)))
        cand = float(peaks_arr[idx])
        if abs(cand - n.start) <= window:
            shift = cand - n.start
            new_start = max(0.0, n.start + shift)
            new_dur = max(0.03, n.dur - shift)
            out.append(Note(n.pitch, new_start, new_dur, n.velocity, n.source))
        else:
            out.append(n)
    return out


def merge_repeats(notes: list[Note], max_gap: float = 0.045) -> list[Note]:
    """合并同音高、间隔很小的相邻音符（颤音/抖动造成）。"""
    if not notes:
        return []
    out = [notes[0]]
    for n in notes[1:]:
        prev = out[-1]
        if n.pitch == prev.pitch and n.start - prev.end <= max_gap:
            prev.dur = n.start + n.dur - prev.start
        else:
            out.append(n)
    return out


# --------------------------------------------------------------------------- #
# 量化
# --------------------------------------------------------------------------- #
def quantize(notes: list[Note], bpm: float, phase: float = 0.0,
             strength: float = 0.85, min_ticks: int = GRID) -> list[Note]:
    beat = 60.0 / bpm
    tick_s = beat / PPQ

    def snap(t: float) -> float:
        ticks = (t - phase) / tick_s
        q = round(ticks / GRID) * GRID
        return phase + (ticks + (q - ticks) * strength) * tick_s

    out: list[Note] = []
    for n in notes:
        start = max(0.0, snap(n.start))
        end = max(start + min_ticks * tick_s, snap(n.end))
        out.append(Note(pitch=n.pitch, start=start, dur=end - start,
                        velocity=n.velocity, source=n.source))
    # 排序 + 去重叠
    out.sort(key=lambda x: x.start)
    for i in range(1, len(out)):
        prev, cur = out[i - 1], out[i]
        if cur.start < prev.end:
            prev.dur = max(tick_s * 2, cur.start - prev.start)
    # 吸收过短音符
    merged: list[Note] = []
    for n in out:
        if merged and n.dur < min_ticks * tick_s * 0.9 and abs(n.pitch - merged[-1].pitch) <= 2 \
                and n.start - merged[-1].end < tick_s * 2:
            merged[-1].dur = max(merged[-1].dur, n.end - merged[-1].start)
            continue
        merged.append(n)
    return merged


def snap_to_key(notes: list[Note], key_root: int, mode: str, bpm: float,
                max_dur_beats: float = 0.5) -> list[Note]:
    scale = MAJOR_SCALE if mode == "major" else MINOR_SCALE
    allowed = {(key_root + s) % 12 for s in scale}
    beat = 60.0 / bpm
    out = []
    for n in notes:
        pc = n.pitch % 12
        if pc in allowed or n.dur > max_dur_beats * beat:
            out.append(n)
            continue
        # 找最近的调内音（±1 半音内）
        best = None
        for d in (-1, 1):
            if (pc + d) % 12 in allowed:
                best = n.pitch + d
                break
        if best is None:
            out.append(n)
        else:
            out.append(Note(best, n.start, n.dur, n.velocity, n.source))
    return out


def limit_density(notes: list[Note], max_per_window: int = 6,
                  window: float = 0.25) -> list[Note]:
    """任一窗口内最多 N 个音符，超出则删除较弱者。"""
    if not notes:
        return []
    kept: list[Note] = []
    for n in sorted(notes, key=lambda x: x.start):
        recent = [k for k in kept if n.start - window < k.start <= n.start]
        if len(recent) >= max_per_window:
            weakest = min(recent, key=lambda k: k.velocity)
            if weakest.velocity < n.velocity:
                kept.remove(weakest)
                kept.append(n)
            continue
        kept.append(n)
    return sorted(kept, key=lambda x: x.start)
