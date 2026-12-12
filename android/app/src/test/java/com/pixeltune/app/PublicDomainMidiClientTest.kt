package com.pixeltune.app

import com.pixeltune.app.data.PublicDomainMidiClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicDomainMidiClientTest {

    private fun entries() = listOf(
        PublicDomainMidiClient.Entry(
            title = "Frère Jacques",
            composer = "Traditional French",
            categories = "nursery rhyme",
            description = "French round; four-part setting.",
            file = "frere-jacques.mid",
            license = "CC0-1.0"
        ),
        PublicDomainMidiClient.Entry(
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
        PublicDomainMidiClient.setEntriesForTest(entries())
        val byTitle = PublicDomainMidiClient.search("jacques")
        assertEquals(1, byTitle.size)
        assertEquals("Public Domain MIDI", byTitle[0].source)
        assertTrue(byTitle[0].midiUrl.contains("midi/frere-jacques.mid"))
        assertTrue(byTitle[0].midiUrl.contains("ref=main"))

        val byComposer = PublicDomainMidiClient.search("chopin")
        assertEquals(1, byComposer.size)
        assertEquals("Nocturne Op. 9 No. 2", byComposer[0].title)
    }

    @Test
    fun emptyQueryReturnsNothing() {
        PublicDomainMidiClient.setEntriesForTest(entries())
        assertTrue(PublicDomainMidiClient.search("  ").isEmpty())
    }
}
