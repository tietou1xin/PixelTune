"""PixelTune 原型 — 自动编曲（风格规则 + 声道约束）。"""
from __future__ import annotations

from dataclasses import dataclass, field

import numpy as np

from .synth import ChipNote
from .transcribe import PPQ, GRID, Note


@dataclass
class StyleConfig:
    key: str
    label: str
    channels: tuple[str, ...]
    duty_melody: float
    duty_harmony: float
    envelope: dict
    bass_channel: str
    vibrato_cents: float = 0.0
    sweep_cents: float = 0.0
    arp_div: int = 2              # 每拍琶音音符数（2=八分, 4=十六分）
    use_extra_pulse: bool = False
    melody_octave: int = 0
    bass_octave: int = 0


STYLES: dict[str, StyleConfig] = {
    "nes": StyleConfig(
        key="nes", label="NES Classic",
        channels=("pulse1", "pulse2", "triangle", "noise"),
        duty_melody=0.25, duty_harmony=0.125,
        envelope={"attack": 0.003, "decay": 0.06, "sustain": 0.72, "release": 0.012},
        bass_channel="triangle", arp_div=2,
    ),
    "gameboy": StyleConfig(
        key="gameboy", label="Game Boy",
        channels=("pulse1", "pulse2", "wave", "noise"),
        duty_melody=0.5, duty_harmony=0.125,
        envelope={"attack": 0.004, "decay": 0.10, "sustain": 0.65, "release": 0.016},
        bass_channel="wave", arp_div=2,
    ),
    "arcade": StyleConfig(
        key="arcade", label="Arcade",
        channels=("pulse1", "pulse2", "pulse3", "triangle", "noise"),
        duty_melody=0.25, duty_harmony=0.5,
        envelope={"attack": 0.002, "decay": 0.03, "sustain": 0.85, "release": 0.010},
        bass_channel="triangle", arp_div=4, use_extra_pulse=True,
        vibrato_cents=8.0,
    ),
    "retro_synth": StyleConfig(
        key="retro_synth", label="Retro Synth",
        channels=("pulse1", "pulse2", "triangle", "noise"),
        duty_melody=0.5, duty_harmony=0.25,
        envelope={"attack": 0.02, "decay": 0.18, "sustain": 0.6, "release": 0.05},
        bass_channel="triangle", arp_div=2,
        vibrato_cents=14.0, sweep_cents=-18.0,
    ),
}


@dataclass
class ArrangeParams:
    style: str = "nes"
    complexity: float = 0.55
    melody_retention: float = 0.85
    add_drums: bool = True
    max_notes_per_beat: int = 6
    decorations: bool = True


def _fold(pitch: int, lo: int, hi: int) -> int:
    p = pitch
    for _ in range(6):
        if p < lo:
            p += 12
        elif p > hi:
            p -= 12
        else:
            break
    return int(max(lo, min(hi, p)))


def _mono_guard(notes: list[ChipNote], min_gap: float = 0.004) -> list[ChipNote]:
    """保证同声道不重叠，并在相邻音符之间留出极短静音。"""
    out: list[ChipNote] = []
    for n in sorted(notes, key=lambda x: x.start):
        if n.dur <= 0:
            continue
        if out:
            prev = out[-1]
            limit = prev.start + prev.dur
            if n.start < limit + min_gap:
                prev.dur = max(0.01, n.start - prev.start - min_gap)
                if prev.dur <= 0.012:
                    out.pop()
                if out and n.start < out[-1].start + out[-1].dur:
                    n.start = out[-1].start + out[-1].dur + min_gap
        out.append(n)
    return [n for n in out if n.dur > 0.008]


def _thin(notes: list[Note], retention: float) -> list[Note]:
    """按保留率抽稀旋律（保留强拍与长音）。"""
    if retention >= 0.99 or not notes:
        return notes
    out = []
    for i, n in enumerate(notes):
        if n.dur > 0.55 or i % 4 == 0 or n.velocity > 0.75:
            out.append(n)
        elif np.random.default_rng(i).random() < retention:
            out.append(n)
    return out


