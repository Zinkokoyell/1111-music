package com.zerowaste.music.domain.tier1

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Tier1RouterTest {
    private val track = TrackSearchRecord(
        id = 7,
        title = "Myo Gyi",
        artist = "Sample Artist",
        normalizedTitle = "myo gyi",
        normalizedArtist = "sample artist",
        aliasKeywords = ""
    )

    @Test
    fun routesFuzzyTrackMatchUsingFullScanWhenFtsMisses() = runBlocking {
        val router = Tier1Router(
            ftsSearch = { emptyList() },
            allSearchRecords = { listOf(track) }
        )

        val result = router.route("myo gyee")

        assertTrue(result is Tier1Result.PlayTrack)
        assertEquals(track, (result as Tier1Result.PlayTrack).track)
    }

    @Test
    fun intentRoutingSkipsSearchAndProtectsTrackTitleCollision() = runBlocking {
        var searched = false
        val router = Tier1Router(
            ftsSearch = { searched = true; emptyList() },
            allSearchRecords = { listOf(track) }
        )

        val intent = router.route("ကျော်လိုက်")
        val collision = router.route("play next to you")

        assertEquals(PlaybackAction.NEXT, (intent as Tier1Result.PlaybackIntent).action)
        assertTrue(collision is Tier1Result.NeedsSemanticFallback)
        assertTrue(searched)
    }

    @Test
    fun routesMoodQueryToSemanticFallback() = runBlocking {
        val matchingTitle = track.copy(
            title = "မိုးအေးအေးလေး",
            normalizedTitle = "မိုးအေးအေးလေး"
        )
        val router = Tier1Router(
            ftsSearch = { emptyList() },
            allSearchRecords = { listOf(matchingTitle) }
        )

        val result = router.route("မိုးအေးအေးလေးနဲ့ သီချင်း")

        assertTrue(result is Tier1Result.NeedsSemanticFallback)
        assertTrue((result as Tier1Result.NeedsSemanticFallback).bestScore < 0.85)
    }
}
