"""生成带 ground truth 的测试音乐（numpy 合成，无第三方音源）。

每首曲子输出：
  testdata/<name>.wav   44.1kHz / 16bit / 立体声
  testdata/<name>.json  {bpm, key, chords, melody:[{start,dur,pitch}], notes_all}
"""
from __future__ import annotations

import json
import os

import numpy as np

SR = 44100
OUT = os.path.join(os.path.dirname(__file__), "testdata")
rng = np.random.default_rng(7)


# --------------------------------------------------------------------------- #
# 乐器
# --------------------------------------------------------------------------- #
def piano(freq: float, dur: float, amp: float = 0.5, sr: int = SR) -> np.ndarray:
    n = int(dur * sr)
    t = np.arange(n) / sr
    env = (1 - np.exp(-500 * t)) * np.exp(-2.6 * t)
    y = np.zeros(n)
    for h in range(1, 9):
        fh = freq * h * (1 + 0.0004 * h * h)
        if fh > sr / 2 * 0.9:
            break
        y += (0.55 ** (h - 1)) * np.sin(2 * np.pi * fh * t + 0.3 * h)
    return (y * env * amp).astype(np.float32)


def saw(freq: float, dur: float, amp: float = 0.3, sr: int = SR,
        harmonics: int = 12) -> np.ndarray:
    n = int(dur * sr)
    t = np.arange(n) / sr
    y = np.zeros(n)
    for h in range(1, harmonics + 1):
        if freq * h > sr / 2 * 0.9:
            break
        y += np.sin(2 * np.pi * freq * h * t) / h
    env = np.minimum(1.0, t / 0.01) * np.minimum(1.0, (dur - t) / 0.05)
    return (y * env * amp).astype(np.float32)


def pad(freq: float, dur: float, amp: float = 0.2, sr: int = SR) -> np.ndarray:
    n = int(dur * sr)
    t = np.arange(n) / sr
    y = np.zeros(n)
    for h in range(1, 6):
        y += np.sin(2 * np.pi * freq * h * t) / (h * h)
    env = np.minimum(1.0, t / 0.12) * np.minimum(1.0, (dur - t) / 0.2)
    return (y * env * amp).astype(np.float32)


def bass(freq: float, dur: float, amp: float = 0.35, sr: int = SR) -> np.ndarray:
    n = int(dur * sr)
    t = np.arange(n) / sr
    y = np.sin(2 * np.pi * freq * t) + 0.35 * np.sin(4 * np.pi * freq * t)
    env = (1 - np.exp(-300 * t)) * np.exp(-1.8 * t)
    return (y * env * amp).astype(np.float32)


def vocal(freq: float, dur: float, amp: float = 0.5, sr: int = SR) -> np.ndarray:
    """带自然颤音（约 ±20 cents）的元音合成。"""
    n = int(dur * sr)
    t = np.arange(n) / sr
    depth = 0.012  # 频率调制深度（约 20 cents）
    rate = 5.2
    ramp = np.minimum(1.0, t / 0.25)
    phase = 2 * np.pi * freq * t + (freq * depth / rate) * (1 - np.cos(2 * np.pi * rate * t)) * ramp
    y = np.zeros(n)
    for h, a in ((1, 1.0), (2, 0.45), (3, 0.3), (4, 0.18), (5, 0.12)):
        y += a * np.sin(h * phase)
    # 气声
    y += 0.03 * rng.standard_normal(n)
    env = np.minimum(1.0, t / 0.06) * np.minimum(1.0, (dur - t) / 0.08)
    return (y * env * amp).astype(np.float32)


def kick(sr: int = SR, dur: float = 0.30) -> np.ndarray:
    n = int(dur * sr)
    t = np.arange(n) / sr
    f = 130 * np.exp(-18 * t) + 45
    y = np.sin(2 * np.pi * np.cumsum(f) / sr) * np.exp(-9 * t)
    return (y * 0.9).astype(np.float32)


def snare(sr: int = SR, dur: float = 0.20) -> np.ndarray:
    n = int(dur * sr)
    t = np.arange(n) / sr
    noise = rng.standard_normal(n)
    noise = np.diff(np.concatenate([[0], noise]))  # 简易高频提升
    y = 0.7 * noise * np.exp(-25 * t) + 0.35 * np.sin(2 * np.pi * 185 * t) * np.exp(-30 * t)
    return (y * 0.55).astype(np.float32)


