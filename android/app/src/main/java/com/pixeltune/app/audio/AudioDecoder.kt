package com.pixeltune.app.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.pixeltune.audio.dsp.Signals
import com.pixeltune.audio.model.EngineException
import com.pixeltune.audio.model.ErrorCode
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 用系统 MediaExtractor + MediaCodec 解码任意受支持音频为单声道 PCM。
 * 不依赖 FFmpeg，避免包体与许可证问题。
 */
object AudioDecoder {

    data class Decoded(
        val pcm: FloatArray,
        val sampleRate: Int,
        val durationSec: Double,
        val channels: Int,
        val mime: String
    )

    private class FloatList(initial: Int = 1 shl 16) {
        var data = FloatArray(initial)
        var size = 0
        fun add(v: Float) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = v
        }
        fun toArray(): FloatArray = data.copyOf(size)
    }

    fun decode(context: Context, uri: Uri, targetRate: Int = 22050,
               onProgress: (Float) -> Unit = {}): Decoded {
        val extractor = MediaExtractor()
        var tempFile: File? = null
        try {
            tempFile = attachSource(context, uri, extractor)
        } catch (e: Exception) {
            extractor.release()
            android.util.Log.e("PixelTune", "open/decode source failed: $uri", e)
            throw EngineException(ErrorCode.DECODE_FAILED, "无法读取音频文件", e)
        }

        var trackIndex = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) {
                trackIndex = i
                format = f
                break
            }
        }
        if (trackIndex < 0 || format == null) {
            extractor.release()
            throw EngineException(ErrorCode.UNSUPPORTED_FORMAT, "该文件不包含音频轨道")
        }
        extractor.selectTrack(trackIndex)

        val mime = format.getString(MediaFormat.KEY_MIME) ?: "audio/unknown"
        val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION))
            format.getLong(MediaFormat.KEY_DURATION) else 0L

        val tStart = System.currentTimeMillis()
        val codec = try {
            MediaCodec.createDecoderByType(mime)
        } catch (e: Exception) {
            extractor.release()
            throw EngineException(ErrorCode.UNSUPPORTED_FORMAT, "设备不支持该音频格式：$mime", e)
        }

        var srcRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var srcChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
        var pcmEncoding = MediaCodecInfoEncoder.encodingOf(format)

        codec.configure(format, null, null, 0)
        codec.start()

        val estimatedSamples = if (durationUs > 0) {
            ((durationUs / 1_000_000.0) * srcRate * 1.05).toInt().coerceIn(1 shl 16, 1 shl 25)
        } else 1 shl 18
        val out = FloatList(estimatedSamples)
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var sawFloatOutput = pcmEncoding == android.media.AudioFormat.ENCODING_PCM_FLOAT

        try {
            while (!outputDone) {
                var progressed = false
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(0)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                        progressed = true
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 0)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        progressed = true
                        val f = codec.outputFormat
                        if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            srcRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            srcChannels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                        if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            sawFloatOutput = f.getInteger(MediaFormat.KEY_PCM_ENCODING) ==
                                android.media.AudioFormat.ENCODING_PCM_FLOAT
                        }
                    }
                    outIdx >= 0 -> {
                        progressed = true
                        val buf = codec.getOutputBuffer(outIdx)!!
                        if (info.size > 0) {
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            appendPcm(buf, srcChannels, sawFloatOutput, out)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        if (durationUs > 0) {
                            onProgress((info.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f))
                        }
                    }
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (inputDone && info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                    }
                }
                if (!progressed) Thread.sleep(1)
            }
        } finally {
            try {
                codec.stop()
            } catch (_: Exception) {
            }
            codec.release()
            extractor.release()
            tempFile?.delete()
        }

        val mono = out.toArray()
        android.util.Log.d("PixelTune", "decoded ${mono.size} samples in " +
            "${(System.currentTimeMillis() - tStart)}ms (src ${srcRate}Hz, ${srcChannels}ch)")
        if (mono.isEmpty()) {
            throw EngineException(ErrorCode.DECODE_FAILED, "解码结果为空")
        }
        val resampled = if (srcRate != targetRate) Signals.resample(mono, srcRate, targetRate) else mono
        return Decoded(
            pcm = resampled,
            sampleRate = targetRate,
            durationSec = resampled.size.toDouble() / targetRate,
            channels = srcChannels,
            mime = mime
        )
    }

    private fun appendPcm(buf: ByteBuffer, channels: Int, isFloat: Boolean, out: FloatList) {
        buf.order(ByteOrder.LITTLE_ENDIAN)
        if (isFloat) {
            val count = buf.remaining() / 4
            val fb = buf.asFloatBuffer()
            var i = 0
            while (i + channels <= count) {
                var sum = 0f
                for (c in 0 until channels) sum += fb.get(i + c)
                out.add(sum / channels)
                i += channels
            }
        } else {
            val count = buf.remaining() / 2
            val sb = buf.asShortBuffer()
            var i = 0
            while (i + channels <= count) {
                var sum = 0f
                for (c in 0 until channels) sum += sb.get(i + c) / 32768f
                out.add(sum / channels)
                i += channels
            }
        }
    }

    /**
     * 把 URI 接到 MediaExtractor 上。
     * - file:// 直接用路径（部分设备上 openAssetFileDescriptor 对 file scheme 不可靠）
     * - content:// 未知长度时落盘到 cache（云盘/部分 SAF provider 会返回 UNKNOWN_LENGTH）
     */
    private fun attachSource(context: Context, uri: Uri, extractor: MediaExtractor): File? {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val path = uri.path ?: throw IOException("invalid file uri")
            extractor.setDataSource(path)
            return null
        }
        val afd = context.contentResolver.openAssetFileDescriptor(uri, "r")
            ?: throw IOException("cannot open uri")
        afd.use {
            if (it.declaredLength >= 0) {
                extractor.setDataSource(it.fileDescriptor, it.startOffset, it.declaredLength)
                return null
            }
            val tmp = File(context.cacheDir, "decode_${System.currentTimeMillis()}.bin")
            context.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { out -> input.copyTo(out, 1 shl 16) }
            } ?: throw IOException("cannot read stream")
            extractor.setDataSource(tmp.absolutePath)
            return tmp
        }
    }

    /** 快速读取时长（不解码），用于导入页展示。 */
    fun probe(context: Context, uri: Uri): Pair<String, Long> {
        val extractor = MediaExtractor()
        var temp: File? = null
        return try {
            temp = attachSource(context, uri, extractor)
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    val dur = if (f.containsKey(MediaFormat.KEY_DURATION))
                        f.getLong(MediaFormat.KEY_DURATION) / 1000 else 0L
                    return mime.substringAfter('/').uppercase() to dur
                }
            }
            "UNKNOWN" to 0L
        } catch (e: Exception) {
            android.util.Log.w("PixelTune", "probe failed: $uri", e)
            "UNKNOWN" to 0L
        } finally {
            extractor.release()
            temp?.delete()
        }
    }
}

private object MediaCodecInfoEncoder {
    fun encodingOf(format: MediaFormat): Int {
        return if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
            format.getInteger(MediaFormat.KEY_PCM_ENCODING)
        } else {
            android.media.AudioFormat.ENCODING_PCM_16BIT
        }
    }
}
