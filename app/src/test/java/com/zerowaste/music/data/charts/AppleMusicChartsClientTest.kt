package com.zerowaste.music.data.charts

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppleMusicChartsClientTest {

    private val rssV2 = """
        {
          "feed": {
            "title": "Most Played Songs",
            "results": [
              {
                "name": "Song One",
                "artistName": "Artist One",
                "artworkUrl100": "https://is1.mzstatic.com/image/thumb/Music1/100x100bb.jpg",
                "genres": [{ "name": "Pop" }, { "name": "Music" }]
              },
              {
                "name": "Song Two",
                "artistName": "Artist Two",
                "artworkUrl100": "https://is1.mzstatic.com/image/thumb/Music2/100x100bb.png",
                "genres": [{ "name": "Music" }]
              }
            ]
          }
        }
    """.trimIndent()

    private val itunesRss = """
        {
          "feed": {
            "entry": [
              {
                "im:name": { "label": "Fallback Song" },
                "im:artist": { "label": "Fallback Artist" },
                "category": { "attributes": { "label": "K-Pop" } },
                "im:image": [
                  { "label": "https://is1.mzstatic.com/image/thumb/Music3/55x55bb.png", "attributes": { "height": "55" } },
                  { "label": "https://is1.mzstatic.com/image/thumb/Music3/170x170bb.png", "attributes": { "height": "170" } }
                ],
                "im:rank": { "label": "1" }
              },
              {
                "im:name": { "label": "Second Fallback" },
                "im:artist": { "label": "Other Artist" },
                "im:image": [
                  { "label": "https://is1.mzstatic.com/image/thumb/Music4/100x100bb.jpg", "attributes": { "height": "100" } }
                ],
                "im:rank": { "label": "2" }
              }
            ]
          }
        }
    """.trimIndent()

    private fun tempDir(): File = Files.createTempDirectory("charts-test").toFile()

    @Test
    fun parsesAppleRssV2AndUpgradesArtwork() {
        val tracks = AppleMusicChartsClient.parseAppleRssV2(rssV2)
        assertEquals(2, tracks.size)
        val first = tracks[0]
        assertEquals(1, first.rank)
        assertEquals("Song One", first.title)
        assertEquals("Artist One", first.artist)
        assertEquals("Pop", first.genre)
        assertEquals("Artist One - Song One", first.previewSearchQuery)
        assertEquals("https://is1.mzstatic.com/image/thumb/Music1/300x300bb.jpg", first.artworkUrl)
        assertEquals("Music", tracks[1].genre)
        assertEquals("https://is1.mzstatic.com/image/thumb/Music2/300x300bb.png", tracks[1].artworkUrl)
    }

    @Test
    fun parsesItunesRssFallbackAndUpgradesArtwork() {
        val tracks = AppleMusicChartsClient.parseItunesRss(itunesRss)
        assertEquals(2, tracks.size)
        assertEquals(1, tracks[0].rank)
        assertEquals("Fallback Song", tracks[0].title)
        assertEquals("Fallback Artist", tracks[0].artist)
        assertEquals("K-Pop", tracks[0].genre)
        assertEquals("https://is1.mzstatic.com/image/thumb/Music3/300x300bb.png", tracks[0].artworkUrl)
        assertEquals(null, tracks[1].genre)
        assertEquals("https://is1.mzstatic.com/image/thumb/Music4/300x300bb.jpg", tracks[1].artworkUrl)
        assertEquals("Other Artist - Second Fallback", tracks[1].previewSearchQuery)
    }

    @Test
    fun upgradesArtworkSizes() {
        val base = "https://is1.mzstatic.com/image/thumb/Music/100x100bb.jpg"
        assertEquals(
            "https://is1.mzstatic.com/image/thumb/Music/300x300bb.jpg",
            AppleMusicChartsClient.upgradeArtworkUrl(base)
        )
        assertEquals(
            "https://is1.mzstatic.com/image/thumb/Music/600x600bb.jpg",
            AppleMusicChartsClient.playbackArtworkUrl(base)
        )
        assertEquals("https://example.com/no-size.jpg", AppleMusicChartsClient.upgradeArtworkUrl("https://example.com/no-size.jpg"))
    }

    @Test
    fun fallsBackToItunesRssWhenPrimaryFails() = runBlocking {
        val client = AppleMusicChartsClient(
            cacheDir = tempDir(),
            fetch = { url ->
                if (url.contains("rss.marketingtools.apple.com")) throw IllegalStateException("HTTP 404")
                itunesRss
            }
        )
        val result = client.fetchTopSongs(Storefront.MYANMAR)
        assertTrue(result.isSuccess)
        assertEquals("Fallback Song", result.getOrThrow().tracks.first().title)
        assertTrue(result.getOrThrow().fetchedAtMs > 0L)
    }

    @Test
    fun servesFreshCacheThenStaleCacheOnFailure() = runBlocking {
        var now = 1_000_000L
        var calls = 0
        var fail = false
        val dir = tempDir()
        val client = AppleMusicChartsClient(
            cacheDir = dir,
            fetch = { url ->
                calls++
                if (fail) throw IllegalStateException("offline")
                if (url.contains("rss.marketingtools.apple.com")) rssV2 else itunesRss
            },
            nowMs = { now }
        )
        val first = client.fetchTopSongs(Storefront.GLOBAL_US).getOrThrow()
        assertEquals("Song One", first.tracks.first().title)
        assertEquals("Pop", first.tracks.first().genre)
        assertEquals(1_000_000L, first.fetchedAtMs)
        assertEquals(1, calls)

        now += 10 * 60 * 1000L
        val cached = client.fetchTopSongs(Storefront.GLOBAL_US).getOrThrow()
        assertEquals(1_000_000L, cached.fetchedAtMs)
        assertEquals(1, calls)

        now += 60 * 60 * 1000L
        fail = true
        val stale = client.fetchTopSongs(Storefront.GLOBAL_US)
        assertTrue(stale.isSuccess)
        assertEquals("Song One", stale.getOrThrow().tracks.first().title)
        assertEquals(1_000_000L, stale.getOrThrow().fetchedAtMs)
        assertEquals(3, calls)

        val diskClient = AppleMusicChartsClient(
            cacheDir = dir,
            fetch = { throw IllegalStateException("offline") },
            nowMs = { now + 60 * 60 * 1000L }
        )
        val diskStale = diskClient.fetchTopSongs(Storefront.GLOBAL_US)
        assertTrue(diskStale.isSuccess)
        assertEquals("Song Two", diskStale.getOrThrow().tracks[1].title)
        assertEquals("Pop", diskStale.getOrThrow().tracks[0].genre)
        assertEquals(1_000_000L, diskStale.getOrThrow().fetchedAtMs)
    }
}
