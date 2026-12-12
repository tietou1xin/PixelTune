package com.pixeltune.audio.score

import java.io.ByteArrayInputStream
import java.io.IOException
import kotlin.math.max

/**
 * 标准 MIDI 文件（SMF, .mid/.midi）解析器。
 *
 * 支持：
 * * 格式 0（单轨多通道）与格式 1（多轨同步）
 * * 速度 meta（0x51 的 tempo，微秒/四分音符）—— 取首段，并把变速折算为"绝对拍"
 * * 拍号 meta（0x58）
 * * note-on / note-off（含 velocity=0 视作 note-off）、running status
 * * 打击通道 9（0-based）自动标记为鼓轨
 *
 * 变速曲目：为避免复杂的时间换算误差，先把 tick 按 tempo map 映射到"绝对秒"，
 * 再用首段 bpm 换算成拍。v1 不做逐段变速重排（多数流行歌速度恒定）。
 *
 * 纯 JVM，无第三方依赖。
 */
object MidiParser {

    class MidiParseException(message: String, cause: Throwable? = null) : IOException(message, cause)

    fun parse(bytes: ByteArray): ParsedScore {
        if (bytes.size < 14) throw MidiParseException("文件过小，不是有效 MIDI")
        val input = ByteArrayInputStream(bytes)
        val header = readChunk(input)
        if (header.id != "MThd") throw MidiParseException("缺少 MThd 头")
        val h = header.data
        val format = u16(h, 0)
        val nTracks = u16(h, 2)
        val division = u16(h, 4)
        if (format > 1) throw MidiParseException("不支持的 MIDI 格式 $format")

        var ticksPerQuarter = 480
        var smpte = false
        if (division and 0x8000 != 0) {
            // SMPTE 时间：-frames/s & ticks/frame，逐帧换算更复杂，v1 用近似
            smpte = true
            val fps = 256 - (division shr 8)
            val ticksPerFrame = division and 0xFF
            ticksPerQuarter = fps * ticksPerFrame
        } else {
            ticksPerQuarter = division
        }

        // ---- 第一遍：收集所有轨的原始事件（绝对 tick），并构建速度地图 ----
        val trackChunks = ArrayList<List<RawTrackEvent>>()
        repeat(nTracks) {
            val chunk = try {
                readChunk(input)
            } catch (e: Exception) {
                null
            } ?: return@repeat
            if (chunk.id != "MTrk") return@repeat
            trackChunks.add(readTrack(chunk.data))
        }
        if (trackChunks.isEmpty()) throw MidiParseException("没有有效的 MTrk 轨道")

        // 速度地图（tick -> 累计秒），默认 120 BPM = 500000us/qn
        val tempoEvents = ArrayList<Triple<Long, Int, Int>>() // tick, microsPerQuarter, order
        for (tr in trackChunks) {
            for (e in tr) {
                if (e.status == 0xFF && e.metaType == 0x51 && e.metaData != null && e.metaData.size >= 3) {
                    val us = ((e.metaData[0].toInt() and 0xFF) shl 16) or
                        ((e.metaData[1].toInt() and 0xFF) shl 8) or
                        (e.metaData[2].toInt() and 0xFF)
                    tempoEvents.add(Triple(e.tick, us, tempoEvents.size))
                }
            }
        }
        tempoEvents.sortWith(compareBy({ it.first }, { it.third }))
        val firstTempoUs = tempoEvents.firstOrNull()?.second ?: 500000
        val firstBpm = 60_000_000.0 / firstTempoUs

        // tick -> 秒，用速度地图分段积分
        fun tickToSeconds(tick: Long): Double {
            if (tempoEvents.isEmpty()) return tick.toDouble() / ticksPerQuarter * (firstTempoUs / 1e6)
            var sec = 0.0
            var lastTick = 0L
            var lastUs = 500000.0
            for ((t, us, _) in tempoEvents) {
                if (t >= tick) break
                sec += (t - lastTick).toDouble() / ticksPerQuarter * (lastUs / 1e6)
                lastTick = t
                lastUs = us.toDouble()
            }
            sec += (tick - lastTick).toDouble() / ticksPerQuarter * (lastUs / 1e6)
            return sec
        }
        fun secToBeat(sec: Double): Double = sec / (60.0 / firstBpm)

        // 拍号
        var num = 4
        var den = 4
        outer@ for (tr in trackChunks) {
            for (e in tr) {
                if (e.status == 0xFF && e.metaType == 0x58 && e.metaData != null && e.metaData.size >= 2) {
                    num = e.metaData[0].toInt() and 0xFF
                    den = 1 shl (e.metaData[1].toInt() and 0xFF)
                    break@outer
                }
            }
        }

        // ---- 第二遍：把 note-on/off 配对成音符 ----
        val tracks = ArrayList<ScoreTrack>()
        var title = ""
        for ((tIdx, tr) in trackChunks.withIndex()) {
            // 配对：key = (channel shl 8) or pitch
            val open = HashMap<Int, MutableList<Triple<Long, Int, Float>>>() // key -> [(startTick, channel, vel)]
            val notes = ArrayList<ScoreNote>()
            var isDrum = false
            var trackName = "Track ${tIdx + 1}"
            for (e in tr) {
                if (e.status == 0xFF) {
                    when (e.metaType) {
                        0x03, 0x04 -> e.metaData?.let { d ->
                            val s = String(d, Charsets.UTF_8).trim()
                            if (s.isNotEmpty()) {
                                trackName = s
                                if (title.isEmpty() && e.metaType == 0x03) title = s
                            }
                        }
                    }
                    continue
                }
                val statusType = e.status and 0xF0
                val channel = e.status and 0x0F
                if (channel == 9) isDrum = true
                if (statusType == 0x90 && e.data2 > 0) {
                    val key = (channel shl 8) or e.data1
                    open.getOrPut(key) { ArrayList() }
                        .add(Triple(e.tick, channel, (e.data2 / 127f).coerceIn(0.05f, 1f)))
                } else if (statusType == 0x80 || (statusType == 0x90 && e.data2 == 0)) {
                    val key = (channel shl 8) or e.data1
                    val list = open[key] ?: continue
                    if (list.isEmpty()) continue
                    val (startTick, ch, vel) = list.removeAt(0)
                    val durTicks = max(1L, e.tick - startTick)
                    val startSec = tickToSeconds(startTick)
                    val endSec = tickToSeconds(startTick + durTicks)
                    notes.add(
                        ScoreNote(
                            pitch = e.data1.coerceIn(0, 127),
                            startBeat = secToBeat(startSec),
                            durBeats = max(0.01, secToBeat(endSec) - secToBeat(startSec)),
                            velocity = vel,
                            channelIndex = if (tIdx == 0) ch else ch,
                            voiceHint = if (isDrum) VoiceHint.DRUM else VoiceHint.UNKNOWN
                        )
                    )
                }
            }
            // 未闭合的 note-on：给一个默认短时长
            for ((key, list) in open) {
                val ch = (key shr 8) and 0x0F
                val pitch = key and 0xFF
                for ((startTick, _, vel) in list) {
                    val startSec = tickToSeconds(startTick)
                    notes.add(
                        ScoreNote(pitch, secToBeat(startSec), 0.5, vel, ch,
                            if (isDrum) VoiceHint.DRUM else VoiceHint.UNKNOWN)
                    )
                }
            }
            if (notes.isNotEmpty()) {
                tracks.add(ScoreTrack(trackName, notes.sortedBy { it.startBeat }, isDrum))
            }
        }
        if (tracks.isEmpty()) throw MidiParseException("MIDI 中没有音符")

        val warnings = ArrayList<String>()
        if (smpte) warnings.add("检测到 SMPTE 时间制，速度按近似处理")
        if (tempoEvents.map { it.second }.distinct().size > 1) warnings.add("检测到变速，已近似为恒定速度")
        return ParsedScore(
            tracks = tracks,
            bpm = if (firstBpm in 20.0..400.0) firstBpm else 120.0,
            timeSigNumerator = num,
            timeSigDenominator = den,
            title = title,
            warnings = warnings
        )
    }

