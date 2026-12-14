package com.pixeltune.app

import com.pixeltune.app.ui.components.JianpuNotation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 简谱预览排版：只验证 token 解析，不涉及 Compose 绘制。 */
class JianpuNotationTest {

    @Test
    fun `parses headers and measures`() {
        val parsed = JianpuNotation.parse(
            "key=Bb\nbpm=130\n1 2 3 4 | 5 6 7 1' |"
        )
        assertEquals(2, parsed.header.size)
        assertEquals("key", parsed.header[0].first)
        assertEquals("Bb", parsed.header[0].second)
        assertEquals(1, parsed.lines.size)
        assertEquals(2, parsed.lines[0].size)
        assertEquals(4, parsed.lines[0][0].glyphs.size)
        assertTrue(parsed.lines[0][0].bar)
        assertTrue(parsed.lines[0][1].bar)
    }

    @Test
    fun `parses octave underlines dots and accidentals`() {
        val parsed = JianpuNotation.parse("1' 2,, 3__ 4. #5 -")
        val glyphs = parsed.lines[0][0].glyphs
        assertEquals(1, glyphs[0].up)
        assertEquals(2, glyphs[1].down)
        assertEquals(2, glyphs[2].under)
        assertTrue(glyphs[3].dot)
        assertEquals("#", glyphs[4].accidental)
        assertTrue(glyphs[5].dash)
    }

    @Test
    fun `splits glued extension into digit and dash`() {
        val glyphs = JianpuNotation.parse("1- 2").lines[0][0].glyphs
        assertEquals("1", glyphs[0].digit)
        assertTrue(glyphs[1].dash)
        assertEquals("2", glyphs[2].digit)
    }

    @Test
    fun `keeps chord group as one glyph`() {
        val glyphs = JianpuNotation.parse("(1 3 5) 0").lines[0][0].glyphs
        assertTrue(glyphs[0].chord)
        assertEquals("(1 3 5)", glyphs[0].raw)
        assertEquals("0", glyphs[1].digit)
    }
}
