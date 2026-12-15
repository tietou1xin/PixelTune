package com.pixeltune.audio.arrange

import com.pixeltune.audio.model.ChipStyle
import com.pixeltune.audio.model.EngineParams
import com.pixeltune.audio.model.QualityPreset
import com.pixeltune.audio.transcribe.MusicEvents
import com.pixeltune.audio.transcribe.Note
import com.pixeltune.audio.transcribe.PPQ
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class ChipNote(
    val channel: String,
    val start: Double,
    val dur: Double,
    val pitch: Int = 60,
    val volume: Int = 12,
    val duty: Float = 0.5f,
    val noisePeriod: Int = 8,
    val noiseShort: Boolean = false,
    val vibratoCents: Float = 0f,
    val sweepCents: Float = 0f
)

data class StyleConfig(
    val style: ChipStyle,
    val channels: List<String>,
    val dutyMelody: Float,
    val dutyHarmony: Float,
    val attack: Double,
    val decay: Double,
    val sustain: Float,
    val release: Double,
    val bassChannel: String,
    val vibratoCents: Float = 0f,
    val sweepCents: Float = 0f,
    val arpDiv: Int = 2,
    val melodyOctave: Int = 0,
    val bassOctave: Int = 0,
    /** 鼓组：nes / gb / arcade / retro。 */
    val drumKit: String = "nes"
)

object Styles {
    val NES = StyleConfig(
        ChipStyle.NES_CLASSIC, listOf("pulse1", "pulse2", "triangle", "noise"),
        dutyMelody = 0.25f, dutyHarmony = 0.125f,
        attack = 0.003, decay = 0.06, sustain = 0.72f, release = 0.012,
        bassChannel = "triangle", arpDiv = 2
    )
    val GAMEBOY = StyleConfig(
        ChipStyle.GAMEBOY, listOf("pulse1", "pulse2", "wave", "noise"),
        dutyMelody = 0.5f, dutyHarmony = 0.125f,
        attack = 0.004, decay = 0.10, sustain = 0.65f, release = 0.016,
        bassChannel = "wave", arpDiv = 2, drumKit = "gb"
    )
    val ARCADE = StyleConfig(
        ChipStyle.ARCADE, listOf("pulse1", "pulse2", "pulse3", "triangle", "noise"),
        dutyMelody = 0.25f, dutyHarmony = 0.5f,
        attack = 0.002, decay = 0.03, sustain = 0.85f, release = 0.010,
        bassChannel = "triangle", vibratoCents = 8f, arpDiv = 4, drumKit = "arcade"
    )
    val RETRO = StyleConfig(
        ChipStyle.RETRO_SYNTH, listOf("pulse1", "pulse2", "wave", "noise"),
        dutyMelody = 0.5f, dutyHarmony = 0.25f,
        attack = 0.02, decay = 0.18, sustain = 0.6f, release = 0.05,
        bassChannel = "wave", vibratoCents = 14f, sweepCents = -18f, arpDiv = 2,
        drumKit = "retro"
    )
    val MSX = StyleConfig(
        ChipStyle.MSX, listOf("pulse1", "pulse2", "pulse3", "noise"),
        dutyMelody = 0.5f, dutyHarmony = 0.25f,
        attack = 0.002, decay = 0.05, sustain = 0.80f, release = 0.010,
        bassChannel = "pulse3", arpDiv = 3, drumKit = "msx"
    )
    val SID = StyleConfig(
        ChipStyle.C64_SID, listOf("pulse1", "pulse2", "wave", "noise"),
        dutyMelody = 0.5f, dutyHarmony = 0.25f,
        attack = 0.010, decay = 0.15, sustain = 0.70f, release = 0.050,
        bassChannel = "wave", vibratoCents = 10f, arpDiv = 2, drumKit = "sid"
    )
    val PICO8 = StyleConfig(
        ChipStyle.PICO8, listOf("pulse1", "pulse2", "triangle", "noise"),
        dutyMelody = 0.5f, dutyHarmony = 0.125f,
        attack = 0.001, decay = 0.03, sustain = 0.80f, release = 0.008,
        bassChannel = "triangle", arpDiv = 4, drumKit = "pico"
    )
    val PC98 = StyleConfig(
        ChipStyle.PC98_FM, listOf("fm1", "fm2", "fm3", "noise"),
        dutyMelody = 0.5f, dutyHarmony = 0.5f,
        attack = 0.005, decay = 0.12, sustain = 0.75f, release = 0.030,
        bassChannel = "fm3", vibratoCents = 4f, arpDiv = 2, drumKit = "pc98"
    )

