package com.pixeltune.app

import com.pixeltune.app.data.MutopiaClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MutopiaClientTest {

    private fun fixture(): String =
        javaClass.classLoader!!.getResource("mutopia_beethoven.html")!!.readText()

    @Test
    fun parsesSearchResultTable() {
        val hits = MutopiaClient.parseHtml(fixture())
        assertTrue("应解析出结果，实际 ${hits.size}", hits.size >= 5)
        val first = hits.first()
        assertTrue(first.title.contains("Sonata"))
        assertEquals("L. V. Beethoven", first.composer)
        assertTrue(first.midiUrl.endsWith(".mid"))
        assertTrue(first.midiUrl.startsWith("https://"))
        assertTrue(first.instrumentation.contains("Piano"))
    }

    @Test
    fun relativeMidHrefBecomesAbsolute() {
        val html = """
            <table class="table-bordered result-table">
              <tr><td>Etude</td><td>by Chopin (1810-1849)</td><td>Op. 10</td></tr>
              <tr><td>Download: <a href="../ftp/Chopin/Etude.mid">.mid file</a></td></tr>
            </table>
        """.trimIndent()
        val hits = MutopiaClient.parseHtml(html)
        assertEquals(1, hits.size)
        assertEquals("https://www.mutopiaproject.org/ftp/Chopin/Etude.mid", hits[0].midiUrl)
    }

    @Test
    fun chineseComposerAliasExpands() {
        assertTrue(MutopiaClient.expandQuery("贝多芬 奏鸣曲").contains("Beethoven Sonata"))
        assertTrue(MutopiaClient.expandQuery("卡农").contains("Canon"))
        assertEquals(listOf("Bach"), MutopiaClient.expandQuery("Bach"))
    }
}
