package com.pixeltune.audio.score

import java.io.IOException

/**
 * 统一乐谱入口：按文件名/内容自动选择解析器。
 *
 * 支持：
 * * `.mid` / `.midi` → MIDI
 * * `.musicxml` / `.xml` / `.mxl`(未压缩) → MusicXML
 * * `.txt` / `.jianpu` / `.jp` / 其它 → 简谱文本
 */
object ScoreParser {

    enum class Format { MIDI, MUSICXML, JIANPU }

    fun detectFormat(fileName: String, bytes: ByteArray): Format {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".mid") || lower.endsWith(".midi") -> Format.MIDI
            lower.endsWith(".musicxml") || lower.endsWith(".xml") -> Format.MUSICXML
            lower.endsWith(".jianpu") || lower.endsWith(".jp") || lower.endsWith(".txt") -> Format.JIANPU
            else -> sniff(bytes)
        }
    }

    private fun sniff(bytes: ByteArray): Format {
        if (bytes.size >= 4 && String(bytes, 0, 4, Charsets.US_ASCII) == "MThd") return Format.MIDI
        val head = String(bytes, 0, minOf(bytes.size, 256)).trimStart()
        if (head.startsWith("<?xml") || head.contains("<score-partwise") || head.contains("<score-timewise")) {
            return Format.MUSICXML
        }
        return Format.JIANPU
    }

    fun parse(fileName: String, bytes: ByteArray): ParsedScore {
        val format = detectFormat(fileName, bytes)
        return when (format) {
            Format.MIDI -> MidiParser.parse(bytes)
            Format.MUSICXML -> MusicXmlParser.parse(bytes)
            Format.JIANPU -> JianpuParser.parse(String(bytes, Charsets.UTF_8))
        }
    }

    fun parseText(text: String): ParsedScore = JianpuParser.parse(text)
}
