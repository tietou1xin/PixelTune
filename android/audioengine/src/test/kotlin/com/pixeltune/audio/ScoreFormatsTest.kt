package com.pixeltune.audio

import com.pixeltune.audio.model.ChipStyle
import com.pixeltune.audio.model.EngineParams
import com.pixeltune.audio.score.JianpuParser
import com.pixeltune.audio.score.MusicXmlParser
import com.pixeltune.audio.score.ScorePipeline
import com.pixeltune.audio.score.ScoreToEvents
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 乐谱解析（MusicXML / 简谱）与"纯旋律自动配伴奏"测试。
 */
class ScoreFormatsTest {

    private fun readRes(name: String): ByteArray =
        ScoreFormatsTest::class.java.classLoader!!.getResourceAsStream("testdata/$name")?.readBytes()
            ?: error("missing testdata/$name")

    @Test
    fun `musicxml parses pitch duration and tempo`() {
        val score = MusicXmlParser.parse(readRes("mini_score.musicxml"))
        assertEquals(120.0, score.bpm, 0.5)
        assertEquals(2, score.tracks.size, "应有 2 个 part")
        val mel = score.tracks[0]
        // divisions=2 => 每拍 2 units。B4(4u=2拍) A4(2u=1拍) F4(2u=1拍)
        assertEquals(3, mel.notes.size)
        val b4 = mel.notes[0]
        assertEquals(70, b4.pitch, "B♭4 = 70")
        assertEquals(0.0, b4.startBeat, 1e-6)
        assertEquals(2.0, b4.durBeats, 1e-6)
        assertEquals(69, mel.notes[1].pitch)
        assertEquals(2.0, mel.notes[1].startBeat, 1e-6)
        assertEquals(65, mel.notes[2].pitch)
        assertEquals(3.0, mel.notes[2].startBeat, 1e-6)
    }

    @Test
    fun `musicxml handles chord elements and backup`() {
        val score = MusicXmlParser.parse(readRes("mini_score.musicxml"))
        val chordsPart = score.tracks[1]
        // 三个 <chord/> 音同一拍 + backup 后的低音
        val atZero = chordsPart.notes.filter { abs(it.startBeat) < 1e-6 }
        assertTrue(atZero.size >= 3, "第一拍应至少 3 个同时音，实际 ${atZero.size}")
        // backup 4 units(=2拍) 后 G2 应回到第 0 拍
        val g2 = chordsPart.notes.firstOrNull { it.pitch == 43 }
        assertTrue(g2 != null && abs(g2.startBeat) < 1e-6, "G2 应在第 0 拍")
    }

    @Test
    fun `jianpu parses degrees octaves and durations`() {
        val text = """
            key=C
            time=4/4
            bpm=120
            1 2 3 4 | 5 6 7 1' | 0 0 1- 2_ 2_ |
        """.trimIndent()
        val score = JianpuParser.parse(text)
        assertEquals(120.0, score.bpm, 0.5)
        val notes = score.tracks.first().notes
        // 前 8 个音
        val expectedPitch = listOf(60, 62, 64, 65, 67, 69, 71, 72)
        for (i in 0 until 8) {
            assertEquals(expectedPitch[i], notes[i].pitch, "第 $i 音")
            assertEquals(i.toDouble(), notes[i].startBeat, 1e-6, "第 $i 音起点")
            assertEquals(1.0, notes[i].durBeats, 1e-6, "第 $i 音时值")
        }
        // 之后：两个休止（各 1 拍）后是 1-（2 拍）、2_、2_
        val after = notes.filter { it.startBeat >= 10.0 - 1e-6 }
        assertEquals(60, after[0].pitch)
        assertEquals(2.0, after[0].durBeats, 1e-6)
        assertEquals(62, after[1].pitch)
        assertEquals(0.5, after[1].durBeats, 1e-6)
        assertEquals(12.5, after[2].startBeat, 1e-6)
    }

    @Test
    fun `melody-only score auto-generates chords and renders`() {
        // 简谱复刻副歌主旋律（B♭ 大调，130 BPM），验证自动配伴奏 + 合成
        val text = """
            key=Bb
            time=4/4
            bpm=130
            1- 7__ 7__ 7_ 5__ 5__ | 5__ 5__ 1_ 1__ 7__ 6__ 7__ |
            1-_ 1__ 2'__ 2'- 1__ 3'_ | 3'- 2'__ 7__ 7_ 7__ 1__ 7__ 6__ 7_ |
        """.trimIndent()
        val score = JianpuParser.parse(text)
        val events = ScoreToEvents.toMusicEvents(score)
        assertTrue(events.melody.isNotEmpty(), "旋律应非空")
        assertTrue(events.chords.isNotEmpty(), "纯旋律应自动生成和弦")

        val params = EngineParams(style = ChipStyle.NES_CLASSIC)
        val result = ScorePipeline.convert(score, params)
        var peak = 0f
        for (v in result.rendered) if (abs(v) > peak) peak = abs(v)
        assertTrue(peak > 0.05f, "自动伴奏应产生有声输出，峰值 $peak")
        assertTrue(result.chipEvents.any { it.channel == "triangle" }, "应生成贝斯声部")
    }
}
