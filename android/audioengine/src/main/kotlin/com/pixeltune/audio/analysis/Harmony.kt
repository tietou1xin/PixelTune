package com.pixeltune.audio.analysis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class Chord(
    val root: Int,
    val quality: String,
    val startBeat: Int,
    val endBeat: Int,
    val confidence: Float
)

data class DrumHit(val timeSec: Double, val kind: String, val velocity: Float)

object Harmony {

    private val majorProfile = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val minorProfile = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)
    val noteNames = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    private val majorTemplate = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 0f, 0f)
    private val minorTemplate = floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f)

    /** 每帧 12 维 chroma（线性幅度求和）。 */
    fun chroma(logSpec: Spec, lo: Int = 48, hi: Int = 84): Spec {
        val a = (lo - MIDI_LO).coerceIn(0, N_PITCH - 1)
        val b = (hi - MIDI_LO + 1).coerceIn(a + 1, N_PITCH)
        val out = Spec(logSpec.frames, 12)
        for (t in 0 until logSpec.frames) {
            for (i in a until b) {
                val lin = Math.pow(10.0, logSpec[t, i] / 20.0).toFloat()
                out[t, (MIDI_LO + i) % 12] += lin
            }
        }
        return out
    }

    fun detectKey(chroma: Spec, melody: List<com.pixeltune.audio.transcribe.Note> = emptyList()): Triple<Int, String, Float> {
        val profile = DoubleArray(12)
        for (t in 0 until chroma.frames) {
            for (i in 0 until 12) profile[i] += chroma[t, i].toDouble()
        }
        var sum = profile.sum()
        if (sum <= 0.0) return Triple(0, "major", 0f)
        for (i in 0 until 12) profile[i] /= sum
        // 旋律音级分布与整体 chroma 各占一半：旋律更能代表“听到的调”
        if (melody.isNotEmpty()) {
            val mel = DoubleArray(12)
            var total = 0.0
            for (n in melody) {
                val idx = ((n.pitch % 12) + 12) % 12
                mel[idx] += n.dur
                total += n.dur
            }
            if (total > 0.0) {
                for (i in 0 until 12) profile[i] = 0.5 * profile[i] + 0.5 * (mel[i] / total)
            }
        }
        var bestScore = -1e9
        var bestRoot = 0
        var bestMode = "major"
        for (root in 0 until 12) {
            for (mode in 0..1) {
                val tmpl = if (mode == 0) majorProfile else minorProfile
                var tSum = 0.0
                for (i in 0 until 12) tSum += tmpl[i]
                var meanP = 0.0
                var meanT = 0.0
                for (i in 0 until 12) {
                    meanP += profile[i]
                    meanT += tmpl[(i - root + 12) % 12] / tSum
                }
                meanP /= 12
                meanT /= 12
                var num = 0.0
                var dp = 0.0
                var dt = 0.0
                for (i in 0 until 12) {
                    val p = profile[i] - meanP
                    val t = tmpl[(i - root + 12) % 12] / tSum - meanT
                    num += p * t
                    dp += p * p
                    dt += t * t
                }
                var corr = if (dp > 1e-12 && dt > 1e-12) num / sqrt(dp * dt) else 0.0
                if (mode == 0) corr += 0.04 // 同分时偏向大调（流行音乐先验）
                if (corr > bestScore) {
                    bestScore = corr
                    bestRoot = root
                    bestMode = if (mode == 0) "major" else "minor"
                }
            }
        }
        return Triple(bestRoot, bestMode, (bestScore - 0.04).coerceIn(0.0, 1.0).toFloat())
    }

    fun detectChords(beatChroma: Array<FloatArray>, switchPenalty: Float = 0.15f): List<Chord> {
        val n = beatChroma.size
        if (n == 0) return emptyList()
        val templates = ArrayList<Triple<Int, String, FloatArray>>()
        for (root in 0 until 12) {
            for ((quality, tpl) in listOf("maj" to majorTemplate, "min" to minorTemplate)) {
                val rotated = FloatArray(12) { i -> tpl[(i - root + 12) % 12] }
                var norm = 0f
                for (v in rotated) norm += v * v
                norm = sqrt(norm)
                for (i in 0 until 12) rotated[i] /= norm
                templates.add(Triple(root, quality, rotated))
            }
        }
        val sims = Array(n) { FloatArray(templates.size) }
        for (t in 0 until n) {
            val row = beatChroma[t]
            var norm = 0f
            for (v in row) norm += v * v
            norm = sqrt(norm) + 1e-9f
            for (k in templates.indices) {
                var dot = 0f
                val tpl = templates[k].third
                for (i in 0 until 12) dot += row[i] * tpl[i]
                sims[t][k] = dot / norm
            }
        }
        val seq = IntArray(n)
        var prev = 0
        var bestV = -1e9f
        for (k in sims[0].indices) if (sims[0][k] > bestV) {
            bestV = sims[0][k]; prev = k
        }
        seq[0] = prev
        for (t in 1 until n) {
            var bestIdx = prev
            var best = sims[t][prev] + switchPenalty
            for (k in sims[t].indices) {
                val v = sims[t][k] + if (k == prev) switchPenalty else 0f
                if (v > best) {
                    best = v
                    bestIdx = k
                }
            }
            seq[t] = bestIdx
            prev = bestIdx
        }
        val chords = ArrayList<Chord>()
        var start = 0
        for (t in 1..n) {
            if (t == n || seq[t] != seq[start]) {
                val (root, quality, _) = templates[seq[start]]
                var conf = 0f
                for (i in start until t) conf += sims[i][seq[start]]
                conf /= (t - start)
                chords.add(Chord(root, quality, start, t, conf))
                start = t
            }
        }
        return chords
    }

    /** 鼓点检测：P 谱上的自适应峰值 + 三频带分类。 */
    fun detectDrums(perc: Spec, mag: Spec): List<DrumHit> {
        val bins = mag.bins
        val binHz = ANALYSIS_SR.toDouble() / N_FFT
        val lowA = (30.0 / binHz).toInt().coerceIn(0, bins - 1)
        val lowB = (150.0 / binHz).toInt().coerceIn(lowA + 1, bins)
        val midA = lowB
        val midB = (1200.0 / binHz).toInt().coerceIn(midA + 1, bins)
        val highA = (5000.0 / binHz).toInt().coerceIn(0, bins - 1)

        val frames = perc.frames
        val flux = FloatArray(frames)
        for (t in 0 until frames) {
            var sum = 0f
            for (b in 0 until bins) {
                val cur = Math.log1p(perc[t, b] * 10.0)
                val prev = if (t > 0) Math.log1p(perc[t - 1, b] * 10.0) else cur
                val d = cur - prev
                if (d > 0) sum += d.toFloat()
            }
            flux[t] = sum
        }
        val smooth = com.pixeltune.audio.dsp.Signals.movingAverage(flux, 9)
        var maxFlux = 0f
        for (t in 0 until frames) {
            flux[t] = maxOf(0f, flux[t] - smooth[t])
            if (flux[t] > maxFlux) maxFlux = flux[t]
        }
        if (maxFlux <= 0f) return emptyList()
        for (t in 0 until frames) flux[t] /= maxFlux

        val localMean = com.pixeltune.audio.dsp.Signals.movingAverage(flux, 19)
        val dev = FloatArray(frames) { t -> (flux[t] - localMean[t]) * (flux[t] - localMean[t]) }
        val localDev = com.pixeltune.audio.dsp.Signals.movingAverage(dev, 33)
        val minGap = (0.06 * FPS).toInt()

        val hits = ArrayList<DrumHit>()
        var last = -minGap
        for (t in 1 until frames - 1) {
            val thr = localMean[t] + 1.5f * sqrt(localDev[t])
            if (flux[t] < thr || flux[t] < 0.08f) continue
            if (flux[t] < flux[t - 1] || flux[t] < flux[t + 1]) continue
            if (t - last < minGap) continue
            last = t
            var eLow = 0.0
            var eMid = 0.0
            var eHigh = 0.0
            for (b in lowA until lowB) eLow += mag[t, b]
            for (b in midA until midB) eMid += mag[t, b]
            for (b in highA until bins) eHigh += mag[t, b]
            eLow /= (lowB - lowA) + 1e-9
            eMid /= (midB - midA) + 1e-9
            eHigh /= (bins - highA) + 1e-9
            val total = eLow + eMid + eHigh + 1e-9
            val kind = when {
                eLow / total > 0.55 || eLow > 2.2 * eMid -> "kick"
                eHigh / total > 0.45 -> "hat"
                else -> "snare"
            }
            hits.add(DrumHit(Spectrogram.frameTime(t), kind,
                min(1f, flux[t] / (thr + 1e-9f) * 0.5f)))
        }
        return hits
    }
}
