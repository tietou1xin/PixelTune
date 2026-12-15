package com.pixeltune.audio

import com.pixeltune.audio.arrange.Arranger
import com.pixeltune.audio.model.ChipStyle
import com.pixeltune.audio.model.EngineParams
import com.pixeltune.audio.model.QualityPreset
import com.pixeltune.audio.score.ParsedScore
import com.pixeltune.audio.score.ScoreNote
import com.pixeltune.audio.score.ScoreToEvents
import com.pixeltune.audio.score.ScoreTrack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 乐谱输入的旋律保留：不再因为 MIDI 力度/清晰档密度上限而吞音。 */
class ScoreRetentionTest {

    private fun melodyChips(
        notes: List<ScoreNote>,
        params: EngineParams = EngineParams(style = ChipStyle.NES_CLASSIC),
        scoreMode: Boolean = true
    ) = Arranger(params, scoreMode = scoreMode)
        .arrange(ScoreToEvents.toMusicEvents(
            ParsedScore(listOf(ScoreTrack("Melody", notes)), bpm = 130.0),
            autoDrums = false
        ))
        .filter { it.channel == "pulse1" }

    @Test
    fun `score mode keeps low velocity short notes`() {
        // 模拟《敢问路在何方.mid》：velocity 统一 80/127≈0.63、八分音符
        val notes = (0 until 32).map { i ->
            ScoreNote(60 + (i * 5) % 12, i * 0.5, 0.5, velocity = 0.63f)
        }
        val out = melodyChips(notes, EngineParams(style = ChipStyle.NES_CLASSIC, melodyRetention = 1.0f))
        assertEquals(32, out.size, "乐谱输入的旋律音应全部保留")
    }

    @Test
    fun `score mode does not drop dense 16th melody in clean quality`() {
        val notes = (0 until 64).map { i ->
            ScoreNote(60 + (i * 2) % 12, i * 0.25, 0.25, velocity = 0.63f)
        }
        val out = melodyChips(
            notes,
            EngineParams(
                style = ChipStyle.NES_CLASSIC,
                quality = QualityPreset.CLEAN,
                melodyRetention = 1.0f
            )
        )
        assertEquals(64, out.size, "主旋律不应被密度上限删音")
    }

    @Test
    fun `audio mode still thins soft short notes`() {
        // 音频转录路径保持原来的行为，避免回归
        val notes = (0 until 32).map { i ->
            ScoreNote(60 + (i * 5) % 12, i * 0.5, 0.5, velocity = 0.6f)
        }
        val out = melodyChips(
            notes,
            EngineParams(style = ChipStyle.NES_CLASSIC, melodyRetention = 0.85f),
            scoreMode = false
        )
        assertTrue(out.size < 32, "音频模式在 85% 保留度下仍应精简短音，实际 ${out.size}")
    }
}
