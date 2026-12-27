package com.zerowaste.music.data.online

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineRadioCuratorTest {

    private fun track(id: String, title: String, artist: String = "Artist"): OnlineTrack =
        OnlineTrack(
            id = id,
            url = "https://youtube.com/watch?v=$id",
            title = title,
            artist = artist,
            durationMs = 180_000L,
            thumbnailUrl = null
        )

    @Test
    fun parseCandidateLines_handlesPlainAndNumberedLines() {
        val raw = """
            1. Artist A|Song One
            2) Artist B | Song Two
            - Artist C|Song Three
            * Artist D | Song Four
            10 - Artist E|Song Five
            Ignore commentary line without pipe
            |Missing Artist
            Missing Title|
            Artist F|Song Six
        """.trimIndent()

        val parsed = OnlineRadioCurator.parseCandidateLines(raw)

        assertEquals(
            listOf(
                "Artist A" to "Song One",
                "Artist B" to "Song Two",
                "Artist C" to "Song Three",
                "Artist D" to "Song Four",
                "Artist E" to "Song Five",
                "Artist F" to "Song Six"
            ),
            parsed
        )
    }

    @Test
    fun curate_deduplicatesOfficialVideoAndLyrics_andExcludesSeedAndHistory() = runBlocking {
        val seed = track("seed", "Midnight Rain (Official Video)", "Luna")
        val history = listOf(track("h1", "Starlight (Lyrics)", "Luna"))
        val related = listOf(
            track("dupSeed", "Midnight Rain (Lyrics)", "Luna"),
            track("dupHist", "Starlight (Official Music Video)", "Luna"),
            track("a1", "Echoes (Official Video)", "Luna"),
            track("a2", "Echoes (Lyrics)", "Luna"),
            track("b1", "Drift Away (Official Audio)", "Luna"),
            track("b2", "Drift Away", "Luna")
        )

        val curator = OnlineRadioCurator(
            isGeminiReady = { false },
            generateGeminiText = { null },
            searchTrack = { null },
            searchTracks = { emptyList() },
            fetchRelated = { related }
        )

        val result = curator.curate(seed, history)

        assertEquals(listOf("a1", "b1"), result.map { it.id })
    }

    @Test
    fun curate_capsOutputAtTenTracks() = runBlocking {
        val seed = track("seed", "Seed Song", "Band")
        val related = (1..18).map { idx -> track("r$idx", "Track Number $idx", "Band") }

        val curator = OnlineRadioCurator(
            isGeminiReady = { false },
            generateGeminiText = { null },
            searchTrack = { null },
            searchTracks = { emptyList() },
            fetchRelated = { related }
        )

        val result = curator.curate(seed)

        assertEquals(10, result.size)
        assertEquals((1..10).map { "r$it" }, result.map { it.id })
    }

    @Test
    fun curate_fallsBackToRelatedAndSearchWhenTier3FailsOrYieldsTooFew() = runBlocking {
        val seed = track("seed", "Seed Song", "Band")
        var fallbackCalled = false
        var searchFallbackCalled = false

        val failingCurator = OnlineRadioCurator(
            isGeminiReady = { true },
            generateGeminiText = { throw IllegalStateException("offline") },
            searchTrack = { null },
            searchTracks = {
                searchFallbackCalled = true
                (4..8).map { track("s$it", "Search Track $it", "Band") }
            },
            fetchRelated = {
                fallbackCalled = true
                (1..3).map { track("r$it", "Related Track $it", "Band") }
            }
        )

        val fromFailure = failingCurator.curate(seed)
        assertTrue(fallbackCalled)
        assertTrue(searchFallbackCalled)
        assertEquals(8, fromFailure.size)

        var geminiFallbackCalled = false
        val sparseGeminiCurator = OnlineRadioCurator(
            isGeminiReady = { true },
            generateGeminiText = { "Band|Gemini One\nBand|Gemini Two" },
            searchTrack = { query ->
                if (query.contains("Gemini One")) track("g1", "Gemini One", "Band")
                else track("g2", "Gemini Two", "Band")
            },
            searchTracks = { emptyList() },
            fetchRelated = {
                geminiFallbackCalled = true
                (1..5).map { track("rel$it", "Related $it", "Band") }
            }
        )

        val fromSparse = sparseGeminiCurator.curate(seed)
        assertTrue(geminiFallbackCalled)
        assertEquals(listOf("g1", "g2", "rel1", "rel2", "rel3", "rel4", "rel5"), fromSparse.map { it.id })
        assertFalse(fromSparse.any { it.id == "seed" })
    }

    @Test
    fun curate_filtersLongAndTinyTracks_allowsUnknownDuration() = runBlocking {
        fun withDuration(id: String, durationMs: Long): OnlineTrack = track(id, "Track $id", "Band").copy(durationMs = durationMs)
        val seed = withDuration("seed", 180_000L)
        val related = listOf(
            withDuration("long", 215 * 60_000L + 23_000L),
            withDuration("tiny", 30_000L),
            withDuration("edge45", 45_000L),
            withDuration("edge900", 900_000L),
            withDuration("unknown", 0L),
            withDuration("ok", 200_000L)
        )
        val curator = OnlineRadioCurator(isGeminiReady = { false }, generateGeminiText = { null }, searchTrack = { null }, searchTracks = { emptyList() }, fetchRelated = { related })
        assertEquals(listOf("edge45", "edge900", "unknown", "ok"), curator.curate(seed).map { it.id })
    }
}
