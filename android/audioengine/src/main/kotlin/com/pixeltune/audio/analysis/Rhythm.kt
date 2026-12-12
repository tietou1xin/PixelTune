package com.pixeltune.audio.analysis

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 节拍、BPM、onset 包络。
 *
 * 与 Python 原型保持一致的算法：
 *  1. 谱通量 onset 包络（增益归一化 + 对数压缩）
 *  2. 自相关 + 梳状评分 + 抛物线插值得到候选 BPM
 *  3. 用 DP 节拍追踪的“节拍强度”挑选最终 BPM（解决半频/倍频）
 */
object Rhythm {

    fun onsetEnvelope(mag: Spec, fMin: Double = 30.0, fMax: Double = 8000.0): FloatArray {
        val frames = mag.frames
        val bins = mag.bins
        val binHz = ANALYSIS_SR.toDouble() / N_FFT
        val lo = (fMin / binHz).toInt().coerceIn(0, bins - 1)
        val hi = (fMax / binHz).toInt().coerceIn(lo + 1, bins)

        // 增益归一化（99 分位），使 tempo 与原曲电平无关
        val sample = FloatArray(frames * (hi - lo))
        var k = 0
        for (t in 0 until frames) for (b in lo until hi) sample[k++] = mag[t, b]
        sample.sort()
        val ref = (sample[(sample.size * 0.99).toInt().coerceIn(0, sample.size - 1)] + 1e-9f)

        val logMag = Array(frames) { t ->
            FloatArray(hi - lo) { i -> Math.log1p((mag[t, lo + i] / ref * 10.0).toDouble()).toFloat() }
        }
        val flux = FloatArray(frames)
        for (t in 0 until frames) {
            val prev = if (t > 0) logMag[t - 1] else logMag[0]
            var sum = 0f
            for (i in 0 until hi - lo) {
                val d = logMag[t][i] - prev[i]
                if (d > 0) sum += d
            }
            flux[t] = sum
        }
        val smooth = com.pixeltune.audio.dsp.Signals.movingAverage(flux, 21)
        var minV = Float.MAX_VALUE
        var maxV = -Float.MAX_VALUE
        for (t in 0 until frames) {
            flux[t] = maxOf(0f, flux[t] - smooth[t])
            if (flux[t] < minV) minV = flux[t]
            if (flux[t] > maxV) maxV = flux[t]
        }
        val range = maxV - minV
        if (range < 1e-9f) return FloatArray(frames)
        for (t in 0 until frames) flux[t] = (flux[t] - minV) / range
        return flux
    }

    data class Tempo(val bpm: Double, val confidence: Double)

    fun estimateTempo(onset: FloatArray): Tempo {
        if (onset.size < 8) return Tempo(120.0, 0.0)
        val o = com.pixeltune.audio.dsp.Signals.movingAverage(onset, 5)
        val n = o.size
        var mean = 0.0
        for (v in o) mean += v
        mean /= n
        val ac = DoubleArray(n)
        // 直接自相关（n ~ 8000，O(n^2) 太慢）→ 用 FFT
        val size = Integer.highestOneBit(n * 2 - 1) * 2
        val re = DoubleArray(size)
        val im = DoubleArray(size)
        for (i in 0 until n) re[i] = o[i] - mean
        fftInPlace(re, im)
        for (i in 0 until size) {
            val r = re[i]
            val ii = im[i]
            re[i] = r * r + ii * ii
            im[i] = 0.0
        }
        fftInPlace(re, im, inverse = true)
        for (i in 0 until n) ac[i] = re[i] / (re[0] + 1e-12)

        fun acAt(lag: Double): Double {
            if (lag < 0 || lag >= n - 1) return 0.0
            val i = lag.toInt()
            val f = lag - i
            return ac[i] * (1 - f) + ac[i + 1] * f
        }

        data class Cand(val score: Double, val bpm: Double)


        val loLag = maxOf(2, (FPS * 60.0 / 200.0).toInt())
        val hiLag = minOf(n - 2, (FPS * 60.0 / 60.0).toInt() + 1)
        val cands = ArrayList<Cand>()
        for (li in loLag..hiLag) {
            if (ac[li] < ac[li - 1] || ac[li] < ac[li + 1]) continue
            val denom = ac[li - 1] - 2 * ac[li] + ac[li + 1]
            var d = if (abs(denom) > 1e-12) 0.5 * (ac[li - 1] - ac[li + 1]) / denom else 0.0
            d = d.coerceIn(-0.5, 0.5)
            val lag = li + d
            val bpm = 60.0 * FPS / lag
            if (bpm < 60.0 || bpm > 200.0) continue
            var comb = 0.0
            for (k in 1..4) comb += acAt(lag * k) / k
            val prior = Math.exp(-0.5 * Math.pow(Math.log(bpm / 120.0) / Math.log(2.0) / 0.75, 2.0))
            cands.add(Cand(comb * prior, bpm))
        }
        if (cands.isEmpty()) return Tempo(120.0, 0.0)
        cands.sortByDescending { it.score }

        var bestScore = -1e9
        var runnerUp = -1e9
        var bestBpm = cands[0].bpm
        for (c in cands.take(5)) {
            val beats = trackBeats(o, c.bpm)
            if (beats.size < 4) continue
            var strength = 0.0
            for (b in beats) strength += o[b]
            strength /= beats.size
            val total = strength * Math.pow(c.bpm / 120.0, 0.35) + 0.15 * c.score
            if (total > bestScore) {
                runnerUp = bestScore
                bestScore = total
                bestBpm = c.bpm
            } else if (total > runnerUp) {
                runnerUp = total
            }
        }
        val conf = if (bestScore > 0) {
            ((bestScore - maxOf(runnerUp, 0.0)) / bestScore * 2.0).coerceIn(0.0, 1.0)
        } else 0.0
        return Tempo(bestBpm, conf)
    }

