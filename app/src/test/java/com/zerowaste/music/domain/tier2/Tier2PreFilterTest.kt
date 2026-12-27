package com.zerowaste.music.domain.tier2

import com.zerowaste.music.core.db.TrackEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Tier2PreFilterTest {

    private fun track(
        id: Long,
        title: String,
        artist: String,
        embedding: FloatArray? = null,
        aliasKeywords: String = ""
    ) = TrackEntity(
        id = id,
        mediaStoreId = id * 10,
        title = title,
        artist = artist,
        album = "Album",
        durationMs = 180_000L,
        contentUri = "content://media/$id",
        normalizedTitle = title.lowercase(),
        normalizedArtist = artist.lowercase(),
        aliasKeywords = aliasKeywords,
        embeddingBlob = embedding?.let(EmbeddingCodec::encode),
        updatedAt = 0L
    )

    @Test
    fun hybridTop10CombinesSemanticAndPhoneticRescueAndStripsPipes() = runBlocking {
        val tracks = (1L..9L).map { id ->
            val vec = floatArrayOf(1f / id.toFloat(), 1f - 1f / id.toFloat())
            track(id = id, title = "Song|$id", artist = "Artist|$id", embedding = vec)
        } + listOf(
            track(id = 10L, title = "အဆင်ပြေပါစေ", artist = "မျိုးကြီး", embedding = null),
            track(id = 11L, title = "Unrelated", artist = "Someone", embedding = null)
        )

        val fakeProvider = object : TextEmbeddingProvider {
            override suspend fun embed(text: String): FloatArray = floatArrayOf(1f, 0f)
        }

        val preFilter = Tier2PreFilter(
            getIndexedTracks = { tracks.filter { it.embeddingBlob != null } },
            getAllTracks = { tracks },
            embeddingProvider = fakeProvider
        )

        val result = preFilter.filterTopCandidates("myo gyi", limit = 10)

        assertEquals(10, result.candidates.size)
        assertEquals(10, result.candidates.distinctBy { it.track.id }.size)
        assertEquals(7, result.candidates.count { it.source == "semantic" })
        assertEquals(3, result.candidates.count { it.source == "phonetic_fuzzy" })
        assertTrue(result.candidates.any { it.track.id == 10L && it.source == "phonetic_fuzzy" })
        assertNotNull(result.topOfflineCandidate)

        val lines = result.compactPipePayload.lines()
        assertEquals(10, lines.size)
        lines.forEach { line ->
            val parts = line.split("|")
            assertEquals(3, parts.size)
        }
        assertFalse(result.compactPipePayload.contains("Song|"))
    }

    @Test
    fun fallsBackGracefullyWhenEmbeddingProviderReturnsNull() = runBlocking {
        val tracks = listOf(
            track(id = 1L, title = "အပေါ်ယံများ", artist = "Lay Phyu", embedding = null),
            track(id = 2L, title = "Other Song", artist = "Other Artist", embedding = null)
        )
        val nullProvider = object : TextEmbeddingProvider {
            override suspend fun embed(text: String): FloatArray? = null
        }

        val preFilter = Tier2PreFilter(
            getIndexedTracks = { emptyList() },
            getAllTracks = { tracks },
            embeddingProvider = nullProvider
        )

        val result = preFilter.filterTopCandidates("a paw yan myar", limit = 10)
        assertEquals(2, result.candidates.size)
        assertEquals(1L, result.topOfflineCandidate?.track?.id)
    }

    @Test
    fun negativeMoodPenaltyDownranksConflictingSongs() = runBlocking {
        // Both tracks have identical embeddings (similarity = 1.0), but track 1 has conflicting sad tags.
        val sadConflict = track(
            id = 1L,
            title = "Broken Heart (Ballad)",
            artist = "Artist A",
            embedding = floatArrayOf(1f, 0f),
            aliasKeywords = "sad heartbreak slow"
        )
        val happyMatch = track(
            id = 2L,
            title = "Sunny Celebration",
            artist = "Artist B",
            embedding = floatArrayOf(0.95f, 0.31f),
            aliasKeywords = "happy upbeat party"
        )
        val upbeatConflict = track(
            id = 3L,
            title = "Club Anthem",
            artist = "Artist C",
            embedding = floatArrayOf(1f, 0f),
            aliasKeywords = "dance edm party"
        )
        val sadMatch = track(
            id = 4L,
            title = "Rainy Tear",
            artist = "Artist D",
            embedding = floatArrayOf(0.95f, 0.31f),
            aliasKeywords = "sad melancholic"
        )

        val fakeProvider = object : TextEmbeddingProvider {
            override suspend fun embed(text: String): FloatArray = floatArrayOf(1f, 0f)
        }
        val tracks = listOf(sadConflict, happyMatch, upbeatConflict, sadMatch)
        val preFilter = Tier2PreFilter(
            getIndexedTracks = { tracks },
            getAllTracks = { tracks },
            embeddingProvider = fakeProvider
        )

        val happyResult = preFilter.filterTopCandidates("happy party mix", limit = 4)
        val sadConflictScore = happyResult.candidates.first { it.track.id == 1L }.score
        val happyMatchScore = happyResult.candidates.first { it.track.id == 2L }.score
        assertTrue(
            "Expected sad conflict ($sadConflictScore) to be penalized below happy match ($happyMatchScore)",
            sadConflictScore < happyMatchScore
        )

        val sadResult = preFilter.filterTopCandidates("ဝမ်းနည်း အသဲကွဲ", limit = 4)
        val upbeatConflictScore = sadResult.candidates.first { it.track.id == 3L }.score
        val sadMatchScore = sadResult.candidates.first { it.track.id == 4L }.score
        assertTrue(
            "Expected upbeat conflict ($upbeatConflictScore) to be penalized below sad match ($sadMatchScore)",
            upbeatConflictScore < sadMatchScore
        )
    }

    @Test
    fun metadataNoiseTagsAreStrippedInCompactPipePayload() = runBlocking {
        val tracks = listOf(
            track(
                id = 1L,
                title = "Golden Hour (Official Music Video) [Lyrics] (Mono)",
                artist = "JVKE - Topic",
                embedding = floatArrayOf(1f, 0f)
            ),
            track(
                id = 2L,
                title = "Midnight Train [Official Audio] (Live at Yangon) [Remastered 2024] - Topic",
                artist = "Lay Phyu",
                embedding = floatArrayOf(0.9f, 0.43f)
            ),
            track(
                id = 3L,
                title = "Acoustic Breeze (Lyrics Video)",
                artist = "Artist C",
                embedding = floatArrayOf(0.8f, 0.6f)
            )
        )
        val fakeProvider = object : TextEmbeddingProvider {
            override suspend fun embed(text: String): FloatArray = floatArrayOf(1f, 0f)
        }
        val preFilter = Tier2PreFilter(
            getIndexedTracks = { tracks },
            getAllTracks = { tracks },
            embeddingProvider = fakeProvider
        )

        val result = preFilter.filterTopCandidates("chill", limit = 3)
        val lines = result.compactPipePayload.lines().associateBy { it.substringBefore("|").toLong() }

        assertEquals("1|Golden Hour|JVKE", lines[1L])
        assertEquals("2|Midnight Train|Lay Phyu", lines[2L])
        assertEquals("3|Acoustic Breeze|Artist C", lines[3L])
    }

    @Test
    fun broadPlaylistQueryCapsArtistsInTop25Pool() = runBlocking {
        // 10 tracks by Dominant Artist with highest similarity, plus 25 tracks by unique artists.
        val dominantTracks = (1L..10L).map { id ->
            track(
                id = id,
                title = "Dominant Song $id",
                artist = "Dominant Artist",
                embedding = floatArrayOf(1f, 0f)
            )
        }
        val diverseTracks = (11L..35L).map { id ->
            track(
                id = id,
                title = "Diverse Song $id",
                artist = "Artist $id",
                embedding = floatArrayOf(0.9f, 0.43f)
            )
        }
        val allTracks = dominantTracks + diverseTracks
        val fakeProvider = object : TextEmbeddingProvider {
            override suspend fun embed(text: String): FloatArray = floatArrayOf(1f, 0f)
        }
        val preFilter = Tier2PreFilter(
            getIndexedTracks = { allTracks },
            getAllTracks = { allTracks },
            embeddingProvider = fakeProvider
        )

        val result = preFilter.filterTopCandidates("chill playlist")
        assertEquals(25, result.candidates.size)
        val dominantCount = result.candidates.count { it.track.artist == "Dominant Artist" }
        assertTrue("Expected at most 2 tracks from Dominant Artist, got $dominantCount", dominantCount <= 2)
    }
}