def hat(sr: int = SR, dur: float = 0.06) -> np.ndarray:
    n = int(dur * sr)
    t = np.arange(n) / sr
    noise = np.diff(np.concatenate([[0], rng.standard_normal(n)]))
    return (0.35 * noise * np.exp(-70 * t)).astype(np.float32)


def add(buf: np.ndarray, sig: np.ndarray, start: float, gain: float = 1.0) -> None:
    i = int(start * SR)
    if i >= len(buf):
        return
    n = min(len(sig), len(buf) - i)
    buf[i:i + n] += sig[:n] * gain


def midi_hz(p: int) -> float:
    return 440.0 * 2 ** ((p - 69) / 12)


CHORDS = {
    # name -> (音级根音相对 C 的半音数, 性质)
    "C": (0, "maj"), "G": (7, "maj"), "Am": (9, "min"), "F": (5, "maj"),
    "Dm": (2, "min"), "Em": (4, "min"), "E": (4, "maj"), "A": (9, "maj"),
    "Gm": (7, "min"), "Bb": (10, "maj"), "D": (2, "maj"), "Bm": (11, "min"),
}


def triad(name: str) -> list[int]:
    """返回相对 C4 的和弦音（根音 + 三音 + 五音）。"""
    root, quality = CHORDS[name]
    third = 4 if quality == "maj" else 3
    return [48 + root, 48 + root + third, 48 + root + 7]



def render_song(name: str, bpm: float, key: str, bars: int,
                melody: list[tuple[float, float, int]],      # (start_beat, dur_beats, midi)
                progression: list[str],                       # 每小节一个和弦
                style: str = "piano") -> dict:
    beat = 60.0 / bpm
    total = bars * 4 * beat + 2.0
    buf = np.zeros(int(total * SR), dtype=np.float32)
    bar_chords = progression

    # 和弦 / 伴奏
    for b in range(bars):
        cname = bar_chords[b % len(bar_chords)]
        notes = triad(cname)
        root = notes[0]
        start = b * 4 * beat
        if style == "piano":
            for k in range(4):
                for iv in notes:
                    add(buf, piano(midi_hz(root + iv + 12), beat * 3.2, 0.16), start + k * beat)
        elif style in ("pop", "edm", "rock", "complex"):
            dur = 4 * beat
            for iv in notes:
                add(buf, pad(midi_hz(root + iv + 12), dur * 0.95, 0.10), start)
            # 低音
            if style in ("pop", "edm", "rock"):
                for k in range(4):
                    add(buf, bass(midi_hz(root - 12), beat * 0.9, 0.30),
                        start + k * beat)
        # 失真节奏吉他
        if style == "rock":
            for k in range(8):
                g = saw(midi_hz(root + 12), beat * 0.45, 0.16, harmonics=14)
                g = np.tanh(g * 4) * 0.5
                add(buf, g, start + k * beat / 2)

    # 鼓
    if style in ("pop", "rock", "edm", "complex"):
        for b in range(bars):
            start = b * 4 * beat
            if style == "edm":
                for k in range(4):
                    add(buf, kick(), start + k * beat, 0.9)
                for k in range(8):
                    add(buf, hat(), start + k * beat / 2, 0.5)
                for k in (1, 3):
                    add(buf, snare(), start + k * beat, 0.5)
            else:
                add(buf, kick(), start, 0.9)
                add(buf, kick(), start + 2 * beat, 0.85)
                if style == "rock":
                    add(buf, kick(), start + 2.5 * beat, 0.7)
                add(buf, snare(), start + beat, 0.7)
                add(buf, snare(), start + 3 * beat, 0.7)
                for k in range(8):
                    add(buf, hat(), start + k * beat / 2, 0.35)

    # 旋律
    for (sb, db, pitch) in melody:
        t0 = sb * beat
        dur = db * beat
        if style == "vocal":
            add(buf, vocal(midi_hz(pitch), dur, 0.5), t0)
        elif style == "edm":
            add(buf, saw(midi_hz(pitch), dur * 0.9, 0.22, harmonics=10), t0)
        elif style == "rock":
            add(buf, piano(midi_hz(pitch), dur, 0.30), t0)
            add(buf, saw(midi_hz(pitch), dur * 0.9, 0.12, harmonics=8), t0)
        else:
            add(buf, piano(midi_hz(pitch), dur, 0.42), t0)

    # 轻微房间感
    if style != "vocal":
        ir = rng.standard_normal(int(0.25 * SR)).astype(np.float32) * np.exp(
            -np.arange(int(0.25 * SR)) / (0.05 * SR))
        wet = np.convolve(buf, ir * 0.02, mode="same")
        buf = buf + wet.astype(np.float32)

    peak = np.max(np.abs(buf)) + 1e-9
    buf = (buf / peak * 0.89).astype(np.float32)
    stereo = np.stack([buf, buf * 0.97], axis=1)

    from chipcore.dsp import write_wav
    os.makedirs(OUT, exist_ok=True)
    wav = os.path.join(OUT, f"{name}.wav")
    write_wav(wav, stereo, SR, stereo=False)

    truth = {
        "name": name, "bpm": bpm, "key": key, "bars": bars, "style": style,
        "beat_sec": beat, "duration": len(buf) / SR,
        "chords": bar_chords,
        "melody": [{"start": round(sb * beat, 4), "dur": round(db * beat, 4),
                    "pitch": int(p)} for (sb, db, p) in melody],
    }
    with open(os.path.join(OUT, f"{name}.json"), "w") as f:
        json.dump(truth, f, indent=1)
    return truth