    /** Ellis 动态规划节拍追踪，返回节拍帧号。 */
    fun trackBeats(onset: FloatArray, bpm: Double, alpha: Double = 100.0): IntArray {
        if (onset.isEmpty() || bpm <= 0) return IntArray(0)
        val period = 60.0 * FPS / bpm
        val lo = maxOf(1, (period * 0.5).roundToInt())
        val hi = maxOf(lo + 1, (period * 2.0).roundToInt())
        val t = onset.size
        val cum = DoubleArray(t) { onset[it].toDouble() }
        val back = IntArray(t) { -1 }
        for (i in lo until t) {
            val a = maxOf(0, i - hi)
            val b = i - lo + 1
            var best = -1e18
            var bestIdx = -1
            for (j in a until b) {
                val lag = i - j
                val pen = alpha * Math.pow(Math.log(lag / period), 2.0)
                val sc = cum[j] - pen
                if (sc > best) {
                    best = sc
                    bestIdx = j
                }
            }
            if (bestIdx >= 0) {
                cum[i] = onset[i] + best
                back[i] = bestIdx
            }
        }
        var end = t - 1
        val tailStart = maxOf(0, (t - 2 * period).toInt())
        var bestTail = -1e18
        for (i in tailStart until t) {
            if (cum[i] > bestTail) {
                bestTail = cum[i]
                end = i
            }
        }
        val beats = ArrayList<Int>()
        var cur = end
        while (cur >= 0) {
            beats.add(cur)
            cur = back[cur]
            if (beats.size > 10000) break
        }
        beats.reverse()
        if (beats.size >= 2) {
            val step = beats[1] - beats[0]
            if (step > 0) {
                val pre = ArrayList<Int>()
                var p = beats[0] - step
                while (p >= 0) {
                    pre.add(p)
                    p -= step
                }
                pre.reverse()
                pre.addAll(beats)
                return pre.toIntArray()
            }
        }
        return beats.toIntArray()
    }

    private fun fftInPlace(re: DoubleArray, im: DoubleArray, inverse: Boolean = false) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val ang = (if (inverse) 2.0 else -2.0) * Math.PI / len
            val wr = Math.cos(ang)
            val wi = Math.sin(ang)
            var i = 0
            while (i < n) {
                var curR = 1.0
                var curI = 0.0
                for (k in 0 until len / 2) {
                    val i1 = i + k
                    val i2 = i + k + len / 2
                    val ur = re[i1]
                    val ui = im[i1]
                    val vr = re[i2] * curR - im[i2] * curI
                    val vi = re[i2] * curI + im[i2] * curR
                    re[i1] = ur + vr
                    im[i1] = ui + vi
                    re[i2] = ur - vr
                    im[i2] = ui - vi
                    val nr = curR * wr - curI * wi
                    curI = curR * wi + curI * wr
                    curR = nr
                }
                i += len
            }
            len = len shl 1
        }
        if (inverse) {
            for (i in 0 until n) {
                re[i] /= n
                im[i] /= n
            }
        }
    }
}
