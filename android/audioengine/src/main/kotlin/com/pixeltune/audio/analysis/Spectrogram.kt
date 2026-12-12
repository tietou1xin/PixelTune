package com.pixeltune.audio.analysis

import com.pixeltune.audio.dsp.Fft
import com.pixeltune.audio.dsp.Signals
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

const val ANALYSIS_SR = 22050
const val N_FFT = 2048
const val HOP = 512
const val MIDI_LO = 21
const val MIDI_HI = 108
const val N_PITCH = MIDI_HI - MIDI_LO + 1
const val FPS = ANALYSIS_SR.toDouble() / HOP

/** 扁平的二维谱（frames × bins），避免大量小对象。 */
class Spec(val frames: Int, val bins: Int) {
    val data = FloatArray(frames * bins)

    operator fun get(t: Int, b: Int): Float = data[t * bins + b]

    operator fun set(t: Int, b: Int, v: Float) {
        data[t * bins + b] = v
    }

    fun frameMax(t: Int): Float {
        var m = 0f
        val base = t * bins
        for (b in 0 until bins) if (data[base + b] > m) m = data[base + b]
        return m
    }
}

object Spectrogram {

    fun midiHz(pitch: Double): Double = 440.0 * 2.0.pow((pitch - 69.0) / 12.0)

    fun stft(x: FloatArray): Spec {
        val win = Signals.hann(N_FFT)
        val pad = N_FFT / 2
        val padded = FloatArray(x.size + 2 * pad)
        for (i in 0 until x.size) padded[i + pad] = x[i]
        // 边界反射
        for (i in 0 until pad) {
            padded[pad - 1 - i] = x[min(i, x.size - 1)]
            padded[pad + x.size + i] = x[max(0, x.size - 1 - i)]
        }
        val frames = 1 + (padded.size - N_FFT) / HOP
        val bins = N_FFT / 2 + 1
        val spec = Spec(frames, bins)
        val fft = Fft(N_FFT)
        val frame = FloatArray(N_FFT)
        val windowed = FloatArray(N_FFT)
        val mag = FloatArray(bins)
        val re = FloatArray(N_FFT)
        val im = FloatArray(N_FFT)
        for (t in 0 until frames) {
            val off = t * HOP
            for (i in 0 until N_FFT) {
                val s = if (off + i < padded.size) padded[off + i] else 0f
                windowed[i] = s * win[i]
            }
            System.arraycopy(windowed, 0, re, 0, N_FFT)
            java.util.Arrays.fill(im, 0f)
            fft.transform(re, im)
            for (b in 0..N_FFT / 2) {
                mag[b] = Math.hypot(re[b].toDouble(), im[b].toDouble()).toFloat()
            }
            for (b in 0..N_FFT / 2) spec[t, b] = mag[b]
            // 复用 frame 的引用避免告警
            System.arraycopy(windowed, 0, frame, 0, N_FFT)
        }
        return spec
    }

    /** 每个半音对应的 FFT bin 区间（±50 cents）。 */
    private val semitoneBins: Array<IntArray> by lazy {
        val binHz = ANALYSIS_SR.toDouble() / N_FFT
        Array(N_PITCH) { i ->
            val p = MIDI_LO + i
            val lo = floor(midiHz(p - 0.5) / binHz).toInt().coerceIn(0, N_FFT / 2)
            val hi = (Math.ceil(midiHz(p + 0.5) / binHz).toInt() + 1).coerceIn(lo + 1, N_FFT / 2 + 1)
            intArrayOf(lo, hi)
        }
    }

    /** 幅度谱 → 半音谱（dB，逐帧减中位数）。 */
    fun logSpec(mag: Spec): Spec {
        val out = Spec(mag.frames, N_PITCH)
        val row = FloatArray(N_PITCH)
        for (t in 0 until mag.frames) {
            for (i in 0 until N_PITCH) {
                val range = semitoneBins[i]
                var m = 0f
                for (b in range[0] until range[1]) {
                    val v = mag[t, b]
                    if (v > m) m = v
                }
                row[i] = 20f * log10(m + 1e-7f)
            }
            val median = medianOf(row)
            for (i in 0 until N_PITCH) out[t, i] = row[i] - median
        }
        return out
    }

    private fun log10(v: Float): Float = (Math.log10(v.toDouble())).toFloat()

    private fun medianOf(values: FloatArray): Float {
        val copy = values.copyOf()
        java.util.Arrays.sort(copy)
        return copy[copy.size / 2]
    }

    /**
     * 谐波/打击分离（时间中值 = 谐波，频率中值 = 打击）。
     *
     * 逐帧、逐 bin 就地计算，不再把整张谱复制成 Array<FloatArray> 或生成中值缓冲，
     * 峰值内存从“mag 的 5 份”降到 3 份（mag + harm + perc）。
     */
    fun hpss(mag: Spec, k: Int = 9): Pair<Spec, Spec> {
        val half = k / 2
        val frames = mag.frames
        val bins = mag.bins
        val harm = Spec(frames, bins)
        val perc = Spec(frames, bins)
        val hBuf = FloatArray(k)
        val pBuf = FloatArray(k)
        for (t in 0 until frames) {
            val hLo = (t - half)
            val hHi = (t + half)
            for (b in 0 until bins) {
                for (j in 0 until k) {
                    val ti = (hLo + j).coerceIn(0, frames - 1)
                    hBuf[j] = mag[ti, b]
                    val bi = (b - half + j).coerceIn(0, bins - 1)
                    pBuf[j] = mag[t, bi]
                }
                java.util.Arrays.sort(hBuf)
                java.util.Arrays.sort(pBuf)
                val h2 = hBuf[half] * hBuf[half]
                val p2 = pBuf[half] * pBuf[half]
                val mask = h2 / (h2 + p2 + 1e-9f)
                val m = mag[t, b]
                harm[t, b] = m * mask
                perc[t, b] = m * (1f - mask)
            }
        }
        return harm to perc
    }

