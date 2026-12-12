package com.pixeltune.app.util

import java.io.File
import kotlin.math.abs
import kotlin.math.max

object Waveform {

    /** 把 PCM 压成 n 个峰值（0..1）。 */
    fun peaks(pcm: FloatArray, n: Int = 160): FloatArray {
        if (pcm.isEmpty() || n <= 0) return FloatArray(0)
        val out = FloatArray(n)
        val per = max(1, pcm.size / n)
        var maxAll = 1e-6f
        for (i in 0 until n) {
            var m = 0f
            val start = i * per
            val end = minOf(pcm.size, start + per)
            for (j in start until end) {
                val v = abs(pcm[j])
                if (v > m) m = v
            }
            out[i] = m
            if (m > maxAll) maxAll = m
        }
        for (i in out.indices) out[i] = (out[i] / maxAll).coerceIn(0f, 1f)
        return out
    }

    /** 从 16bit PCM WAV 读取并生成峰值。 */
    fun peaksFromWavFile(file: File, n: Int = 160): FloatArray {
        if (!file.exists() || file.length() < 44) return FloatArray(0)
        return try {
            val bytes = file.readBytes()
            if (String(bytes, 0, 4) != "RIFF") return FloatArray(0)
            var pos = 12
            var channels = 2
            var bits = 16
            var dataOffset = -1
            var dataSize = 0
            while (pos + 8 <= bytes.size) {
                val id = String(bytes, pos, 4)
                val size = (bytes[pos + 4].toInt() and 0xFF) or
                    ((bytes[pos + 5].toInt() and 0xFF) shl 8) or
                    ((bytes[pos + 6].toInt() and 0xFF) shl 16) or
                    ((bytes[pos + 7].toInt() and 0xFF) shl 24)
                if (id == "fmt ") {
                    channels = ((bytes[pos + 10].toInt() and 0xFF) or
                        ((bytes[pos + 11].toInt() and 0xFF) shl 8))
                    bits = ((bytes[pos + 22].toInt() and 0xFF) or
                        ((bytes[pos + 23].toInt() and 0xFF) shl 8))
                } else if (id == "data") {
                    dataOffset = pos + 8
                    dataSize = size
                    break
                }
                pos += 8 + size + (size and 1)
            }
            if (dataOffset <= 0 || bits != 16) return FloatArray(0)
            val frameBytes = 2 * channels
            val frames = dataSize / frameBytes
            val pcm = FloatArray(frames)
            var p = dataOffset
            for (i in 0 until frames) {
                var sum = 0
                for (c in 0 until channels) {
                    sum += ((bytes[p].toInt() and 0xFF) or (bytes[p + 1].toInt() shl 8)).toShort().toInt()
                    p += 2
                }
                pcm[i] = sum.toFloat() / (channels * 32768f)
            }
            peaks(pcm, n)
        } catch (e: Exception) {
            FloatArray(0)
        }
    }
}

object Formats {
    fun duration(ms: Long): String {
        if (ms <= 0) return "--:--"
        val totalSec = ms / 1000
        val m = totalSec / 60
        val s = totalSec % 60
        return "%d:%02d".format(m, s)
    }

    fun durationSec(sec: Double): String = duration((sec * 1000).toLong())

    /** 播放进度：0 也显示为 0:00（与“未知时长”区分）。 */
    fun position(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        return "%d:%02d".format(total / 60, total % 60)
    }

    /** 引擎输出的调性字符串（C major）→ 中文展示。 */
    fun keyLabel(raw: String): String = raw
        .replace(" major", " 大调")
        .replace(" minor", " 小调")

    fun qualityLabel(raw: String): String = when (raw) {
        "CLEAN" -> "清晰"
        "BALANCED" -> "均衡"
        "DENSE" -> "密集"
        else -> raw
    }

    fun relativeTime(ts: Long): String {
        val diff = System.currentTimeMillis() - ts
        val min = diff / 60000
        return when {
            min < 1 -> "刚刚"
            min < 60 -> "${min} 分钟前"
            min < 60 * 24 -> "${min / 60} 小时前"
            min < 60 * 24 * 30 -> "${min / 60 / 24} 天前"
            else -> "%d-%02d-%02d".format(
                java.util.Calendar.getInstance().apply { timeInMillis = ts }
                    .get(java.util.Calendar.YEAR),
                java.util.Calendar.getInstance().apply { timeInMillis = ts }
                    .get(java.util.Calendar.MONTH) + 1,
                java.util.Calendar.getInstance().apply { timeInMillis = ts }
                    .get(java.util.Calendar.DAY_OF_MONTH)
            )
        }
    }

    fun bpm(bpm: Double): String = if (bpm <= 0) "--" else "%.0f BPM".format(bpm)

    fun percent(v: Float): String = "${(v * 100).toInt()}%"
}
