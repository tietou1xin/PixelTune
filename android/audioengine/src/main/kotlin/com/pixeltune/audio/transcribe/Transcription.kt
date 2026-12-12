package com.pixeltune.audio.transcribe

import com.pixeltune.audio.analysis.Chord
import com.pixeltune.audio.analysis.DrumHit
import com.pixeltune.audio.analysis.PitchTrack
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

const val PPQ = 48
const val GRID = PPQ / 4 // 16 分音符 = 12 ticks

data class Note(
    val pitch: Int,
    val start: Double,
    val dur: Double,
    val velocity: Float = 0.8f,
    val source: String = "melody"
) {
    val end: Double get() = start + dur
}

data class MusicEvents(
    val bpm: Double,
    val beatTimes: DoubleArray,
    val melody: List<Note>,
    val bass: List<Note>,
    val chords: List<Chord>,
    val drums: List<DrumHit>,
    val keyRoot: Int,
    val keyMode: String,
    val duration: Double
)

object Transcription {

    val majorScale = intArrayOf(0, 2, 4, 5, 7, 9, 11)
    val minorScale = intArrayOf(0, 2, 3, 5, 7, 8, 10)

    /** 音高曲线 → 音符（含静音门限、最短时长）。 */
    fun segmentNotes(
        track: PitchTrack,
        energyDb: FloatArray,
        minDur: Double = 0.06,
        energyDropDb: Float = -30f
    ): List<Note> {
        val midi = track.midi
        val frames = midi.size
        if (frames == 0) return emptyList()
        val frameDur = 512.0 / 22050.0
        var maxEnergy = -1e9f
        for (v in energyDb) if (v > maxEnergy) maxEnergy = v
        val gate = maxEnergy + energyDropDb

        val notes = ArrayList<Note>()
        var t = 0
        while (t < frames) {
            val v = midi[t]
            if (v.isNaN() || energyDb[t] <= gate) {
                t++
                continue
            }
            val p = v
            val startF = t
            while (t + 1 < frames) {
                val nv = midi[t + 1]
                if (nv.isNaN() || energyDb[t + 1] <= gate) {
                    if (t + 2 < frames && !midi[t + 2].isNaN() && abs(midi[t + 2] - p) < 0.5f) {
                        t += 2
                        continue
                    }
                    break
                }
                if (abs(nv - p) >= 0.5f) break
                t++
            }
            val endF = t
            val dur = (endF - startF + 1) * frameDur
            if (dur >= minDur) {
                var sal = 0f
                for (i in startF..endF) sal += track.salience[i]
                sal /= (endF - startF + 1)
                notes.add(
                    Note(
                        pitch = p.roundToInt(),
                        start = (startF * frameDur - frameDur / 2).coerceAtLeast(0.0),
                        dur = dur,
                        velocity = sal.coerceIn(0.15f, 1f)
                    )
                )
            }
            t++
        }
        return notes
    }

    fun mergeRepeats(notes: List<Note>, maxGap: Double = 0.045): List<Note> {
        if (notes.isEmpty()) return emptyList()
        val out = ArrayList<Note>()
        out.add(notes[0])
        for (n in notes.drop(1)) {
            val prev = out.last()
            if (n.pitch == prev.pitch && n.start - prev.end <= maxGap) {
                out[out.size - 1] = prev.copy(dur = n.start + n.dur - prev.start)
            } else {
                out.add(n)
            }
        }
        return out
    }

    /** 吸附到 1/16 网格；strength 0..1 控制吸附比例。 */
    fun quantize(
        notes: List<Note>,
        bpm: Double,
        phase: Double = 0.0,
        strength: Float = 0.85f,
        minTicks: Int = GRID
    ): List<Note> {
        val beat = 60.0 / bpm
        val tickSec = beat / PPQ
        fun snap(time: Double): Double {
            val ticks = (time - phase) / tickSec
            val q = (ticks / GRID).roundToInt() * GRID.toDouble()
            return phase + (ticks + (q - ticks) * strength) * tickSec
        }
        val out = ArrayList<Note>()
        for (n in notes) {
            val start = max(0.0, snap(n.start))
            val end = max(start + minTicks * tickSec, snap(n.end))
            out.add(n.copy(start = start, dur = end - start))
        }
        out.sortBy { it.start }
        for (i in 1 until out.size) {
            val prev = out[i - 1]
            val cur = out[i]
            if (cur.start < prev.end) {
                out[i - 1] = prev.copy(dur = max(tickSec * 2, cur.start - prev.start))
            }
        }
        val merged = ArrayList<Note>()
        for (n in out) {
            if (merged.isNotEmpty()) {
                val last = merged.last()
                if (n.dur < minTicks * tickSec * 0.9 && abs(n.pitch - last.pitch) <= 2 &&
                    n.start - last.end < tickSec * 2
                ) {
                    merged[merged.size - 1] = last.copy(dur = max(last.dur, n.end - last.start))
                    continue
                }
            }
            merged.add(n)
        }
        return merged
    }

    fun snapToKey(notes: List<Note>, keyRoot: Int, mode: String, bpm: Double,
                  maxDurBeats: Double = 0.5): List<Note> {
        val scale = if (mode == "major") majorScale else minorScale
        val allowed = HashSet<Int>()
        for (s in scale) allowed.add((keyRoot + s) % 12)
        val beat = 60.0 / bpm
        return notes.map { n ->
            val pc = ((n.pitch % 12) + 12) % 12
            if (pc in allowed || n.dur > maxDurBeats * beat) n
            else {
                var shifted: Int? = null
                for (d in intArrayOf(-1, 1)) {
                    if (((pc + d) % 12 + 12) % 12 in allowed) {
                        shifted = n.pitch + d
                        break
                    }
                }
                if (shifted == null) n else n.copy(pitch = shifted)
            }
        }
    }

    fun limitDensity(notes: List<Note>, maxPerWindow: Int = 6, window: Double = 0.25): List<Note> {
        if (notes.isEmpty()) return emptyList()
        val kept = ArrayList<Note>()
        for (n in notes.sortedBy { it.start }) {
            val recent = kept.filter { n.start - window < it.start && it.start <= n.start }
            if (recent.size >= maxPerWindow) {
                val weakest = recent.minByOrNull { it.velocity } ?: continue
                if (weakest.velocity < n.velocity) {
                    kept.remove(weakest)
                    kept.add(n)
                }
                continue
            }
            kept.add(n)
        }
        return kept.sortedBy { it.start }
    }

    /** 把音符起点吸附到最近的 onset 峰（修正分析滞后）。 */
    fun alignStartsToOnsets(notes: List<Note>, onset: FloatArray, fps: Double,
                            window: Double = 0.12): List<Note> {
        if (notes.isEmpty() || onset.isEmpty()) return notes
        val peaks = ArrayList<Double>()
        for (t in 1 until onset.size - 1) {
            if (onset[t] > 0.08f && onset[t] > onset[t - 1] && onset[t] >= onset[t + 1]) {
                peaks.add(t / fps)
            }
        }
        if (peaks.isEmpty()) return notes
        return notes.map { n ->
            var best = peaks[0]
            var bestDist = abs(peaks[0] - n.start)
            for (p in peaks) {
                val d = abs(p - n.start)
                if (d < bestDist) {
                    best = p
                    bestDist = d
                }
            }
            if (bestDist <= window) {
                val shift = best - n.start
                n.copy(start = max(0.0, n.start + shift), dur = max(0.03, n.dur - shift))
            } else n
        }
    }
}
