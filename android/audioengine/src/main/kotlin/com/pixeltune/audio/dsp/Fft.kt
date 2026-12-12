package com.pixeltune.audio.dsp

/**
 * 迭代式 radix-2 复数 FFT。
 *
 * 只在分析阶段使用（n 为 2 的幂），不追求极致的常数因子；
 * 计划内的收益是：可预测、无第三方依赖、便于单元测试。
 */
class Fft(val n: Int) {
    private val cosTable = FloatArray(n / 2)
    private val sinTable = FloatArray(n / 2)
    private val bitRev = IntArray(n)

    init {
        require(n > 1 && (n and (n - 1)) == 0) { "FFT size must be a power of two" }
        for (i in 0 until n / 2) {
            val a = 2.0 * Math.PI * i / n
            cosTable[i] = Math.cos(a).toFloat()
            sinTable[i] = -Math.sin(a).toFloat()
        }
        val bits = Integer.numberOfTrailingZeros(n)
        for (i in 0 until n) {
            var rev = 0
            var x = i
            for (b in 0 until bits) {
                rev = (rev shl 1) or (x and 1)
                x = x shr 1
            }
            bitRev[i] = rev
        }
    }

    /** 原地复数 FFT。re/im 长度必须为 n。 */
    fun transform(re: FloatArray, im: FloatArray) {
        for (i in 0 until n) {
            val j = bitRev[i]
            if (j > i) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            var start = 0
            while (start < n) {
                var k = 0
                var j = start
                while (j < start + half) {
                    val tw = k * step
                    val wr = cosTable[tw]
                    val wi = sinTable[tw]
                    val i1 = j + half
                    val xr = re[i1] * wr - im[i1] * wi
                    val xi = re[i1] * wi + im[i1] * wr
                    re[i1] = re[j] - xr
                    im[i1] = im[j] - xi
                    re[j] += xr
                    im[j] += xi
                    j++
                    k++
                }
                start += size
            }
            size *= 2
        }
    }

    /** 实数输入 → 幅度谱（长度 n/2 + 1）。 */
    fun magnitude(input: FloatArray, out: FloatArray) {
        val re = FloatArray(n)
        val im = FloatArray(n)
        System.arraycopy(input, 0, re, 0, minOf(n, input.size))
        transform(re, im)
        for (i in 0..n / 2) {
            out[i] = Math.hypot(re[i].toDouble(), im[i].toDouble()).toFloat()
        }
    }
}
