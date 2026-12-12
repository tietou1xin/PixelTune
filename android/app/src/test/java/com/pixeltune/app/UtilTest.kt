package com.pixeltune.app

import com.pixeltune.app.util.Formats
import com.pixeltune.app.util.Waveform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UtilTest {

    @Test
    fun durationFormatting() {
        assertEquals("--:--", Formats.duration(0))
        assertEquals("--:--", Formats.duration(-5))
        assertEquals("1:05", Formats.duration(65_000))
        assertEquals("10:00", Formats.duration(600_000))
    }

    @Test
    fun bpmFormatting() {
        assertEquals("--", Formats.bpm(0.0))
        assertEquals("120 BPM", Formats.bpm(119.7))
    }

    @Test
    fun peaksAreNormalizedAndSized() {
        val pcm = FloatArray(10_000) { i -> (Math.sin(i / 20.0) * 0.5).toFloat() }
        val peaks = Waveform.peaks(pcm, 80)
        assertEquals(80, peaks.size)
        for (p in peaks) assertTrue("peak out of range $p", p in 0f..1f)
        assertTrue(peaks.max() > 0.9f)
    }

    @Test
    fun emptyInputProducesEmptyPeaks() {
        assertEquals(0, Waveform.peaks(FloatArray(0), 50).size)
    }

    @Test
    fun suggestedFileNameIsSafe() {
        val name = com.pixeltune.app.export.Exporter.suggestedName("My/Song: *?")
        assertTrue(name.endsWith("_8bit.wav"))
        assertTrue(!name.contains("/") && !name.contains(":"))
    }
}
