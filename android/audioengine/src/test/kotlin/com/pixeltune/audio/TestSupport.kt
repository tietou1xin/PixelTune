package com.pixeltune.audio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

object TestSupport {

    fun loadWav(name: String): Pair<FloatArray, Int> {
        val res = TestSupport::class.java.classLoader
            ?.getResourceAsStream("testdata/$name.wav")
            ?: error("missing testdata/$name.wav")
        val bytes = res.readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(String(bytes, 0, 4) == "RIFF")
        var pos = 12
        var channels = 1
        var sampleRate = 44100
        var bits = 16
        var dataOffset = -1
        var dataSize = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            val size = buf.getInt(pos + 4)
            if (id == "fmt ") {
                channels = buf.getShort(pos + 10).toInt()
                sampleRate = buf.getInt(pos + 12)
                bits = buf.getShort(pos + 22).toInt()
            } else if (id == "data") {
                dataOffset = pos + 8
                dataSize = size
                break
            }
            pos += 8 + size + (size and 1)
        }
        require(dataOffset > 0 && bits == 16)
        val frames = dataSize / (2 * channels)
        val out = FloatArray(frames)
        var i = dataOffset
        for (f in 0 until frames) {
            var sum = 0f
            for (c in 0 until channels) {
                val s = buf.getShort(i)
                sum += s / 32768f
                i += 2
            }
            out[f] = sum / channels
        }
        return out to sampleRate
    }

    data class Detected(val start: Double, val dur: Double, val pitch: Int)

    /** 与 prototype/evaluate.py 相同的匹配规则：重叠 ≥30% 记一次匹配。 */
    fun melodyAccuracy(gt: List<GroundTruth.N>, det: List<Detected>): Double {
        if (gt.isEmpty()) return 0.0
        var pc = 0
        for (g in gt) {
            val gEnd = g.start + g.dur
            var best: Detected? = null
            var bestOverlap = 0.0
            for (d in det) {
                val ov = minOf(gEnd, d.start + d.dur) - maxOf(g.start, d.start)
                if (ov > bestOverlap) {
                    bestOverlap = ov
                    best = d
                }
            }
            if (best == null || bestOverlap < 0.3 * g.dur) continue
            val delta = best.pitch - g.pitch
            if (delta == 0 || abs(delta) % 12 == 0) pc++
        }
        return pc.toDouble() / gt.size
    }

    fun wavHeader(bytes: ByteArray): Map<String, Int> {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(String(bytes, 0, 4) == "RIFF")
        require(String(bytes, 8, 4) == "WAVE")
        val channels = buf.getShort(22).toInt()
        val rate = buf.getInt(24)
        val bits = buf.getShort(34).toInt()
        val dataSize = buf.getInt(40)
        return mapOf("channels" to channels, "rate" to rate, "bits" to bits, "data" to dataSize)
    }

    fun writeTempWav(bytes: ByteArray, name: String): File {
        val f = File(System.getProperty("java.io.tmpdir"), name)
        f.writeBytes(bytes)
        return f
    }
}
