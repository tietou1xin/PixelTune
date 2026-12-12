package com.pixeltune.audio.render

import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File

object WavWriter {

    /** FloatArray（单声道或交织立体声）→ 16bit PCM WAV 字节。 */
    fun toWavBytes(samples: FloatArray, sampleRate: Int, channels: Int = 2): ByteArray {
        val frames = samples.size / channels
        val dataSize = frames * channels * 2
        val out = ByteArrayOutputStream(44 + dataSize)
        fun writeInt(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
            out.write((v shr 16) and 0xFF)
            out.write((v shr 24) and 0xFF)
        }
        fun writeShort(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeInt(36 + dataSize)
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        writeInt(16)
        writeShort(1) // PCM
        writeShort(channels)
        writeInt(sampleRate)
        writeInt(sampleRate * channels * 2)
        writeShort(channels * 2)
        writeShort(16)
        out.write("data".toByteArray(Charsets.US_ASCII))
        writeInt(dataSize)
        for (v0 in samples) {
            var v = v0
            if (v > 1f) v = 1f
            if (v < -1f) v = -1f
            val s = (v * 32767f).toInt()
            writeShort(s and 0xFFFF)
        }
        return out.toByteArray()
    }

    /**
     * 流式写 WAV：边转换边写盘，避免“单声道 + 立体声 + 字节数组”同时驻留导致 OOM。
     * 大文件（>10 分钟）必须走这条路径。
     */
    fun writeToFile(file: File, samples: FloatArray, sampleRate: Int, channels: Int = 2) {
        val frames = samples.size
        val dataSize = frames * channels * 2
        BufferedOutputStream(file.outputStream(), 1 shl 16).use { out ->
            fun i32(v: Int) {
                out.write(v and 0xFF); out.write((v shr 8) and 0xFF)
                out.write((v shr 16) and 0xFF); out.write((v shr 24) and 0xFF)
            }
            fun i16(v: Int) {
                out.write(v and 0xFF); out.write((v shr 8) and 0xFF)
            }
            out.write("RIFF".toByteArray(Charsets.US_ASCII)); i32(36 + dataSize)
            out.write("WAVE".toByteArray(Charsets.US_ASCII))
            out.write("fmt ".toByteArray(Charsets.US_ASCII)); i32(16)
            i16(1); i16(channels); i32(sampleRate); i32(sampleRate * channels * 2)
            i16(channels * 2); i16(16)
            out.write("data".toByteArray(Charsets.US_ASCII)); i32(dataSize)
            val buf = ByteArray(1 shl 15)
            var bi = 0
            for (v0 in samples) {
                var v = v0
                if (v > 1f) v = 1f
                if (v < -1f) v = -1f
                val s = (v * 32767f).toInt()
                for (c in 0 until channels) {
                    val sample = if (c == 0) s else (s * 0.98f).toInt()
                    if (bi + 2 > buf.size) {
                        out.write(buf, 0, bi)
                        bi = 0
                    }
                    buf[bi++] = (sample and 0xFF).toByte()
                    buf[bi++] = ((sample shr 8) and 0xFF).toByte()
                }
            }
            if (bi > 0) out.write(buf, 0, bi)
        }
    }

    fun toStereo(samples: FloatArray): FloatArray {
        val out = FloatArray(samples.size * 2)
        for (i in samples.indices) {
            val v = samples[i]
            out[i * 2] = v
            out[i * 2 + 1] = v * 0.98f
        }
        return out
    }
}
