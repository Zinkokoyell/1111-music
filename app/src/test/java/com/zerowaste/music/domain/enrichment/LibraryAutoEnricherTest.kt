package com.zerowaste.music.domain.enrichment

import com.zerowaste.music.core.db.TrackEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryAutoEnricherTest {
    @Test
    fun `enrichUntaggedTracks batches up to 35 tracks and persists tags before re-embedding`() = runBlocking {
        val store = (1L..40L).associateWith { id -> sampleTrack(id) }.toMutableMap()
        val batchSizes = mutableListOf<Int>()
        var embedCalls = 0

        val enricher = LibraryAutoEnricher(
            getUntaggedTracks = { limit ->
                store.values.filter { it.aliasKeywords.isBlank() }.take(limit)
            },
            updateTags = { id, tags ->
                val existing = store.getValue(id)
                store[id] = existing.copy(aliasKeywords = tags, embeddingBlob = null)
            },
            apiKeyProvider = { "test-api-key" },
            indexEmbeddings = {
                embedCalls++
                store.size
            },
            tagClient = { batch, _ ->
                batchSizes.add(batch.size)
                batch.associate { it.id to "rock classic-rock" }
            }
        )

        val result = enricher.enrichUntaggedTracks()

        assertEquals(listOf(35, 5), batchSizes)
        assertEquals(40, result.processedCount)
        assertEquals(40, result.taggedCount)
        assertTrue(result.enrichedWithAi)
        assertEquals(1, embedCalls)
        assertTrue(store.values.all { it.aliasKeywords == "rock classic-rock" })
    }

    @Test
    fun `enrichUntaggedTracks skips when tier 3 is unavailable`() = runBlocking {
        val store = mutableMapOf(1L to sampleTrack(1L))
        var clientCalled = false
        var embedCalls = 0

        val enricher = LibraryAutoEnricher(
            getUntaggedTracks = { limit -> store.values.take(limit) },
            updateTags = { id, tags ->
                store[id] = store.getValue(id).copy(aliasKeywords = tags)
            },
            apiKeyProvider = { "   " },
            indexEmbeddings = {
                embedCalls++
                1
            },
            tier3AvailableProvider = { false },
            tagClient = { _, _ ->
                clientCalled = true
                emptyMap()
            }
        )

        val result = enricher.enrichUntaggedTracks()

        assertFalse(clientCalled)
        assertFalse(result.enrichedWithAi)
        assertEquals(0, result.taggedCount)
        assertEquals(1, embedCalls)
        assertEquals("", store.getValue(1L).aliasKeywords)
    }

    @Test
    fun `enrichUntaggedTracks runs in proxy-only mode`() = runBlocking {
        val store = mutableMapOf(1L to sampleTrack(1L))
        var clientCalled = false
        val enricher = LibraryAutoEnricher(
            getUntaggedTracks = { limit -> store.values.take(limit) },
            updateTags = { id, tags -> store[id] = store.getValue(id).copy(aliasKeywords = tags) },
            apiKeyProvider = { "" },
            indexEmbeddings = { 1 },
            tier3AvailableProvider = { true },
            tagClient = { batch, key ->
                clientCalled = key.isBlank()
                batch.associate { it.id to "ambient" }
            }
        )

        val result = enricher.enrichUntaggedTracks()

        assertTrue(clientCalled)
        assertTrue(result.enrichedWithAi)
        assertEquals("ambient", store.getValue(1L).aliasKeywords)
    }

    @Test
    fun `enrichUntaggedTracks aborts remaining batches on batch failure`() = runBlocking {
        val store = (1L..3L).associateWith { sampleTrack(it) }.toMutableMap()
        var embedCalls = 0
        var requestCalls = 0

        val enricher = LibraryAutoEnricher(
            getUntaggedTracks = { limit -> store.values.filter { it.aliasKeywords.isBlank() }.take(limit) },
            updateTags = { id, tags ->
                store[id] = store.getValue(id).copy(aliasKeywords = tags)
            },
            apiKeyProvider = { "test-api-key" },
            indexEmbeddings = {
                embedCalls++
                3
            },
            batchSize = 1,
            tagClient = { _, _ ->
                requestCalls++
                if (requestCalls == 1) throw java.net.SocketTimeoutException("timeout")
                emptyMap()
            }
        )

        val result = enricher.enrichUntaggedTracks()

        assertFalse(result.enrichedWithAi)
        assertEquals(0, result.taggedCount)
        assertEquals(1, result.processedCount)
        assertEquals(1, requestCalls)
        assertEquals(1, embedCalls)
        assertEquals("", store.getValue(1L).aliasKeywords)
    }

    @Test
    fun `EnrichmentResponseParser parses Gemini response and filters unknown ids`() {
        val rawGeminiJson = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {
                        "text": "```json\n{\"tracks\":[{\"id\":\"1\",\"tags\":\"rock   classic-rock\"},{\"id\":\"999\",\"tags\":\"ignored\"},{\"id\":\"2\",\"tags\":\"acoustic sad\"}]}\n```"
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = EnrichmentResponseParser.parse(rawGeminiJson, setOf(1L, 2L))

        assertEquals(
            mapOf(1L to "rock classic-rock", 2L to "acoustic sad"),
            parsed
        )
        assertNull(EnrichmentResponseParser.parse("not-json", setOf(1L)))
    }

    @Test
    fun `GeminiEnrichmentClient formats id pipe title pipe artist payload`() {
        val client = GeminiEnrichmentClient()
        val body = client.buildRequestBody(
            listOf(
                sampleTrack(10L, title = "Hotel California", artist = "Eagles"),
                sampleTrack(20L, title = "Stan", artist = "Eminem")
            )
        )

        assertTrue(body.contains("10|Hotel California|Eagles"))
        assertTrue(body.contains("20|Stan|Eminem"))
    }

    private fun sampleTrack(
        id: Long,
        title: String = "Track $id",
        artist: String = "Artist $id"
    ) = TrackEntity(
        id = id,
        mediaStoreId = id * 100,
        title = title,
        artist = artist,
        album = "Album",
        durationMs = 180_000L,
        contentUri = "content://media/external/audio/media/$id",
        normalizedTitle = title.lowercase(),
        normalizedArtist = artist.lowercase(),
        aliasKeywords = "",
        embeddingBlob = null,
        updatedAt = 0L
    )
}