    // ---- 二进制读取辅助 ----
    private class Chunk(val id: String, val data: ByteArray)

    private fun readChunk(input: ByteArrayInputStream): Chunk {
        val id = readN(input, 4) ?: throw MidiParseException("读取块 ID 失败")
        val lenBytes = readN(input, 4) ?: throw MidiParseException("读取块长度失败")
        val len = ((lenBytes[0].toInt() and 0xFF) shl 24) or ((lenBytes[1].toInt() and 0xFF) shl 16) or
            ((lenBytes[2].toInt() and 0xFF) shl 8) or (lenBytes[3].toInt() and 0xFF)
        val data = readN(input, len) ?: throw MidiParseException("读取块数据失败")
        return Chunk(String(id, Charsets.US_ASCII), data)
    }

    private fun readN(input: ByteArrayInputStream, n: Int): ByteArray? {
        if (n < 0) return null
        val buf = ByteArray(n)
        var read = 0
        while (read < n) {
            val r = input.read(buf, read, n - read)
            if (r < 0) return if (read == 0) null else buf.copyOf(read)
            read += r
        }
        return buf
    }

    private fun u16(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

    /**
     * 读取 MIDI 变长整数（VLQ，大端 base-128）。
     * 返回 (value, nextIndex)。
     */
    private class Vlq(val value: Long, val next: Int)

    private fun readVlq(data: ByteArray, start: Int): Vlq {
        var i = start
        var value = 0L
        while (i < data.size) {
            val b = data[i].toInt() and 0xFF
            i++
            value = (value shl 7) or (b and 0x7F).toLong()
            if (b and 0x80 == 0) break
        }
        return Vlq(value, i)
    }

    /** 读取一条 MTrk 轨道为绝对 tick 的事件列表。 */
    private fun readTrack(data: ByteArray): List<RawTrackEvent> {
        val events = ArrayList<RawTrackEvent>()
        var i = 0
        var runningStatus = -1
        var absTick = 0L
        while (i < data.size) {
            // delta time（变长整数，大端）
            val d = readVlq(data, i)
            absTick += d.value
            i = d.next
            if (i >= data.size) break
            var statusByte = data[i].toInt() and 0xFF
            if (statusByte and 0x80 == 0) {
                // running status
                if (runningStatus < 0) { i++; continue }
                statusByte = runningStatus
            } else {
                i++
                if (statusByte < 0xF0) runningStatus = statusByte
            }
            when {
                statusByte == 0xFF -> {
                    if (i >= data.size) break
                    val metaType = data[i].toInt() and 0xFF
                    i++
                    val lenR = readVlq(data, i)
                    i = lenR.next
                    val len = lenR.value.toInt()
                    val meta = if (lenR.next + len <= data.size) data.copyOfRange(i, i + len) else ByteArray(0)
                    i += len
                    events.add(RawTrackEvent(absTick, 0xFF, 0, 0, metaType, meta))
                }
                statusByte == 0xF0 || statusByte == 0xF7 -> {
                    // sysex：跳过长度 + 数据
                    val lenR = readVlq(data, i)
                    i = lenR.next + lenR.value.toInt()
                }
                else -> {
                    val hi = statusByte and 0xF0
                    val nData = when (hi) {
                        0xC0, 0xD0 -> 1
                        else -> 2
                    }
                    val d1 = if (i < data.size) data[i].toInt() and 0xFF else 0
                    i++
                    val d2 = if (nData == 2) {
                        val v = if (i < data.size) data[i].toInt() and 0xFF else 0
                        i++
                        v
                    } else 0
                    events.add(RawTrackEvent(absTick, statusByte, d1, d2, -1, null))
                }
            }
        }
        return events
    }

    private data class RawTrackEvent(
        val tick: Long, val status: Int, val data1: Int, val data2: Int,
        val metaType: Int, val metaData: ByteArray?
    )
}
