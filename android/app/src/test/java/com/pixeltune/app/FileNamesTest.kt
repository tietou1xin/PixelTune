package com.pixeltune.app

import com.pixeltune.app.util.FileNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNamesTest {

    @Test
    fun `keeps chinese title`() {
        assertEquals("茉莉花", FileNames.clean("茉莉花"))
        assertEquals("茉莉花_NES_8bit.wav", FileNames.exportName("茉莉花", "NES"))
    }

    @Test
    fun `replaces illegal characters`() {
        assertEquals("A_B_C", FileNames.clean("A/B:C"))
    }

    @Test
    fun `falls back for blank title`() {
        assertEquals("未命名乐谱", FileNames.clean("   "))
        assertEquals("fallback", FileNames.clean("", "fallback"))
    }

    @Test
    fun `limits very long titles`() {
        val long = "茉莉花".repeat(40)
        val cleaned = FileNames.clean(long)
        assertTrue(cleaned.length <= 48)
    }

    @Test
    fun `adds wav extension once`() {
        assertEquals("茉莉花.wav", FileNames.withWav("茉莉花"))
        assertEquals("茉莉花.wav", FileNames.withWav("茉莉花.wav"))
    }

    @Test
    fun `derives title from file name`() {
        assertEquals("茉莉花", FileNames.titleFromFileName("茉莉花.mid"))
    }
}
