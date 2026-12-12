package com.pixeltune.audio.analysis

import kotlin.math.abs
import kotlin.math.roundToInt

data class PitchTrack(
    val midi: FloatArray,
    val salience: FloatArray,
    val confidence: Float
)

object PitchTracker {

    /**
     * Viterbi 单音音高追踪。
     *
     * 状态 = rest + 音高区间内每个半音；发射代价 = -归一化显著度；
     * 转移代价惩罚大跳（允许八度跳但不去鼓励）。
     */
    fun track(
        salience: Spec,
        pitchLo: Int = 36,
        pitchHi: Int = 96,
        restCost: Float = 0.55f,
        lamStep: Float = 0.35f,
        lamJump: Float = 0.8f
    ): PitchTrack {
        val frames = salience.frames
        val a = (pitchLo - MIDI_LO).coerceIn(0, N_PITCH - 1)
        val b = (pitchHi - MIDI_LO + 1).coerceIn(a + 1, N_PITCH)
        val nP = b - a
        val nStates = nP + 1
        val rest = nP

        val obs = Array(frames) { FloatArray(nP) { i -> salience[it, a + i] } }

        // 每帧用 95 分位归一化，保证发射代价可比
        val emission = Array(frames) { t ->
            val row = obs[t].clone()
            java.util.Arrays.sort(row)
            val ref = row[((nP - 1) * 0.95).toInt().coerceIn(0, nP - 1)] + 1e-6f
            FloatArray(nP) { i -> -(obs[t][i] / ref) }
        }

        val trans = Array(nStates) { DoubleArray(nStates) { 0.2 } }
        for (i in 0 until nP) {
            for (j in 0 until nP) {
                val d = abs(i - j)
                var c = lamStep * d
                if (d > 2 && d != 12) c += lamJump
                trans[i][j] = c.toDouble()
            }
        }

        val cost = Array(frames) { DoubleArray(nStates) }
        val back = Array(frames) { IntArray(nStates) }
        for (s in 0 until nP) cost[0][s] = emission[0][s].toDouble()
        cost[0][rest] = -restCost.toDouble()

        val prevCost = DoubleArray(nStates)
        for (t in 1 until frames) {
            System.arraycopy(cost[t - 1], 0, prevCost, 0, nStates)
            val cur = cost[t]
            val bk = back[t]
            for (s in 0 until nStates) {
                var best = Double.MAX_VALUE
                var bestIdx = 0
                for (p in 0 until nStates) {
                    val c = prevCost[p] + trans[p][s]
                    if (c < best) {
                        best = c
                        bestIdx = p
                    }
                }
                bk[s] = bestIdx
                cur[s] = best + if (s == rest) -restCost.toDouble() else emission[t][s].toDouble()
            }
        }

        val states = IntArray(frames)
        var bestFinal = Double.MAX_VALUE
        var bestState = 0
        for (s in 0 until nStates) {
            if (cost[frames - 1][s] < bestFinal) {
                bestFinal = cost[frames - 1][s]
                bestState = s
            }
        }
        states[frames - 1] = bestState
        for (t in frames - 1 downTo 1) states[t - 1] = back[t][states[t]]

        val midi = FloatArray(frames) { Float.NaN }
        val sal = FloatArray(frames)
        var confSum = 0.0
        var voiced = 0
        for (t in 0 until frames) {
            val s = states[t]
            if (s != rest) {
                midi[t] = (s + a + MIDI_LO).toFloat()
                sal[t] = -emission[t][s]
                val best = obs[t].maxOrNull() ?: 1f
                confSum += (obs[t][s] / (best + 1e-6f)).toDouble()
                voiced++
            }
        }
        val conf = if (voiced > 0) (confSum / voiced).toFloat().coerceIn(0f, 1f) else 0f
        return PitchTrack(midi, sal, conf)
    }

    /** 平均跳变幅度（半音）：衡量“是否在跟着和弦音跳”。 */
    fun meanJump(midi: FloatArray): Double {
        var sum = 0.0
        var count = 0
        var prev = Float.NaN
        for (v in midi) {
            if (v.isNaN()) continue
            if (!prev.isNaN()) {
                val d = kotlin.math.abs(v - prev)
                if (d > 0.5f) {
                    sum += d
                    count++
                }
            }
            prev = v
        }
        return if (count > 0) sum / count else 0.0
    }

    /** 滑窗众数滤波：对颤音稳健，避免半音偏移。 */
    fun smoothPitch(midi: FloatArray, k: Int = 5): FloatArray {
        val out = FloatArray(midi.size)
        val half = k / 2
        val counts = HashMap<Int, Int>()
        for (t in midi.indices) {
            if (midi[t].isNaN()) {
                out[t] = Float.NaN
                continue
            }
            counts.clear()
            var bestPitch = Float.NaN
            var bestScore = -1.0
            for (i in (t - half)..(t + half)) {
                if (i < 0 || i >= midi.size) continue
                val v = midi[i]
                if (v.isNaN()) continue
                val key = v.roundToInt()
                val c = (counts[key] ?: 0) + 1
                counts[key] = c
            }
            for ((pitch, c) in counts) {
                val score = c - 0.15 * abs(pitch - midi[t])
                if (score > bestScore) {
                    bestScore = score
                    bestPitch = pitch.toFloat()
                }
            }
            out[t] = bestPitch
        }
        return out
    }
}
