package com.pixeltune.app

import com.pixeltune.app.ui.components.buildScoreSheet
import com.pixeltune.audio.score.ParsedScore
import com.pixeltune.audio.score.ScoreNote
import com.pixeltune.audio.score.ScoreTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreSheetTest {

    private fun score(
        tracks: List<ScoreTrack>,
        num: Int = 4,
        den: Int = 4,
        bpm: Double = 120.0
    ) = ParsedScore(
        tracks = tracks,
        bpm = bpm,
        timeSigNumerator = num,
        timeSigDenominator = den
    )

    @Test
    fun `splits bars into systems of four`() {
        // 16 拍 = 4 小节（4/4）
        val notes = (0 until 16).map { i -> ScoreNote(60 + i % 12, i.toDouble(), 0.5) }
        val s = buildScoreSheet(score(listOf(ScoreTrack("Piano", notes))))
        assertEquals(4, s.totalBars)
        assertEquals(1, s.systems.size)
        assertEquals(1, s.systems[0].firstBar)
        assertEquals(4, s.systems[0].barCount)
        assertEquals(16, s.notes.size)
        assertEquals(4, s.barsPerSystem)
    }

    @Test
    fun `second system continues bar numbering and keeps cross-system notes`() {
        val notes = listOf(
            ScoreNote(60, 0.0, 1.0),
            ScoreNote(64, 15.5, 1.0), // 从第 4 小节跨到第 5 小节
            ScoreNote(67, 17.0, 1.0)  // 第 5 小节
        )
        val s = buildScoreSheet(score(listOf(ScoreTrack("Piano", notes))))
        assertEquals(5, s.totalBars)
        assertEquals(2, s.systems.size)
        assertEquals(5, s.systems[1].firstBar)
        assertEquals(1, s.systems[1].barCount)
        assertTrue(s.systems[0].notes.any { it.pitch == 64 })
        assertTrue(s.systems[1].notes.any { it.pitch == 64 })
        assertTrue(s.systems[1].notes.any { it.pitch == 67 })
    }

    @Test
    fun `drum track is hidden but counted`() {
        val s = buildScoreSheet(
            score(
                listOf(
                    ScoreTrack("Melody", listOf(ScoreNote(60, 0.0, 1.0))),
                    ScoreTrack(
                        "Drums",
                        listOf(ScoreNote(36, 0.0, 0.25), ScoreNote(38, 1.0, 0.25)),
                        isDrumTrack = true
                    )
                )
            )
        )
        assertEquals(listOf("Melody"), s.tracks)
        assertEquals(1, s.notes.size)
        assertEquals(2, s.hiddenDrumNotes)
        assertEquals(0, s.notes[0].trackIndex)
    }

    @Test
    fun `three four time uses three beats per bar`() {
        val notes = listOf(ScoreNote(60, 0.0, 1.0), ScoreNote(62, 5.5, 0.5))
        val s = buildScoreSheet(score(listOf(ScoreTrack("Piano", notes)), num = 3, den = 4))
        assertEquals(3.0, s.beatsPerBar, 0.0001)
        assertEquals(2, s.totalBars)
    }

    @Test
    fun `pitch range covers at least two octaves`() {
        val s = buildScoreSheet(
            score(listOf(ScoreTrack("P", listOf(ScoreNote(60, 0.0, 1.0)))))
        )
        assertTrue(s.maxPitch - s.minPitch >= 24)
    }

    @Test
    fun `empty score yields no systems`() {
        val s = buildScoreSheet(score(emptyList()))
        assertEquals(0, s.totalBars)
        assertTrue(s.systems.isEmpty())
        assertEquals(0, s.notes.size)
    }
}
