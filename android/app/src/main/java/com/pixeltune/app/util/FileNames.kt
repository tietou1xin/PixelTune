package com.pixeltune.app.util

import java.text.Normalizer

/** 统一的文件名/标题清洗：保留中文，只处理文件系统不允许的字符。 */
object FileNames {

    private const val MAX_LEN = 48
    private const val FALLBACK = "未命名乐谱"

    fun clean(raw: String, fallback: String = FALLBACK): String {
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFC).trim()
        if (normalized.isEmpty()) return fallback
        val sb = StringBuilder(normalized.length)
        for (ch in normalized) {
            when {
                ch.code < 0x20 || ch.code == 0x7F -> sb.append('_')
                ch in "\\/:*?\"<>|" -> sb.append('_')
                else -> sb.append(ch)
            }
        }
        var s = sb.toString()
            .replace(Regex("\\s+"), " ")
            .trim(' ', '.', '_')
        if (s.length > MAX_LEN) s = s.take(MAX_LEN).trimEnd(' ', '.', '_')
        return s.ifBlank { fallback }
    }

    fun titleFromFileName(fileName: String, fallback: String = FALLBACK): String =
        clean(fileName.substringBeforeLast('.'), fallback)

    fun exportName(title: String, styleShort: String): String {
        val base = clean(title)
        val tag = styleShort.trim()
        return if (tag.isBlank()) "${base}_8bit.wav" else "${base}_${tag}_8bit.wav"
    }

    fun withWav(name: String): String {
        val clean = clean(name)
        return if (clean.endsWith(".wav", ignoreCase = true)) clean else "$clean.wav"
    }
}
