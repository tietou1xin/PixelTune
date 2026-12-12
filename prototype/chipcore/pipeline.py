"""PixelTune 原型 — 端到端转换流水线。"""
from __future__ import annotations

import os
import time
from dataclasses import dataclass, field

import numpy as np

from . import arrange as arrange_mod
from .analysis import (Chord, PitchTrack, chroma_from_logspec, detect_chords, detect_drums,
                       detect_key, estimate_tempo, harmonic_salience, onset_envelope,
                       smooth_pitch, track_beats, track_pitch)
from .dsp import (ANALYSIS_SR, HOP, N_FFT, N_PITCH, hpss, log_spec, resample,
                  stft_mag, write_wav)
from .synth import ChipNote, NesSynth, finalize
from .transcribe import (GRID, MusicEvents, Note, PPQ, align_starts_to_onsets, limit_density, merge_repeats,
                         quantize, segment_notes, snap_to_key)


@dataclass
class Diagnostics:
    duration: float = 0.0
    bpm: float = 0.0
    bpm_confidence: float = 0.0
    key: str = ""
    key_confidence: float = 0.0
    melody_notes: int = 0
    melody_confidence: float = 0.0
    bass_notes: int = 0
    chords: int = 0
    drums: int = 0
    chip_events: int = 0
    channel_counts: dict = field(default_factory=dict)
    timings: dict = field(default_factory=dict)
    warnings: list = field(default_factory=list)

    def as_dict(self) -> dict:
        return {
            "duration": round(self.duration, 2), "bpm": round(self.bpm, 1),
            "bpm_conf": round(self.bpm_confidence, 3), "key": self.key,
            "key_conf": round(self.key_confidence, 3),
            "melody_notes": self.melody_notes, "melody_conf": round(self.melody_confidence, 3),
            "bass_notes": self.bass_notes, "chords": self.chords, "drums": self.drums,
            "chip_events": self.chip_events, "channels": self.channel_counts,
            "timings": {k: round(v, 2) for k, v in self.timings.items()},
            "warnings": self.warnings,
        }


@dataclass
class ConversionResult:
    wav_path: str
    events: MusicEvents
    diagnostics: Diagnostics
    chip_events: list[ChipNote]
    rendered: np.ndarray


def _normalize(x: np.ndarray) -> np.ndarray:
    frame = max(1, int(0.05 * ANALYSIS_SR))
    n_fr = len(x) // frame
    if n_fr == 0:
        return x
    rms = np.sqrt(np.mean(x[:n_fr * frame].reshape(n_fr, frame) ** 2, axis=1) + 1e-12)
    ref = float(np.percentile(rms, 95))
    if ref <= 1e-5:
        return x
    return (x * (10 ** (-18 / 20.0) / ref)).astype(np.float32)


