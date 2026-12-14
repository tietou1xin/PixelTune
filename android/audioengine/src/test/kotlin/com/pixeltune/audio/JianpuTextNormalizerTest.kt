package com.pixeltune.audio

import com.pixeltune.audio.score.JianpuTextNormalizer
import com.pixeltune.audio.score.JianpuParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JianpuTextNormalizerTest {

    /** 模拟用户提供的《夜曲》简谱截图 OCR 输出（标题/作者/歌词 + 谱面混排）。 */
    private val raw = """
        夜 曲
        1=#G 4/4
        ♩=88
        方文山 作词
        周杰伦 作曲
        0 0 0(0 6 7 | 1 1 1 1 1.7 3 3 3 | 5 6 6 6 6 5 4 5 1 1 1 |
        一群 嗜血的蚂蚁 被腐肉所吸引 我面无表情 看孤独的风景
        6 3 6 6 3 6 6 6 6 3 | 6 6 6 6 3 6 6 6 6 3 |
        失去你 爱恨开始分明 失去你 还有什么事好关心
    """.trimIndent()

    @Test
    fun extractsExplicitTitleLine() {
        val out = JianpuTextNormalizer.normalize(
            "title=茉莉花\n1=G 4/4\n1 2 3 4 | 5 6 7 1' |"
        )
        assertTrue(out.startsWith("title=茉莉花"))
        assertTrue("key=G" in out)
        assertTrue("1 2 3 4" in out)
    }

    @Test
    fun extractsHeaderAndDropsLyrics() {
        val out = JianpuTextNormalizer.normalize(raw)
        assertTrue("key 头缺失：\n$out", out.contains("key=G#"))
        assertTrue("time 头缺失：\n$out", out.contains("time=4/4"))
        assertTrue("bpm 头缺失：\n$out", out.contains("bpm=88"))
        assertFalse("歌词未剔除：\n$out", out.contains("嗜血") || out.contains("周杰伦"))
        assertTrue("谱面行丢失：\n$out", out.contains("0 0 0(0 6 7"))
    }

    @Test
    fun splitsGluedDigitsAndKeepsMarks() {
        val out = JianpuTextNormalizer.normalize("1=G\n11123 | 66666 | 1' 2, 3_ 4- 5.")
        assertTrue(out, out.contains("1 1 1 2 3 | 6 6 6 6 6 | 1' 2, 3_ 4- 5."))
    }

    @Test
    fun cleanedTextParsesWithJianpuParser() {
        val out = JianpuTextNormalizer.normalize(raw)
        val score = JianpuParser.parse(out)
        assertEquals(88.0, score.bpm, 0.001)
        assertEquals(4, score.timeSigNumerator)
        assertEquals(4, score.timeSigDenominator)
        assertTrue("应解析出音符", score.tracks.sumOf { it.notes.size } > 20)
        // 1=#G：G# 大调的主音是 G#4(68)，级数 6 对应 68+9=77
        val first = score.tracks.flatMap { it.notes }.minByOrNull { it.startBeat }!!
        assertEquals(77, first.pitch)
    }

    @Test
    fun toleratesOcrMisreadingTempoSymbolAsOne() {
        val out = JianpuTextNormalizer.normalize("1=Ab 1=88\n0 1 2 3 | 4 5 6 7 |")
        assertTrue(out, out.contains("bpm=88"))
        assertTrue(out, out.contains("key=Ab"))
        assertTrue(out, out.contains("0 1 2 3 | 4 5 6 7 |"))
    }

    @Test
    fun cleanJianpuIsIdempotent() {
        val clean = "key=Bb\nbpm=130\n1 1 1 5 | 5 5 5 1' |"
        assertEquals(clean, JianpuTextNormalizer.normalize(clean))
    }
}
