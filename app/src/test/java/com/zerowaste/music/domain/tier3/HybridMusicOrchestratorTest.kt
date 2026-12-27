package com.zerowaste.music.domain.tier3

import com.zerowaste.music.core.db.TrackEntity
import com.zerowaste.music.domain.tier1.Tier1Router
import com.zerowaste.music.domain.tier1.TrackSearchRecord
import com.zerowaste.music.domain.tier2.EmbeddingCodec
import com.zerowaste.music.domain.tier2.TextEmbeddingProvider
import com.zerowaste.music.domain.tier2.Tier2PreFilter
import com.zerowaste.music.domain.tier2.Tier2Result
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridMusicOrchestratorTest {
    private fun track(id: Long, title: String, artist: String) = TrackEntity(
        id = id,
        mediaStoreId = id * 100,
        title = title,
        artist = artist,
        album = "Album",
        durationMs = 180_000L,
        contentUri = "content://media/$id",
        normalizedTitle = title.lowercase(),
        normalizedArtist = artist.lowercase(),
        aliasKeywords = "",
        embeddingBlob = EmbeddingCodec.encode(floatArrayOf(1f, 0f)),
        updatedAt = 0L
    )

    private fun buildOrchestrator(
        tracks: List<TrackEntity>,
        apiKey: String,
        tier3Client: Tier3RouterClient,
        cachedAliases: MutableList<Pair<Long, String>>
    ): HybridMusicOrchestrator {
        val searchRecords = tracks.map {
            TrackSearchRecord(
                id = it.id,
                title = it.title,
                artist = it.artist,
                normalizedTitle = it.normalizedTitle,
                normalizedArtist = it.normalizedArtist,
                aliasKeywords = it.aliasKeywords
            )
        }
        val tier1Router = Tier1Router(
            ftsSearch = { emptyList() },
            allSearchRecords = { searchRecords }
        )
        val tier2PreFilter = Tier2PreFilter(
            getIndexedTracks = { tracks },
            getAllTracks = { tracks },
            embeddingProvider = object : TextEmbeddingProvider {
                override suspend fun embed(text: String): FloatArray = floatArrayOf(1f, 0f)
            }
        )
        return HybridMusicOrchestrator(
            tier1Router = tier1Router,
            tier2PreFilter = tier2PreFilter,
            tier3Client = tier3Client,
            apiKeyProvider = { apiKey },
            getTrackById = { id -> tracks.firstOrNull { it.id == id } },
            appendAlias = { id, alias ->
                cachedAliases += id to alias
                true
            }
        )
    }

    @Test
    fun singleModeCachesAliasStrictlyForMatchedTrack() = runBlocking {
        val tracks = listOf(
            track(1L, "Rainy Night", "Artist A"),
            track(2L, "Sunny Day", "Artist B")
        )
        val cachedAliases = mutableListOf<Pair<Long, String>>()
        val fakeClient = object : Tier3RouterClient {
            override suspend fun route(
                rawQuery: String,
                tier2Result: Tier2Result,
                apiKey: String
            ): Tier3ClientResult = Tier3ClientResult.Success(
                response = Tier3ParsedResponse(
                    mode = Tier3Mode.SINGLE,
                    songIds = listOf(2L),
                    ttsReply = "Playing Sunny Day.",
                    totalTokenCount = 120
                ),
                latencyMs = 45L
            )
        }

        val orchestrator = buildOrchestrator(tracks, "test-key", fakeClient, cachedAliases)
        val outcome = orchestrator.resolve("golden hour vibe")

        assertTrue(outcome is OrchestratorOutcome.Tier3SingleTrack)
        val single = outcome as OrchestratorOutcome.Tier3SingleTrack
        assertEquals(2L, single.track.id)
        assertTrue(single.aliasCached)
        assertEquals(120, single.totalTokenCount)
        assertEquals(listOf(2L to "golden hour vibe"), cachedAliases)
    }

    @Test
    fun playlistModeReturnsShuffledTracksAndNeverCachesAlias() = runBlocking {
        val tracks = listOf(
            track(1L, "Sad Song 1", "Artist A"),
            track(2L, "Sad Song 2", "Artist B"),
            track(3L, "Sad Song 3", "Artist C")
        )
        val cachedAliases = mutableListOf<Pair<Long, String>>()
        val fakeClient = object : Tier3RouterClient {
            override suspend fun route(
                rawQuery: String,
                tier2Result: Tier2Result,
                apiKey: String
            ): Tier3ClientResult = Tier3ClientResult.Success(
                response = Tier3ParsedResponse(
                    mode = Tier3Mode.PLAYLIST,
                    songIds = listOf(1L, 2L, 3L),
                    ttsReply = "Playing sad playlist.",
                    totalTokenCount = 210
                ),
                latencyMs = 60L
            )
        }

        val orchestrator = buildOrchestrator(tracks, "test-key", fakeClient, cachedAliases)
        val outcome = orchestrator.resolve("sad playlist")

        assertTrue(outcome is OrchestratorOutcome.Tier3ShuffledPlaylist)
        val playlist = outcome as OrchestratorOutcome.Tier3ShuffledPlaylist
        assertEquals(listOf(1L, 2L, 3L), playlist.tracks.map { it.id })
        assertEquals(210, playlist.totalTokenCount)
        assertTrue(cachedAliases.isEmpty())
    }

    @Test
    fun fallsBackToTier2OfflineCandidateOnMissingKeyOrClientFailure() = runBlocking {
        val tracks = listOf(track(10L, "Offline Rescue", "Artist Z"))
        val cachedAliases = mutableListOf<Pair<Long, String>>()
        val failingClient = object : Tier3RouterClient {
            override suspend fun route(
                rawQuery: String,
                tier2Result: Tier2Result,
                apiKey: String
            ): Tier3ClientResult = Tier3ClientResult.Failure("Timeout", 100L)
        }

        val noKeyOrchestrator = buildOrchestrator(tracks, "", failingClient, cachedAliases)
        val noKeyOutcome = noKeyOrchestrator.resolve("unknown mood query")
        assertTrue(noKeyOutcome is OrchestratorOutcome.OfflineFallback)
        assertEquals(10L, (noKeyOutcome as OrchestratorOutcome.OfflineFallback).candidate?.id)

        val failingOrchestrator = buildOrchestrator(tracks, "test-key", failingClient, cachedAliases)
        val failedOutcome = failingOrchestrator.resolve("unknown mood query")
        assertTrue(failedOutcome is OrchestratorOutcome.OfflineFallback)
        assertEquals("Timeout", (failedOutcome as OrchestratorOutcome.OfflineFallback).reason)
        assertEquals(10L, failedOutcome.candidate?.id)
        assertTrue(cachedAliases.isEmpty())
    }

    @Test
    fun geminiTier3ClientUsesGemini35FlashLiteAndMinimalThinkingConfig() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent",
            GeminiTier3Client.ENDPOINT_URL
        )

        val requestJson = JSONObject(
            GeminiTier3Client().buildRequestBody("sad rain song", "1|Rain|Artist")
        )
        val generationConfig = requestJson.getJSONObject("generationConfig")
        assertFalse(generationConfig.has("temperature"))
        assertFalse(generationConfig.has("topP"))
        assertFalse(generationConfig.has("top_p"))
        assertFalse(generationConfig.has("topK"))
        assertFalse(generationConfig.has("top_k"))
        assertEquals("application/json", generationConfig.getString("responseMimeType"))
        assertTrue(generationConfig.has("responseSchema"))

        val thinkingConfig = generationConfig.getJSONObject("thinkingConfig")
        assertEquals("MINIMAL", thinkingConfig.getString("thinkingLevel"))
        assertFalse(thinkingConfig.has("thinkingBudget"))
    }
}
