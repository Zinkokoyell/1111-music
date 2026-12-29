package com.zerowaste.music.domain.enrichment

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class OnlineArtworkEnricherTest {

    private val matchedResponse = """
        {
          "resultCount": 1,
          "results": [
            {
              "trackName": "Shape of You",
              "artistName": "Ed Sheeran",
              "collectionName": "÷ (Deluxe)",
              "artworkUrl100": "https://is1-ssl.mzstatic.com/image/thumb/Music/abc/100x100bb.jpg"
            }
          ]
        }
    """.trimIndent()

    @Test
    fun parsesItunesJsonAndUpgradesArtworkTo600() = runBlocking {
        var requestedUrl = ""
        val enricher = OnlineArtworkEnricher(fetch = { url ->
            requestedUrl = url
            matchedResponse
        })

        val meta = enricher.enrich("kJQP7kiw5Fk", "Shape of You", "Ed Sheeran").getOrNull()

        assertEquals("Shape of You", meta?.trackName)
        assertEquals("Ed Sheeran", meta?.artist)
        assertEquals("÷ (Deluxe)", meta?.album)
        assertEquals(
            "https://is1-ssl.mzstatic.com/image/thumb/Music/abc/600x600bb.jpg",
            meta?.coverUrl
        )
        assertTrue(requestedUrl.startsWith("https://itunes.apple.com/search?term="))
        assertTrue(requestedUrl.contains("entity=song"))
        assertTrue(requestedUrl.contains("limit=3"))
        assertTrue(requestedUrl.contains("Shape%20of%20You"))
    }

    @Test
    fun confidenceGuardRejectsMismatchedArtist() = runBlocking {
        val enricher = OnlineArtworkEnricher(fetch = { matchedResponse })

        val meta = enricher.enrich("video-1", "Shape of You", "Different Artist").getOrNull()

        assertNull(meta)
    }

    @Test
    fun confidenceGuardRejectsMismatchedTitle() = runBlocking {
        val enricher = OnlineArtworkEnricher(fetch = { matchedResponse })

        val meta = enricher.enrich("video-2", "Perfect", "Ed Sheeran").getOrNull()

        assertNull(meta)
    }

    @Test
    fun videoIdCacheHitMakesNoAdditionalNetworkCalls() = runBlocking {
        val calls = AtomicInteger(0)
        val enricher = OnlineArtworkEnricher(fetch = {
            calls.incrementAndGet()
            matchedResponse
        })

        val first = enricher.enrich("kJQP7kiw5Fk", "Shape of You", "Ed Sheeran").getOrNull()
        val second = enricher.enrich("kJQP7kiw5Fk", "Shape of You", "Ed Sheeran").getOrNull()

        assertEquals(1, calls.get())
        assertEquals(first, second)
    }

    @Test
    fun negativeResultIsCachedByVideoId() = runBlocking {
        val calls = AtomicInteger(0)
        val enricher = OnlineArtworkEnricher(fetch = {
            calls.incrementAndGet()
            """{"resultCount":0,"results":[]}"""
        })

        val first = enricher.enrich("video-3", "Some Indie Song", "Some Indie Artist").getOrNull()
        val second = enricher.enrich("video-3", "Some Indie Song", "Some Indie Artist").getOrNull()

        assertNull(first)
        assertNull(second)
        assertEquals(1, calls.get())
    }
}
