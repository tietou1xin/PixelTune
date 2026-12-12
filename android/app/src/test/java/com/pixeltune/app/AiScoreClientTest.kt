package com.pixeltune.app

import com.pixeltune.app.data.AiScoreClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 大模型识谱：响应清洗逻辑（纯函数，不依赖网络与密钥）。 */
class AiScoreClientTest {

    @Test
    fun `strips code fences and explanation`() {
        val raw = """
            好的，图片中的简谱如下：

            ```text
            key=Bb
            bpm=130
            1- 7,__ 7,__ | 5,__ 5,__ 1_ |
            ```

            希望有帮助！
        """.trimIndent()
        val got = AiScoreClient.clean(raw)
        val lines = got.lines()
        assertTrue(lines.contains("key=Bb"))
        assertTrue(lines.contains("bpm=130"))
        assertTrue(lines.any { it.startsWith("1-") })
        assertTrue("不应包含解释性中文", lines.none { "希望" in it })
        assertTrue("不应残留围栏", !got.contains("```"))
    }

    @Test
    fun `keeps plain jianpu unchanged`() {
        val raw = "key=C\nbpm=100\n1 2 3 4 | 5 6 7 1' |"
        assertEquals(raw, AiScoreClient.clean(raw))
    }

    @Test
    fun `mime detection`() {
        assertEquals("image/png", AiScoreClient.mimeOf(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0, 0, 0, 0, 0, 0, 0, 0)))
        assertEquals("image/jpeg", AiScoreClient.mimeOf(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0, 0)))
        assertEquals("image/jpeg", AiScoreClient.mimeOf(byteArrayOf(1, 2, 3)))
    }
}
