package com.pixeltune.app

import com.pixeltune.app.data.RemoteScoreLibraryClient
import com.pixeltune.app.data.ScoreLibraryConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteScoreLibraryClientTest {

    private val CATALOG = "https://gitee.com/demo/scores/raw/main/catalog.json"

    private val CONFIG = ScoreLibraryConfig(
        enabled = true,
        catalogUrl = CATALOG,
        midiBaseUrl = "https://gitee.com/demo/scores/raw/main/midi/",
        token = ""
    )

    private fun entries() = listOf(
        RemoteScoreLibraryClient.Entry(
            title = "Frère Jacques",
            composer = "Traditional French",
            categories = "nursery rhyme",
            description = "French round; four-part setting.",
            file = "frere-jacques.mid",
            license = "CC0-1.0"
        ),
        RemoteScoreLibraryClient.Entry(
            title = "Nocturne Op. 9 No. 2",
            composer = "Frédéric Chopin",
            categories = "classical piano",
            description = "Piano nocturne.",
            file = "chopin-nocturne-9-2.mid",
            license = "Public Domain"
        )
    )

    @Test
    fun searchesCatalogByTitleAndComposer() {
        RemoteScoreLibraryClient.setEntriesForTest(CATALOG, entries())
        val byTitle = RemoteScoreLibraryClient.search("jacques", CONFIG)
        assertEquals(1, byTitle.size)
        assertEquals("Gitee 乐谱库", byTitle[0].source)
        assertTrue(byTitle[0].midiUrl.contains("midi/frere-jacques.mid"))
        assertTrue(byTitle[0].midiUrl.contains("/raw/main/midi/"))

        val byComposer = RemoteScoreLibraryClient.search("chopin", CONFIG)
        assertEquals(1, byComposer.size)
        assertEquals("Nocturne Op. 9 No. 2", byComposer[0].title)
    }

    @Test
    fun emptyQueryReturnsNothing() {
        RemoteScoreLibraryClient.setEntriesForTest(CATALOG, entries())
        assertTrue(RemoteScoreLibraryClient.search("  ", CONFIG).isEmpty())
    }
}
