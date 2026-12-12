package com.pixeltune.audio

import com.pixeltune.audio.score.JianpuParser
import com.pixeltune.audio.score.ReferenceSynth
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ReferenceSynthTest {

    @Test
    fun rendersAudibleReferenceWithExpectedDuration() {
        val score = JianpuParser.parse(
            """
            key=C
            bpm=120
            1 2 3 4 | 5 6 7 1' | 1' 7 6 5 | 4 3 2 1 |
            """.trimIndent()
        )
        val sr = 22050
        val samples = ReferenceSynth.render(score, sr)
        assertTrue("应有输出", samples.isNotEmpty())
        var peak = 0f
        for (v in samples) if (abs(v) > peak) peak = abs(v)
        assertTrue("参考音轨应可闻，peak=$peak", peak > 0.05f)
        // 16 拍 @120BPM = 8s，加 0.5s 余韵
        val seconds = samples.size.toDouble() / sr
        assertTrue("时长异常：$seconds", seconds in 8.0..9.5)
    }
}
