package com.pixeltune.audio.dsp

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

object Signals {

    fun hann(n: Int): FloatArray = FloatArray(n) { i ->
        (0.5 - 0.5 * cos(2.0 * Math.PI * i / (n - 1))).toFloat()
    }

    fun movingAverage(x: FloatArray, k: Int): FloatArray {
        if (k <= 1 || x.isEmpty()) return x
        val pad = k / 2
        val out = FloatArray(x.size)
        val prefix = DoubleArray(x.size + 1)
        for (i in x.indices) prefix[i + 1] = prefix[i] + x[i]
        for (i in x.indices) {
            val lo = max(0, i - pad)
            val hi = min(x.size, i + pad + 1)
            out[i] = ((prefix[hi] - prefix[lo]) / (hi - lo)).toFloat()
        }
        return out
    }

    /** 沿时间轴的移动平均（frames × bins）。 */
    fun smoothTime(spec: Array<FloatArray>, k: Int): Array<FloatArray> {
        if (k <= 1 || spec.isEmpty()) return spec
        val frames = spec.size
        val bins = spec[0].size
        val pad = k / 2
        val out = Array(frames) { FloatArray(bins) }
        for (b in 0 until bins) {
            val col = FloatArray(frames)
            for (t in 0 until frames) col[t] = spec[t][b]
            val smooth = movingAverage(col, k)
            for (t in 0 until frames) out[t][b] = smooth[t]
        }
        return out
    }

    /** 沿时间轴的中值滤波。 */
    fun medianTime(spec: Array<FloatArray>, k: Int): Array<FloatArray> {
        val frames = spec.size
        if (frames == 0) return spec
        val bins = spec[0].size
        val half = k / 2
        val out = Array(frames) { FloatArray(bins) }
        val buf = FloatArray(k)
        for (t in 0 until frames) {
            for (b in 0 until bins) {
                for (j in 0 until k) {
                    val idx = (t - half + j).coerceIn(0, frames - 1)
                    buf[j] = spec[idx][b]
                }
                java.util.Arrays.sort(buf)
                out[t][b] = buf[k / 2]
            }
        }
        return out
    }

    /** 沿频率轴的中值滤波。 */
    fun medianFreq(spec: Array<FloatArray>, k: Int): Array<FloatArray> {
        val frames = spec.size
        if (frames == 0) return spec
        val bins = spec[0].size
        val half = k / 2
        val out = Array(frames) { FloatArray(bins) }
        val buf = FloatArray(k)
        for (t in 0 until frames) {
            val row = spec[t]
            for (b in 0 until bins) {
                for (j in 0 until k) {
                    val idx = (b - half + j).coerceIn(0, bins - 1)
                    buf[j] = row[idx]
                }
                java.util.Arrays.sort(buf)
                out[t][b] = buf[k / 2]
            }
        }
        return out
    }

    /**
     * 带限多相 sinc 重采样。
     *
     * 关键点：核函数**预计算**成 (相位 × 抽头) 表。
     * 早期实现每个抽头都调用 sin/cos，4 分钟歌曲要 3.4 亿次三角函数（真机上多花 100s）。
     */
    fun resample(x: FloatArray, srcRate: Int, dstRate: Int,
                 taps: Int = 32, phases: Int = 128): FloatArray {
        if (srcRate == dstRate) return x
        val ratio = dstRate.toDouble() / srcRate
        val nOut = (x.size * ratio).toInt()
        if (nOut <= 0) return FloatArray(0)

        val cutoff = min(1.0, ratio) * 0.92
        val half = taps / 2
        val kernel = Array(phases) { p ->
            val frac = p.toDouble() / phases
            val k = DoubleArray(taps)
            var sum = 0.0
            for (j in 0 until taps) {
                val off = j - half
                val dist = frac + off
                if (abs(dist) > half) continue
                val sArg = cutoff * dist
                val sinc = if (abs(sArg) < 1e-9) 1.0 else sin(Math.PI * sArg) / (Math.PI * sArg)
                val win = 0.54 + 0.46 * cos(Math.PI * dist / half)
                k[j] = sinc * win
                sum += k[j]
            }
            if (abs(sum) > 1e-12) for (j in 0 until taps) k[j] /= sum
            k
        }

        val out = FloatArray(nOut)
        val size = x.size
        for (i in 0 until nOut) {
            val pos = i / ratio
            val i0 = Math.floor(pos).toInt()
            var ph = ((pos - i0) * phases).toInt()
            if (ph < 0) ph = 0
            if (ph >= phases) ph = phases - 1
            val k = kernel[ph]
            var acc = 0.0
            val base = i0 - half
            var j = 0
            while (j < taps) {
                val idx = base + j
                if (idx >= 0 && idx < size) acc += x[idx] * k[j]
                j++
            }
            out[i] = acc.toFloat()
        }
        return out
    }

    /**
     * 一阶高通（截止约 5Hz），做直流阻断。
     * 注意：不能用移动平均相减——那会变成梳状滤波，给谐波染色。
     */
    fun dcBlock(x: FloatArray, sampleRate: Int): FloatArray {
        val a = kotlin.math.exp(-2.0 * Math.PI * 5.0 / sampleRate).toFloat()
        val out = FloatArray(x.size)
        var prevX = 0f
        var prevY = 0f
        for (i in x.indices) {
            val y = a * (prevY + x[i] - prevX)
            out[i] = y
            prevX = x[i]
            prevY = y
        }
        return out
    }

    fun rmsDb(x: FloatArray): Double {
        if (x.isEmpty()) return -120.0
        var sum = 0.0
        for (v in x) sum += v.toDouble() * v
        val rms = Math.sqrt(sum / x.size)
        return 20.0 * Math.log10(rms + 1e-12)
    }

    fun expDecayTable(size: Int, tauMs: Double, sampleRate: Int): FloatArray =
        FloatArray(size) { i -> exp(-i / (tauMs * 1e-3 * sampleRate)).toFloat() }
}