    /** 谐波求和显著度（frames × N_PITCH）。 */
    fun salience(logSpec: Spec, octaveSuppress: Float = 0.20f): Spec {
        val out = Spec(logSpec.frames, N_PITCH)
        val weights = floatArrayOf(1.0f, 0.55f, 0.40f, 0.28f, 0.20f, 0.15f)
        for (h in weights.indices) {
            val shift = (12.0 * log2((h + 1).toDouble())).roundToInt()
            val w = weights[h]
            for (t in 0 until logSpec.frames) {
                val limit = N_PITCH - shift
                for (p in 0 until limit) {
                    out[t, p] += w * logSpec[t, p + shift]
                }
            }
        }
        if (octaveSuppress > 0f) {
            val tmp = out.data.copyOf()
            for (t in 0 until out.frames) {
                for (p in 0 until N_PITCH - 12) {
                    val above = max(tmp[t * N_PITCH + p + 12], 0f)
                    out[t, p] -= octaveSuppress * above
                }
            }
        }
        // 3 帧平滑
        val arr = Array(out.frames) { t -> FloatArray(N_PITCH) { p -> out[t, p] } }
        val smooth = Signals.smoothTime(arr, 3)
        val res = Spec(out.frames, N_PITCH)
        for (t in 0 until out.frames) for (p in 0 until N_PITCH) res[t, p] = smooth[t][p]
        return res
    }

    /**
     * 旋律专用谱：把指定音高以下硬切（默认 58，A#3），并用已识别的低音轨迹做谐波抵消。
     *
     * 动机：真机上“旋律跟着贝斯跑”是最主要的错误来源——贝斯的基频与 2/3/4 次谐波
     * 正好落在主旋律音域内。先识别低音，再把它在 2–5 次谐波位置的能量扣掉。
     */
    fun cancelBass(spec: Spec, bassMidi: FloatArray, floorPitch: Int = 58): Spec {
        val out = Spec(spec.frames, spec.bins)
        System.arraycopy(spec.data, 0, out.data, 0, spec.data.size)
        val weights = floatArrayOf(0f, 0.8f, 0.6f, 0.45f, 0.35f)
        val floorBin = (floorPitch - MIDI_LO).coerceIn(0, spec.bins)
        for (t in 0 until spec.frames) {
            val base = t * spec.bins
            val p = if (t < bassMidi.size) bassMidi[t] else Float.NaN
            var baseLin = 0f
            var i = -1
            if (!p.isNaN()) {
                i = (p.roundToInt() - MIDI_LO)
                if (i in 0 until spec.bins) {
                    baseLin = Math.pow(10.0, (spec.data[base + i] / 20.0)).toFloat()
                }
            }
            // 硬切低音区
            for (b in 0 until floorBin) out.data[base + b] = -60f
            if (i < 0 || baseLin <= 1e-6f) continue
            for (h in 2..5) {
                val j = i + (12.0 * log2(h.toDouble())).roundToInt()
                if (j >= spec.bins) continue
                val cur = Math.pow(10.0, (spec.data[base + j] / 20.0)).toFloat()
                val reduced = max(0f, cur - weights[h - 1] * baseLin)
                out.data[base + j] = (20f * log10(reduced + 1e-9f))
            }
        }
        // 重新做逐帧中位数归一化（与原 logSpec 一致）
        for (t in 0 until out.frames) {
            val row = FloatArray(out.bins) { out[t, it] }
            java.util.Arrays.sort(row)
            val median = row[row.size / 2]
            for (b in 0 until out.bins) out[t, b] -= median
        }
        return out
    }

    /** 复制一份并把指定音高以下的半音衰减（用于抑制贝斯对旋律显著度的污染）。 */
    fun attenuateBelow(spec: Spec, belowPitch: Int, amountDb: Float): Spec {
        val limit = (belowPitch - MIDI_LO).coerceIn(0, spec.bins)
        val out = Spec(spec.frames, spec.bins)
        System.arraycopy(spec.data, 0, out.data, 0, spec.data.size)
        for (t in 0 until out.frames) {
            val base = t * out.bins
            for (b in 0 until limit) out.data[base + b] -= amountDb
        }
        return out
    }

    /** 每帧归一化到 0..1（调参/发射概率使用）。 */
    fun normalizeRows(spec: Spec): Spec {
        val out = Spec(spec.frames, spec.bins)
        for (t in 0 until spec.frames) {
            var mn = Float.MAX_VALUE
            var mx = -Float.MAX_VALUE
            for (b in 0 until spec.bins) {
                val v = spec[t, b]
                if (v < mn) mn = v
                if (v > mx) mx = v
            }
            val range = mx - mn
            for (b in 0 until spec.bins) {
                out[t, b] = if (range < 1e-6f) 0f else (spec[t, b] - mn) / range
            }
        }
        return out
    }

    fun frameTime(t: Int): Double = t.toDouble() * HOP / ANALYSIS_SR

    fun frameTimes(frames: Int): DoubleArray = DoubleArray(frames) { frameTime(it) }

    /** 帧能量（dB，近似）。 */
    fun energyDb(mag: Spec): FloatArray {
        val out = FloatArray(mag.frames)
        for (t in 0 until mag.frames) {
            var sum = 0.0
            for (b in 0 until mag.bins) sum += mag[t, b]
            out[t] = (20.0 * Math.log10(sum + 1e-9)).toFloat()
        }
        return out
    }

    fun hzToPitchIndex(hz: Double): Double = 69.0 + 12.0 * log2(hz / 440.0)
}