    fun of(style: ChipStyle): StyleConfig = when (style) {
        ChipStyle.NES_CLASSIC -> NES
        ChipStyle.GAMEBOY -> GAMEBOY
        ChipStyle.ARCADE -> ARCADE
        ChipStyle.RETRO_SYNTH -> RETRO
        ChipStyle.MSX -> MSX
        ChipStyle.C64_SID -> SID
        ChipStyle.PICO8 -> PICO8
        ChipStyle.PC98_FM -> PC98
    }
}

/**
 * 自动编曲：把分析出的音乐事件映射到芯片声道。
 *
 * 规则（与 docs/ALGORITHM.md 一致）：旋律优先、单声道不重叠、
 * 和弦简化为琶音、低音缺失时用和弦根音、密度保护、可选装饰音。
 */
class Arranger(
    private val params: EngineParams,
    /** 乐谱输入：音符准确，默认不做力度/随机删音，也不对主旋律做密度截断。 */
    private val scoreMode: Boolean = false
) {

    private val style = Styles.of(params.style)

    private val complexity: Float = when (params.quality) {
        QualityPreset.CLEAN -> min(params.complexity, 0.35f)
        QualityPreset.BALANCED -> params.complexity.coerceIn(0.3f, 0.7f)
        QualityPreset.DENSE -> max(params.complexity, 0.75f)
    }

    private val timeScale = 1.0 / params.tempoScale.coerceIn(0.5f, 2.0f)

    fun arrange(events: MusicEvents): List<ChipNote> {
        val beat = 60.0 / events.bpm
        val tick = beat / PPQ
        val out = ArrayList<ChipNote>()

        val melody = thin(events.melody, params.melodyRetention)
        val melodyChannel = style.channels[0]
        var melNotes = melody.map { n ->
            val pitch = fold(n.pitch + style.melodyOctave, 36, 96)
            val dur = max(0.02, n.dur)
            ChipNote(
                channel = melodyChannel,
                start = n.start * timeScale,
                dur = dur * timeScale,
                pitch = pitch,
                volume = (13 + n.velocity * 2).roundToInt().coerceIn(12, 15),
                duty = style.dutyMelody,
                vibratoCents = if (dur > 0.25) style.vibratoCents else 0f,
                sweepCents = if (dur > 0.35) style.sweepCents else 0f
            )
        }
        melNotes = monoGuard(melNotes)
        out.addAll(melNotes)

        // 和声/琶音
        val harmonyChannel = style.channels[1]
        val arpTicks = PPQ / max(1, style.arpDiv)
        val arpNotes = ArrayList<ChipNote>()
        for (chord in events.chords) {
            if (chord.quality.isEmpty() || chord.confidence < 0.30f) continue
            val third = if (chord.quality == "maj") 4 else 3
            val base = fold(60 + chord.root, 55, 79)
            var tones = intArrayOf(base, base + 7, base + 12 + third, base + 7)
            if (complexity > 0.7f) {
                tones = intArrayOf(base, base + 7, base + 12 + third, base + 24,
                    base + 12, base + 7)
            }
            val start = chord.startBeat * beat * timeScale
            val end = chord.endBeat * beat * timeScale
            var t = start
            var i = 0
            while (t < end - tick * 0.5) {
                val pitch = fold(tones[i % tones.size], 48, 88)
                val dur = min(arpTicks * tick * 0.92, end - t) * timeScale
                val note = ChipNote(
                    channel = harmonyChannel, start = t, dur = dur, pitch = pitch,
                    volume = (3 + complexity * 3).roundToInt().coerceIn(3, 6),
                    duty = style.dutyHarmony
                )
                if (!conflicts(note, melNotes) && !overlapsMelody(note, melNotes)) arpNotes.add(note)
                t += arpTicks * tick * timeScale
                i++
            }
        }
        out.addAll(monoGuard(arpNotes))

        // Arcade：第三脉冲做高八度装饰层，形成街机式双琶音。
        if (style.style == ChipStyle.ARCADE && style.channels.size >= 3) {
            val layer = ArrayList<ChipNote>()
            arpNotes.forEachIndexed { index, note ->
                if (index % 2 == 1) {
                    layer.add(
                        note.copy(
                            channel = style.channels[2],
                            pitch = fold(note.pitch + 12, 60, 96),
                            volume = 4,
                            duty = 0.125f
                        )
                    )
                }
            }
            out.addAll(monoGuard(layer))
        }

        // 低音
        val bassChannel = style.bassChannel
        val bassNotes = ArrayList<ChipNote>()
        if (events.bass.isNotEmpty()) {
            for (n in events.bass) {
                val p = fold(n.pitch + style.bassOctave, 24, 55)
                bassNotes.add(ChipNote(
                    channel = bassChannel, start = n.start * timeScale,
                    dur = max(0.04, n.dur * 0.80) * timeScale, pitch = p,
                    volume = 15
                ))
            }
        } else {
            for (chord in events.chords) {
                if (chord.quality.isEmpty()) continue
                val p = fold(36 + chord.root + style.bassOctave, 24, 55)
                val start = chord.startBeat * beat
                val length = (chord.endBeat - chord.startBeat) * beat
                var k = 0
                while (k * beat < length - 1e-6) {
                    val s = start + k * beat
                    val d = min(beat * 0.92, start + length - s)
                    if (d > 0.03) {
                        bassNotes.add(ChipNote(
                            channel = bassChannel, start = s * timeScale,
                            dur = d * timeScale, pitch = p, volume = 15
                        ))
                    }
                    k++
                }
            }
        }
        out.addAll(monoGuard(bassNotes, minGap = 0.006))

        // 鼓
        if (params.addDrums && events.drums.isNotEmpty()) {
            val drums = ArrayList<ChipNote>()
            for (h in events.drums) {
                val (period, dur, vol, short) = when (style.drumKit) {
                    "gb" -> when (h.kind) {
                        "kick" -> DrumSpec(14, 0.060, 15, false)
                        "hat" -> DrumSpec(2, 0.022, 9, true)
                        else -> DrumSpec(7, 0.048, 12, false)
                    }
                    "arcade" -> when (h.kind) {
                        "kick" -> DrumSpec(15, 0.100, 15, false)
                        "hat" -> DrumSpec(2, 0.026, 11, true)
                        else -> DrumSpec(6, 0.052, 14, false)
                    }
                    "retro" -> when (h.kind) {
                        "kick" -> DrumSpec(15, 0.120, 14, false)
                        "hat" -> DrumSpec(5, 0.040, 8, true)
                        else -> DrumSpec(9, 0.085, 12, false)
                    }
                    "msx" -> when (h.kind) {
                        "kick" -> DrumSpec(15, 0.080, 15, false)
                        "hat" -> DrumSpec(3, 0.028, 10, true)
                        else -> DrumSpec(8, 0.060, 13, false)
                    }
                    "sid" -> when (h.kind) {
                        "kick" -> DrumSpec(15, 0.110, 15, false)
                        "hat" -> DrumSpec(4, 0.035, 9, true)
                        else -> DrumSpec(9, 0.080, 13, false)
                    }
                    "pico" -> when (h.kind) {
                        "kick" -> DrumSpec(15, 0.050, 15, false)
                        "hat" -> DrumSpec(2, 0.018, 9, true)
                        else -> DrumSpec(7, 0.040, 12, false)
                    }
                    "pc98" -> when (h.kind) {
                        "kick" -> DrumSpec(15, 0.090, 15, false)
                        "hat" -> DrumSpec(2, 0.030, 10, true)
                        else -> DrumSpec(6, 0.060, 13, false)
                    }
                    else -> when (h.kind) {
                        "kick" -> DrumSpec(15, 0.085, 15, false)
                        "hat" -> DrumSpec(3, 0.032, 10, true)
                        else -> DrumSpec(8, 0.065, 13, false)
                    }
                }
                drums.add(ChipNote(
                    channel = "noise", start = h.timeSec * timeScale,
                    dur = dur * timeScale, noisePeriod = period, noiseShort = short,
                    volume = (vol * (0.7f + 0.3f * h.velocity)).roundToInt().coerceIn(4, 15)
                ))
            }
            out.addAll(monoGuard(drums, minGap = 0.003))
        }

        // 装饰音
        if (complexity > 0.65f) {
            val deco = ArrayList<ChipNote>()
            for (n in melNotes) {
                if (n.dur >= beat * 0.9 && n.start + n.dur < events.duration - 0.1) {
                    val base = n.start + n.dur
                    val pitches = intArrayOf(7, -2, 0)
                    val vols = intArrayOf(5, 4, 5)
                    for (k in 0..2) {
                        val t0 = base + k * tick * 2 * timeScale
                        if (t0 + tick * timeScale > events.duration * timeScale) break
                        deco.add(ChipNote(
                            channel = harmonyChannel, start = t0,
                            dur = tick * 1.6 * timeScale,
                            pitch = fold(n.pitch + pitches[k], 48, 88),
                            volume = vols[k], duty = style.dutyHarmony
                        ))
                    }
                }
            }
            out.addAll(monoGuard(deco).filter { !conflicts(it, melNotes) })
        }

        return limit(out, events.bpm)
    }

    private data class DrumSpec(val period: Int, val dur: Double, val vol: Int, val short: Boolean)

    private fun fold(pitchIn: Int, lo: Int, hi: Int): Int {
        var p = pitchIn
        repeat(6) {
            if (p < lo) p += 12 else if (p > hi) p -= 12
        }
        return p.coerceIn(lo, hi)
    }

    private fun monoGuard(notes: List<ChipNote>, minGap: Double = 0.004): List<ChipNote> {
        val out = ArrayList<ChipNote>()
        for (n in notes.sortedBy { it.start }) {
            if (n.dur <= 0) continue
            if (out.isNotEmpty()) {
                val prev = out.last()
                val limit = prev.start + prev.dur
                if (n.start < limit + minGap) {
                    val newDur = max(0.01, n.start - prev.start - minGap)
                    if (newDur <= 0.012) {
                        out.removeAt(out.size - 1)
                    } else {
                        out[out.size - 1] = prev.copy(dur = newDur)
                    }
                    if (out.isNotEmpty()) {
                        val last = out.last()
                        var start = n.start
                        if (start < last.start + last.dur) start = last.start + last.dur + minGap
                        if (start != n.start) {
                            out.add(n.copy(start = start))
                            continue
                        }
                    }
                }
            }
            out.add(n)
        }
        return out.filter { it.dur > 0.008 }
    }

    /** 旋律优先：旋律在响时不叠加琶音（跨声道），避免把主旋律“盖住”。 */
    private fun overlapsMelody(note: ChipNote, melody: List<ChipNote>): Boolean {
        if (!params.melodyPriority) return false
        for (m in melody) {
            if (note.start < m.start + m.dur - 0.005 && m.start < note.start + note.dur - 0.005) return true
        }
        return false
    }

    private fun conflicts(note: ChipNote, others: List<ChipNote>): Boolean {
        for (o in others) {
            if (o.channel == note.channel && note.start < o.start + o.dur - 1e-6 &&
                o.start < note.start + note.dur - 1e-6
            ) return true
        }
        return false
    }

    private fun thin(notes: List<Note>, retention: Float): List<Note> {
        if (retention >= 0.99f || notes.isEmpty()) return notes
        val out = ArrayList<Note>()
        for ((i, n) in notes.withIndex()) {
            if (n.dur > 0.55 || i % 4 == 0) { out.add(n); continue }
            if (scoreMode) {
                // 乐谱音符来自解析而非识别，力度常被统一写成 80/127 等偏低值；
                // 这里不再看 velocity / 伪随机，只在用户明确调低保留度时按比例确定性精简。
                val threshold = (retention.coerceIn(0f, 1f) * 100).roundToInt()
                if ((i * 37 % 100) < threshold) out.add(n)
            } else if (n.velocity > 0.75f || pseudoRandom(i) < retention) {
                out.add(n)
            }
        }
        return out
    }

    private fun pseudoRandom(i: Int): Float {
        var x = i * 1103515245 + 12345
        x = x xor (x ushr 16)
        return (abs(x) % 10000) / 10000f
    }

    private fun limit(notes: List<ChipNote>, bpm: Double): List<ChipNote> {
        val maxPerBeat = when (params.quality) {
            QualityPreset.CLEAN -> 4
            QualityPreset.BALANCED -> 6
            QualityPreset.DENSE -> 10
        }
        val win = 60.0 / bpm
        val byChannel = notes.groupBy { it.channel }
        val out = ArrayList<ChipNote>()
        for ((ch, list) in byChannel) {
            // 乐谱输入的主旋律不做密度截断：宁可伴奏少一点，也不吞旋律音。
            if (scoreMode && ch == style.channels[0]) {
                out.addAll(list)
                continue
            }
            val kept = ArrayList<ChipNote>()
            for (n in list.sortedBy { it.start }) {
                val recent = kept.count { n.start - it.start in 0.0..win }
                if (recent >= maxPerBeat) continue
                kept.add(n)
            }
            out.addAll(kept)
        }
        return out.sortedBy { it.start }
    }
}
