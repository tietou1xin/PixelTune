package com.pixeltune.audio

import com.pixeltune.audio.model.ChipStyle
import com.pixeltune.audio.model.EngineParams
import com.pixeltune.audio.score.MidiParser
import com.pixeltune.audio.score.ScorePipeline
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 乐谱 → 8-bit 端到端测试。
 *
 * 用真实 SMF 文件（副歌：旋律 + 和弦 + 贝斯 + 鼓）验证：
 * 1. MIDI 解析出正确的速度与音符数
 * 2. 分声部映射：旋律/贝斯/和弦/鼓都非空
 * 3. 合成输出的 WAV 有效、时长合理、非静音
 */
class ScorePipelineTest {

    private fun loadMidi(): ByteArray {
        val res = ScorePipelineTest::class.java.classLoader
            ?.getResourceAsStream("testdata/chorus_test.mid")
            ?: error("missing testdata/chorus_test.mid")
        return res.readBytes()
    }

    @Test
    fun `midi parses tempo and tracks`() {
        val score = MidiParser.parse(loadMidi())
        assertEquals(130.0, score.bpm, 0.5, "BPM 应解析为 130")
        assertEquals(4, score.timeSigNumerator)
        // 4 轨：旋律、和弦、贝斯、鼓
        assertTrue(score.tracks.size >= 4, "应至少解析出 4 个音轨，实际 ${score.tracks.size}")
        val totalNotes = score.tracks.sumOf { it.notes.size }
        assertTrue(totalNotes > 100, "总音符数应 >100，实际 $totalNotes")
        // 鼓轨应被识别
        assertTrue(score.tracks.any { it.isDrumTrack }, "应识别出鼓轨")
    }

    @Test
    fun `voices map to melody bass chords drums`() {
        val score = MidiParser.parse(loadMidi())
        val events = com.pixeltune.audio.score.ScoreToEvents.toMusicEvents(score)
        assertTrue(events.melody.isNotEmpty(), "旋律应非空")
        assertTrue(events.bass.isNotEmpty(), "贝斯应非空")
        assertTrue(events.chords.isNotEmpty(), "和弦应非空")
        assertTrue(events.drums.isNotEmpty(), "鼓应非空")
        // 旋律平均音高应明显高于贝斯
        val melAvg = events.melody.map { it.pitch }.average()
        val bassAvg = events.bass.map { it.pitch }.average()
        assertTrue(melAvg > bassAvg + 6, "旋律($melAvg) 应高于贝斯($bassAvg)")
        // 和弦应集中在调内（Gm/Eb/Bb/F 的根音：G=7,Eb=3,Bb=10,F=5）
        val roots = events.chords.map { it.root }.distinct().sorted()
        assertTrue(roots.all { it in setOf(3, 5, 7, 10) },
            "和弦根音应来自 Gm/Eb/Bb/F，实际 $roots")
    }

    @Test
    fun `all chip styles produce distinct audio`() {
        val score = MidiParser.parse(loadMidi())
        val results = ChipStyle.values().associateWith { style ->
            ScorePipeline.convert(score, EngineParams(style = style, outputSampleRate = 44100))
        }
        val styles = ChipStyle.values()
        for (i in styles.indices) {
            for (j in i + 1 until styles.size) {
                assertTrue(
                    !results.getValue(styles[i]).wavBytes.contentEquals(
                        results.getValue(styles[j]).wavBytes
                    ),
                    "风格 ${styles[i]} 与 ${styles[j]} 输出不应相同"
                )
            }
        }
        // GB / Retro 用 4-bit 波表贝斯；Arcade 用三脉冲。
        assertTrue(
            results.getValue(ChipStyle.GAMEBOY).chipEvents.any { it.channel == "wave" },
            "Game Boy 应使用 wave 贝斯"
        )
        assertTrue(
            results.getValue(ChipStyle.RETRO_SYNTH).chipEvents.any { it.channel == "wave" },
            "Retro Synth 应使用 wave 贝斯"
        )
        assertTrue(
            results.getValue(ChipStyle.ARCADE).chipEvents.any { it.channel == "pulse3" },
            "Arcade 应使用第三脉冲层"
        )
    }

    @Test
    fun `pipeline renders valid non-silent wav`() {
        val score = MidiParser.parse(loadMidi())
        val params = EngineParams(style = ChipStyle.NES_CLASSIC, outputSampleRate = 44100)
        val result = ScorePipeline.convert(score, params)
        // WAV 头有效
        val header = TestSupport.wavHeader(result.wavBytes)
        assertEquals(44100, header["rate"])
        assertEquals(2, header["channels"])
        // 时长合理：24 拍 @130BPM ≈ 11s，加尾音
        assertTrue(result.durationSec in 9.0..15.0, "时长应约 11s，实际 ${result.durationSec}")
        // 非静音
        var peak = 0f
        for (v in result.rendered) if (abs(v) > peak) peak = abs(v)
        assertTrue(peak > 0.05f, "输出不应静音，峰值 $peak")
        // 有音符声部
        assertTrue(result.melody.size > 20, "旋律音符数 ${result.melody.size}")
        assertTrue(result.chipEvents.isNotEmpty(), "芯片事件应非空")
    }
}
