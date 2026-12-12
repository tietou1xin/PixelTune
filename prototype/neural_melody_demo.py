"""神经旋律 demo：Demucs 人声 + Crepe 音高 → 我们的编曲器与 NES 合成器。

仅用于验证“换掉旋律提取方法是否能救密集混音”，不进入 Android 包。

用法：
  python3 neural_melody_demo.py <mix.wav> <vocals.wav> <out.wav>
"""
from __future__ import annotations

import os
import sys

import numpy as np

sys.path.insert(0, ".")

from chipcore import arrange as arrange_mod  # noqa: E402
from chipcore import dsp  # noqa: E402
from chipcore.analysis import (chroma_from_logspec, detect_chords, detect_drums,  # noqa: E402
                                detect_key, estimate_tempo, harmonic_salience,
                                smooth_pitch, track_beats, track_pitch)
from chipcore.pipeline import _normalize  # noqa: E402
from chipcore.synth import finalize, NesSynth  # noqa: E402
from chipcore.transcribe import (MusicEvents, Note, limit_density,  # noqa: E402
                                 merge_repeats, quantize, segment_notes)


def f0_to_notes(midi: np.ndarray, fps: float, min_dur: float = 0.09) -> list[Note]:
    """把逐帧音高（crepe 输出）转成音符。"""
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
            notes.append(Note(int(round(p)), start / fps, dur, 0.75, "melody"))
        t += 1
    return notes


def main() -> None:
    mix_path, vocal_path, out_path = sys.argv[1], sys.argv[2], sys.argv[3]
    x, sr = dsp.read_wav(mix_path)
    if sr != dsp.ANALYSIS_SR:
        x = dsp.resample(x, sr, dsp.ANALYSIS_SR)
    x = _normalize(np.asarray(x, dtype=np.float32))
    duration = len(x) / dsp.ANALYSIS_SR
    fps = dsp.ANALYSIS_SR / dsp.HOP

    print("分析混音（节奏/和弦/低音/鼓）…")
    mag = dsp.stft_mag(x)
    harm, perc = dsp.hpss(mag)
    ls = dsp.log_spec(harm)
    S = harmonic_salience(ls)
    O = dsp.moving_average(__import__("chipcore.analysis", fromlist=["x"]).onset_envelope(mag), 5)
    bpm, _ = estimate_tempo(O)
    beats = track_beats(O, bpm)
    beat_times = beats / fps

    chroma = chroma_from_logspec(ls, 48, 84)
    key_root, key_mode, _ = detect_key(chroma)
    nbeats = max(1, len(beat_times) - 1)
    bch = np.zeros((nbeats, 12))
    for i in range(nbeats):
        f0 = int(beat_times[i] * fps); f1 = int(beat_times[i + 1] * fps)
        if f1 > f0 and f0 < len(chroma):
            bch[i] = chroma[f0:min(f1, len(chroma))].mean(axis=0)
    chords = detect_chords(bch)
    drums = detect_drums(perc, mag)

    energy_db = 20 * np.log10(mag.sum(1) + 1e-9)
    bass_tr = track_pitch(S, 24, 55, rest_cost=0.95, lam_step=0.25, lam_jump=0.9)
    bass_tr.midi = smooth_pitch(bass_tr.midi, 7)
    bass = merge_repeats(segment_notes(bass_tr, energy_db, min_dur=0.09), max_gap=0.06)

    print("读取 crepe 音高（人声干声）…")
    vmidi = np.load(os.environ.get("CREPE_NPY", "/tmp/pt/crepe_midi.npy"))
    # crepe hop=256 @44.1k → 172.27 帧/秒；重采样到分析帧率
    v_fps = 44100 / 256
    idx = np.clip((np.arange(len(vmidi)) / v_fps * fps).astype(int), 0, len(vmidi) - 1)
    mel = f0_to_notes(vmidi[idx], fps)
    mel = merge_repeats(mel, max_gap=0.05)
    mel = quantize(mel, bpm, phase=float(beat_times[0]) if len(beat_times) else 0.0, strength=0.9)
    mel = limit_density(mel, 6)
    print(f"crepe 旋律 {len(mel)} 音符；BPM {bpm:.1f}；调性 {key_root}/{key_mode}")

    ev = MusicEvents(bpm=bpm, beat_times=beat_times, melody=mel, bass=bass,
                     chords=chords, drums=drums, key_root=key_root,
                     key_mode=key_mode, duration=duration)
    params = arrange_mod.ArrangeParams(complexity=0.4)
    style = arrange_mod.STYLES["nes"]
    events = arrange_mod.Arranger(params).arrange(ev)
    synth = NesSynth()
    mix = synth.render(events, duration + 0.35, env_cfg=style.envelope)
    audio = finalize(mix, 44100)
    dsp.write_wav(out_path, audio, 44100)
    print("wrote", out_path, f"({len(audio)/44100:.1f}s, {len(events)} events)")


if __name__ == "__main__":
    main()
