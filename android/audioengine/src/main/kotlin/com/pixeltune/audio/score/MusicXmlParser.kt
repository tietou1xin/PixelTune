package com.pixeltune.audio.score

import java.io.ByteArrayInputStream
import java.io.IOException
import javax.xml.parsers.SAXParserFactory
import kotlin.math.max
import org.xml.sax.Attributes
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

/**
 * MusicXML 解析器（score-partwise）。
 *
 * 支持常见子集：
 * * <divisions> / <time> / <key> / <sound tempo>
 * * <note> 的音高（step/alter/octave）与 <duration>（以 divisions 为单位的拍数）
 * * <backup> / <forward>（多声部/多谱表的时间游标）
 * * <chord/>（与前一音同时发声）
 * * <rest/>（休止，仅推进时间）
 *
 * 变速/连线/装饰音 v1 忽略（连线按独立音处理，可能轻微重复触发）。
 * SAX 实现，Android 与 JVM 通用，无第三方依赖。
 */
object MusicXmlParser {

    class MusicXmlParseException(message: String, cause: Throwable? = null) : IOException(message, cause)

    fun parse(bytes: ByteArray): ParsedScore {
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = false
        // 离线友好：不联网抓取外部 DTD，也不做 DTD 校验（MusicXML 可安全跳过）
        runCatching { factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/validation", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        val handler = Handler()
        try {
            val parser = factory.newSAXParser()
            val reader = parser.xmlReader
            // 任何外部实体（含 DTD）一律返回空，杜绝网络访问与 XXE
            reader.entityResolver = org.xml.sax.EntityResolver { _, _ ->
                org.xml.sax.InputSource(java.io.StringReader(""))
            }
            reader.contentHandler = handler
            reader.parse(org.xml.sax.InputSource(ByteArrayInputStream(bytes)))
        } catch (e: SAXException) {
            throw MusicXmlParseException("MusicXML 解析失败: ${e.message}", e)
        } catch (e: Exception) {
            throw MusicXmlParseException("MusicXML 解析失败: ${e.message}", e)
        }
        return handler.build()
    }

    private class Handler : DefaultHandler() {
        // 输出
        private val tracks = ArrayList<ScoreTrack>()
        private var bpm = 120.0
        private var num = 4
        private var den = 4
        private var title = ""

        // 当前 part
        private var partId = ""
        private var partName = "Part"
        private var partNotes = ArrayList<ScoreNote>()
        private var divisions = 1
        private var cursorBeats = 0.0      // 当前写指针（拍）
        private var lastNoteStartBeat = 0.0 // 供 <chord/> 使用
        private var lastNoteDurBeats = 0.0

        // 元素栈与文本暂存
        private val stack = ArrayList<String>()
        private val text = StringBuilder()

        // 当前 <note> 临时状态
        private var inNote = false
        private var noteStep = ""
        private var noteAlter = 0
        private var noteOctave = 4
        private var noteDurationDiv = 0
        private var noteIsRest = false
        private var noteIsChord = false
        private var noteVelocity = 0.8f

        // 当前 <measure> 内的 backup/forward 已在 note 之外处理

        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
            val name = qName ?: localName ?: return
            stack.add(name)
            text.setLength(0)
            when (name) {
                "part" -> {
                    partId = attributes?.getValue("id") ?: ""
                    partNotes = ArrayList()
                    cursorBeats = 0.0
                    divisions = 1
                }
                "part-name" -> {
                    // 文本在 endElement 时读取
                }
                "sound" -> {
                    val t = attributes?.getValue("tempo")
                    if (t != null) runCatching {
                        val v = t.toDouble()
                        if (v in 20.0..400.0) bpm = v
                    }
                }
                "note" -> {
                    inNote = true
                    noteStep = ""
                    noteAlter = 0
                    noteOctave = 4
                    noteDurationDiv = 0
                    noteIsRest = false
                    noteIsChord = false
                    noteVelocity = 0.8f
                }
                "rest" -> noteIsRest = true
                "chord" -> noteIsChord = true
                "pitch" -> { /* 子元素处理 */ }
                "unpitched" -> noteIsRest = true
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            text.append(ch, start, length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val name = qName ?: localName ?: return
            val content = text.toString().trim()
            when (name) {
                "part-name" -> if (content.isNotEmpty()) partName = content
                "work-title", "movement-title" -> if (title.isEmpty() && content.isNotEmpty()) title = content
                "divisions" -> content.toIntOrNull()?.let { if (it > 0) divisions = it }
                "beats" -> content.toIntOrNull()?.let { num = it }
                "beat-type" -> content.toIntOrNull()?.let { den = it }
                "step" -> if (inNote) noteStep = content
                "alter" -> if (inNote) noteAlter = content.toIntOrNull() ?: (content.toDoubleOrNull()?.toInt() ?: 0)
                "octave" -> if (inNote) noteOctave = content.toIntOrNull() ?: 4
                "duration" -> {
                    if (inNote) noteDurationDiv = content.toIntOrNull() ?: 0
                    else if (stack.contains("backup") || stack.contains("forward")) {
                        noteDurationDiv = content.toIntOrNull() ?: 0
                    }
                }
                "velocity" -> if (inNote) content.toDoubleOrNull()?.let {
                    noteVelocity = (it / 127.0).toFloat().coerceIn(0.1f, 1f)
                }
                "backup" -> {
                    val durBeats = noteDurationDiv.toDouble() / divisions
                    cursorBeats = max(0.0, cursorBeats - durBeats)
                }
                "forward" -> {
                    val durBeats = noteDurationDiv.toDouble() / divisions
                    cursorBeats += durBeats
                }
                "note" -> {
                    val durBeats = noteDurationDiv.toDouble() / divisions
                    if (durBeats > 0) {
                        if (noteIsRest) {
                            cursorBeats += durBeats
                            lastNoteStartBeat = cursorBeats
                            lastNoteDurBeats = 0.0
                        } else if (noteStep.isNotEmpty()) {
                            val midi = stepToMidi(noteStep, noteAlter, noteOctave)
                            val start = if (noteIsChord) lastNoteStartBeat else cursorBeats
                            partNotes.add(
                                ScoreNote(
                                    pitch = midi,
                                    startBeat = start,
                                    durBeats = max(0.05, durBeats),
                                    velocity = noteVelocity,
                                    channelIndex = partNotes.size,
                                    voiceHint = VoiceHint.UNKNOWN
                                )
                            )
                            if (!noteIsChord) {
                                cursorBeats += durBeats
                                lastNoteStartBeat = start
                                lastNoteDurBeats = durBeats
                            }
                        }
                    }
                    inNote = false
                }
                "part" -> {
                    if (partNotes.isNotEmpty()) {
                        tracks.add(ScoreTrack(if (partName.isNotBlank()) partName else partId, partNotes.sortedBy { it.startBeat }))
                    }
                }
            }
            if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
            text.setLength(0)
        }

        fun build(): ParsedScore {
            if (tracks.isEmpty()) throw MusicXmlParseException("MusicXML 中没有找到音符")
            return ParsedScore(
                tracks = tracks,
                bpm = if (bpm in 20.0..400.0) bpm else 120.0,
                timeSigNumerator = num,
                timeSigDenominator = den,
                title = title
            )
        }

        private fun stepToMidi(step: String, alter: Int, octave: Int): Int {
            val semi = when (step.uppercase()) {
                "C" -> 0; "D" -> 2; "E" -> 4; "F" -> 5; "G" -> 7; "A" -> 9; "B" -> 11; else -> 0
            }
            return ((octave + 1) * 12 + semi + alter).coerceIn(0, 127)
        }
    }
}