def convert(pcm: np.ndarray, sr: int, params: arrange_mod.ArrangeParams,
            out_path: str, verbose: bool = True) -> ConversionResult:
    t_all = time.time()
    timings: dict[str, float] = {}
    warnings: list[str] = []

    # ---------- 预处理 ----------
    t0 = time.time()
    if sr != ANALYSIS_SR:
        pcm = resample(pcm, sr, ANALYSIS_SR)
    x = _normalize(np.asarray(pcm, dtype=np.float32))
    duration = len(x) / ANALYSIS_SR
    timings["preprocess"] = time.time() - t0

    # ---------- 谱分析 ----------
    t0 = time.time()
    mag = stft_mag(x)
    harm, perc = hpss(mag)
    ls = log_spec(harm)
    timings["stft"] = time.time() - t0

    # ---------- 音高显著度 ----------
    t0 = time.time()
    mel_lo = int(os.environ.get("PT_MEL_LO", "36"))
    mel_hi = int(os.environ.get("PT_MEL_HI", "96"))
    bass_atten = float(os.environ.get("PT_BASS_ATTEN", "0"))
    S = harmonic_salience(ls)
    if bass_atten > 0:
        ls_mel = ls.copy()
        ls_mel[:, : max(0, 55 - 21)] -= bass_atten
        S_mel = harmonic_salience(ls_mel)
    else:
        S_mel = S
    timings["salience"] = time.time() - t0

    # ---------- 节拍 ----------
    t0 = time.time()
    O = onset_envelope(mag)
    bpm, bpm_conf = estimate_tempo(O)
    beat_frames = track_beats(O, bpm)
    beat_times = beat_frames / (ANALYSIS_SR / HOP)
    timings["rhythm"] = time.time() - t0
    if len(beat_times) < 4:
        warnings.append("节拍检测不稳定，使用固定 BPM 网格")
        bpm = 120.0
        beat_times = np.arange(0, duration, 0.5)

    # ---------- 旋律 ----------
    t0 = time.time()
    energy_db = 20.0 * np.log10(mag.sum(axis=1) + 1e-9)
    onset_frames = np.where(np.diff(O, prepend=O[:1]) > 0.05)[0]
    track = track_pitch(S_mel, mel_lo, mel_hi, rest_cost=0.55, lam_step=0.35, lam_jump=0.8)
    track.midi = smooth_pitch(track.midi, 5)
    mel_notes = segment_notes(track, energy_db)
    mel_notes = merge_repeats(mel_notes)
    timings["melody"] = time.time() - t0

    # ---------- 低音 ----------
    t0 = time.time()
    bass_track = track_pitch(S, 24, 55, rest_cost=0.95, lam_step=0.25, lam_jump=0.9)
    bass_track.midi = smooth_pitch(bass_track.midi, 7)
    bass_notes = segment_notes(bass_track, energy_db, min_dur=0.09)
    bass_notes = merge_repeats(bass_notes, max_gap=0.06)
    timings["bass"] = time.time() - t0

    # ---------- 调性 / 和弦 ----------
    t0 = time.time()
    chroma = chroma_from_logspec(ls, 48, 84)
    key_root, key_mode, key_conf = detect_key(chroma)
    fps = ANALYSIS_SR / HOP
    n_beats = max(1, len(beat_times) - 1)
    beat_chroma = np.zeros((n_beats, 12), dtype=np.float64)
    for i in range(n_beats):
        f0 = int(beat_times[i] * fps)
        f1 = int(beat_times[i + 1] * fps)
        if f1 <= f0 or f0 >= chroma.shape[0]:
            continue
        beat_chroma[i] = chroma[f0:min(f1, chroma.shape[0])].mean(axis=0)
    chords = detect_chords(beat_chroma)
    timings["harmony"] = time.time() - t0

    # ---------- 鼓 ----------
    t0 = time.time()
    drums = detect_drums(perc, mag)
    timings["drums"] = time.time() - t0

    # ---------- 量化 ----------
    t0 = time.time()
    phase = float(beat_times[0]) if len(beat_times) else 0.0
    mel_q = quantize(mel_notes, bpm, phase=phase, strength=0.85)
    mel_q = snap_to_key(mel_q, key_root, key_mode, bpm)
    mel_q = limit_density(mel_q, max_per_window=6)
    bass_q = quantize(bass_notes, bpm, phase=phase, strength=0.8, min_ticks=GRID // 2)
    bass_q = limit_density(bass_q, max_per_window=4)
    timings["quantize"] = time.time() - t0

    ev = MusicEvents(bpm=bpm, beat_times=beat_times, melody=mel_q, bass=bass_q,
                     chords=chords, drums=drums, key_root=key_root,
                     key_mode=key_mode, duration=duration, warnings=warnings)

    # ---------- 编曲 ----------
    t0 = time.time()
    arr = arrange_mod.Arranger(params)
    chip_events = arr.arrange(ev)
    timings["arrange"] = time.time() - t0

    # ---------- 合成 ----------
    t0 = time.time()
    synth = NesSynth()
    mix = synth.render(chip_events, duration + 0.35, env_cfg=arr.style.envelope)
    audio = finalize(mix, 44100)
    timings["synth"] = time.time() - t0

    t0 = time.time()
    write_wav(out_path, audio, 44100)
    timings["export"] = time.time() - t0
    timings["total"] = time.time() - t_all

    counts: dict[str, int] = {}
    for e in chip_events:
        counts[e.channel] = counts.get(e.channel, 0) + 1

    if track.confidence < 0.25:
        warnings.append("旋律识别置信度较低，转换结果可能偏离原曲")
    if not mel_notes:
        warnings.append("未识别到明确旋律，使用和弦与低音重建")

    diag = Diagnostics(
        duration=duration, bpm=bpm, bpm_confidence=bpm_conf,
        key=f"{['C','C#','D','D#','E','F','F#','G','G#','A','A#','B'][key_root]} {key_mode}",
        key_confidence=key_conf, melody_notes=len(mel_q),
        melody_confidence=track.confidence, bass_notes=len(bass_q),
        chords=len(chords), drums=len(drums), chip_events=len(chip_events),
        channel_counts=counts, timings=timings, warnings=warnings,
    )
    return ConversionResult(wav_path=out_path, events=ev, diagnostics=diag,
                            chip_events=chip_events, rendered=audio)