def main() -> None:
    # 1) 简单钢琴曲：C 大调，90BPM，8 小节
    mel = []
    phrase1 = [(60, 1), (62, .5), (64, .5), (65, 1), (67, .5), (69, .5), (67, 1), (64, 1)]
    for i, (p, d) in enumerate(phrase1):
        mel.append((i * 1.0, d, p))
    phrase2 = [(72, 1), (71, .5), (69, .5), (67, 1), (65, .5), (64, .5), (62, 1), (60, 1)]
    for i, (p, d) in enumerate(phrase2):
        mel.append((8 + i * 1.0, d, p))
    render_song("piano_simple", 90, "C major", 8, mel, ["C", "G", "Am", "F"], "piano")

    # 2) 流行：120BPM，16 小节
    mel = []
    hooks = [
        [(67, 1), (67, .5), (69, .5), (71, 1), (67, 1), (64, 1), (65, 1)],
        [(64, 1), (64, .5), (65, .5), (67, 1), (64, 1), (62, 1), (60, 1)],
    ]
    for rep in range(4):
        for h, hook in enumerate(hooks):
            base = rep * 16 + h * 8
            t = 0.0
            for (p, d) in hook:
                mel.append((base + t, d, p))
                t += d
    render_song("pop_song", 120, "C major", 16, mel, ["C", "G", "Am", "F"], "pop")

    # 3) 电子：128BPM，16 小节，16 分音符律动旋律
    mel = []
    riff = [72, 72, 76, 72, 74, 72, 71, 69]
    for bar in range(16):
        for k, p in enumerate(riff):
            mel.append((bar * 4 + k * 0.5, 0.42, p + (0 if bar % 4 < 2 else -2)))
    render_song("edm", 128, "C major", 16, mel, ["Am", "F", "C", "G"], "edm")

    # 4) 摇滚：140BPM，12 小节，强力和弦 + 旋律
    mel = []
    melody_notes = [(69, 2), (71, 1), (72, 1), (69, 2), (67, 2),
                    (64, 2), (67, 1), (69, 1), (71, 2), (72, 2)]
    t = 0.0
    for (p, d) in melody_notes:
        mel.append((t, d, p))
        t += d
    render_song("rock", 140, "A minor", 12, mel, ["Am", "F", "C", "G"], "rock")

    # 5) 纯人声：100BPM，8 小节，长音 + 颤音
    mel = []
    vocal_line = [(64, 2), (67, 1), (69, 1), (67, 2), (64, 2),
                  (62, 2), (65, 1), (67, 1), (69, 4)]
    t = 0.0
    for (p, d) in vocal_line:
        mel.append((t, d, p))
        t += d
    render_song("vocal", 100, "C major", 8, mel, ["C", "F", "C", "G"], "vocal")

    # 6) 复杂多声部：转调 + 双旋律，112BPM
    mel = []
    parts = [(72, 1), (74, .5), (76, .5), (79, 1), (76, 1), (74, 1), (72, 1),
             (70, 1), (72, .5), (74, .5), (76, 1), (74, 1), (72, 1), (70, 1),
             (77, 1), (76, .5), (74, .5), (72, 1), (74, 1), (76, 1), (79, 1),
             (81, 1), (79, .5), (77, .5), (76, 1), (74, 1), (72, 1), (69, 1)]
    t = 0.0
    for (p, d) in parts:
        mel.append((t, d, p))
        t += d
    render_song("complex", 112, "C major", 14, mel, ["C", "Am", "F", "G"], "complex")

    print("generated:", sorted(os.listdir(OUT)))


if __name__ == "__main__":
    main()