class Arranger:
    def __init__(self, params: ArrangeParams):
        self.p = params
        self.style = STYLES[params.style]

    def arrange(self, ev) -> list[ChipNote]:
        st = self.style
        beat = 60.0 / ev.bpm
        tick = beat / PPQ
        out: list[ChipNote] = []

        melody = _thin(ev.melody, self.p.melody_retention)
        melody_ch = st.channels[0]
        mel_notes: list[ChipNote] = []
        for n in melody:
            p = _fold(n.pitch + st.melody_octave, 36, 96)
            dur = max(0.02, n.dur)
            mel_notes.append(ChipNote(
                channel=melody_ch, start=n.start, dur=dur, pitch=p,
                volume=int(np.clip(11 + n.velocity * 4, 10, 15)),
                duty=st.duty_melody,
                vibrato_cents=st.vibrato_cents if dur > 0.25 else 0.0,
                sweep_cents=st.sweep_cents if dur > 0.35 else 0.0,
            ))
        mel_notes = _mono_guard(mel_notes)
        out.extend(mel_notes)

        # ---- 和声 / 琶音 ----
        harmony_ch = st.channels[1]
        arp_notes: list[ChipNote] = []
        arp_ticks = PPQ // max(1, st.arp_div)
        for ch in ev.chords:
            if ch.quality == "" or ch.confidence < 0.32:
                continue
            thirds = 4 if ch.quality == "maj" else 3
            base = _fold(60 + ch.root, 55, 79)
            tones = [base, base + 7, base + 12 + thirds, base + 7]
            if self.p.complexity > 0.7:
                tones = [base, base + 7, base + 12 + thirds, base + 24,
                         base + 12, base + 7]
            start = ch.start_beat * beat
            end = ch.end_beat * beat
            t = start
            i = 0
            while t < end - tick * 0.5:
                pitch = _fold(tones[i % len(tones)], 48, 88)
                dur = min(arp_ticks * tick * 0.92, end - t)
                note = ChipNote(channel=harmony_ch, start=t, dur=dur, pitch=pitch,
                                volume=int(np.clip(6 + self.p.complexity * 5, 5, 11)),
                                duty=st.duty_harmony)
                if not self._conflicts(note, mel_notes):
                    arp_notes.append(note)
                t += arp_ticks * tick
                i += 1
        arp_notes = _mono_guard(arp_notes)
        out.extend(arp_notes)

        # ---- 低音 ----
        bass_ch = st.bass_channel
        bass_notes: list[ChipNote] = []
        if ev.bass:
            for n in ev.bass:
                p = _fold(n.pitch + st.bass_octave, 24, 55)
                bass_notes.append(ChipNote(channel=bass_ch, start=n.start,
                                           dur=max(0.04, n.dur * 0.95), pitch=p,
                                           volume=15, duty=0.5))
        else:
            for ch in ev.chords:
                if ch.quality == "":
                    continue
                p = _fold(36 + ch.root + st.bass_octave, 24, 55)
                start = ch.start_beat * beat
                beat_len = (ch.end_beat - ch.start_beat) * beat
                k = 0
                while k * beat < beat_len - 1e-6:
                    s = start + k * beat
                    d = min(beat * 0.92, start + beat_len - s)
                    if d > 0.03:
                        bass_notes.append(ChipNote(channel=bass_ch, start=s, dur=d,
                                                   pitch=p, volume=15, duty=0.5))
                    k += 1
        out.extend(_mono_guard(bass_notes, min_gap=0.006))

        # ---- 鼓 ----
        if self.p.add_drums and ev.drums:
            drum_map = {
                "kick": (15, 0.085, 15, False),
                "snare": (8, 0.065, 13, False),
                "hat": (3, 0.032, 10, True),
            }
            dn: list[ChipNote] = []
            for h in ev.drums:
                idx, dur, vol, short = drum_map.get(h.kind, (8, 0.06, 12, False))
                vol = int(np.clip(vol * (0.7 + 0.3 * h.velocity), 4, 15))
                dn.append(ChipNote(channel="noise", start=h.time, dur=dur,
                                   noise_period=idx, noise_short=short, volume=vol))
            out.extend(_mono_guard(dn, min_gap=0.003))

        # ---- 装饰音（长音后的快速回音）----
        if self.p.decorations and self.p.complexity > 0.65:
            deco: list[ChipNote] = []
            for n in mel_notes:
                if n.dur >= beat * 0.9 and n.start + n.dur < ev.duration - 0.1:
                    base = n.start + n.dur
                    for k, (dp, dv) in enumerate(((7, 6), (-2, 5), (0, 6))):
                        t0 = base + k * tick * 2
                        if t0 + tick > ev.duration:
                            break
                        deco.append(ChipNote(channel=harmony_ch, start=t0,
                                             dur=tick * 1.6,
                                             pitch=_fold(n.pitch + dp, 48, 88),
                                             volume=dv, duty=st.duty_harmony))
            deco = [d for d in _mono_guard(deco) if not self._conflicts(d, mel_notes)]
            out.extend(deco)

        return self._limit(out, ev.bpm)

    def _conflicts(self, note: ChipNote, others: list[ChipNote]) -> bool:
        for o in others:
            if o.channel == note.channel and note.start < o.start + o.dur - 1e-6 \
                    and o.start < note.start + note.dur - 1e-6:
                return True
        return False

    def _limit(self, notes: list[ChipNote], bpm: float) -> list[ChipNote]:
        limit = self.p.max_notes_per_beat
        win = 60.0 / bpm
        by_ch: dict[str, list[ChipNote]] = {}
        for n in notes:
            by_ch.setdefault(n.channel, []).append(n)
        out: list[ChipNote] = []
        for ch, lst in by_ch.items():
            lst.sort(key=lambda x: x.start)
            kept: list[ChipNote] = []
            for n in lst:
                recent = [k for k in kept if 0 <= n.start - k.start < win]
                if len(recent) >= limit:
                    continue
                kept.append(n)
            out.extend(kept)
        return sorted(out, key=lambda x: x.start)
