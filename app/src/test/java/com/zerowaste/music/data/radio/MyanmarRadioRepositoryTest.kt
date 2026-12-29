package com.zerowaste.music.data.radio

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MyanmarRadioRepositoryTest {

    private class FakeCache(var entry: RadioStationCache.Entry? = null) : RadioStationCache {
        var writes = 0
        override fun read(): RadioStationCache.Entry? = entry
        override fun write(stations: List<RadioStation>, fetchedAtMs: Long) {
            writes++
            entry = RadioStationCache.Entry(stations, fetchedAtMs)
        }
    }

    private val radioBrowserJson = """
        [
          {
            "stationuuid": "uuid-1",
            "name": "Shwe FM",
            "url": "http://fallback.example/shwe",
            "url_resolved": "https://stream.example/shwe.m3u8",
            "tags": "pop,news",
            "favicon": "https://img.example/shwe.png",
            "bitrate": "128",
            "codec": "HLS"
          },
          {
            "stationuuid": "uuid-2",
            "name": "Shwe FM",
            "url": "http://dup-name.example/other",
            "url_resolved": "http://dup-name.example/other",
            "tags": "",
            "favicon": "",
            "bitrate": 64
          },
          {
            "stationuuid": "uuid-3",
            "name": "Duplicate URL FM",
            "url": "https://stream.example/shwe.m3u8",
            "url_resolved": "",
            "tags": "",
            "favicon": "",
            "bitrate": "96"
          },
          {
            "stationuuid": "uuid-4",
            "name": "Mandalay FM",
            "url": "http://only-url.example/mandalay",
            "url_resolved": "",
            "tags": "music",
            "favicon": "",
            "bitrate": "48"
          }
        ]
    """.trimIndent()

    @Test
    fun parsesRadioBrowserJsonPrefersUrlResolvedAndDeduplicates() {
        val stations = MyanmarRadioRepository.parseRadioBrowser(radioBrowserJson)
        assertEquals(2, stations.size)

        val shwe = stations[0]
        assertEquals("Shwe FM", shwe.name)
        assertEquals("https://stream.example/shwe.m3u8", shwe.streamUrl)
        assertEquals("pop,news", shwe.tags)
        assertEquals("https://img.example/shwe.png", shwe.faviconUrl)
        assertEquals(128, shwe.bitrate)
        assertTrue(shwe.isHls)

        val mandalay = stations[1]
        assertEquals("Mandalay FM", mandalay.name)
        assertEquals("http://only-url.example/mandalay", mandalay.streamUrl)
        assertFalse(mandalay.isHls)
    }

    @Test
    fun returnsCachedStationsWithinSixHourTtlWithoutNetwork() {
        val now = 1_700_000_000_000L
        val cachedStations = listOf(
            RadioStation("c1", "Cached FM", "https://cache.example/live", "news", null, 128, false)
        )
        val cache = FakeCache(
            RadioStationCache.Entry(cachedStations, now - 5 * 60 * 60 * 1000L)
        )
        var networkCalls = 0
        val repository = MyanmarRadioRepository(
            cache = cache,
            nowMs = { now },
            httpGet = { networkCalls++; null }
        )

        val result = repository.getStations(forceRefresh = false)

        assertEquals(cachedStations, result.getOrThrow())
        assertEquals(0, networkCalls)
        assertEquals(0, cache.writes)
    }

    @Test
    fun refetchesWhenCacheExpiredAndWritesNewEntry() {
        val now = 1_700_000_000_000L
        val stale = listOf(
            RadioStation("old", "Old FM", "https://old.example/live", "", null, 64, false)
        )
        val cache = FakeCache(
            RadioStationCache.Entry(stale, now - 7 * 60 * 60 * 1000L)
        )
        val repository = MyanmarRadioRepository(
            cache = cache,
            nowMs = { now },
            httpGet = { url ->
                if (url == MyanmarRadioRepository.RADIO_BROWSER_URL) radioBrowserJson else null
            }
        )

        val stations = repository.getStations(forceRefresh = false).getOrThrow()

        assertEquals(2, stations.size)
        assertEquals("Shwe FM", stations[0].name)
        assertEquals(1, cache.writes)
        assertEquals(now, cache.entry?.fetchedAtMs)
    }

    @Test
    fun usesFallbackHostWhenPrimaryReturnsNull() {
        val requests = ArrayList<String>()
        val repository = MyanmarRadioRepository(
            cache = FakeCache(),
            nowMs = { 0L },
            httpGet = { url ->
                requests += url
                if (url == MyanmarRadioRepository.RADIO_BROWSER_FALLBACK_URL) radioBrowserJson else null
            }
        )

        val stations = repository.getStations(forceRefresh = true).getOrThrow()

        assertEquals(2, stations.size)
        assertTrue(requests.contains(MyanmarRadioRepository.RADIO_BROWSER_URL))
        assertTrue(requests.contains(MyanmarRadioRepository.RADIO_BROWSER_FALLBACK_URL))
    }

    @Test
    fun mergesOtaStationsAheadOfRadioBrowserAndDeduplicates() {
        val otaJson = """
            {
              "stations": [
                { "id": "ota-1", "name": "MRTV Live", "streamUrl": "https://ota.example/mrtv.m3u8", "tags": ["tv", "news"], "faviconUrl": "https://ota.example/logo.png", "bitrate": 128, "isHls": true },
                { "name": "Shwe FM", "streamUrl": "https://ota.example/shwe-other" }
              ]
            }
        """.trimIndent()
        val repository = MyanmarRadioRepository(
            cache = FakeCache(),
            nowMs = { 0L },
            httpGet = { url ->
                when {
                    url == MyanmarRadioRepository.OTA_URL -> otaJson
                    url == MyanmarRadioRepository.RADIO_BROWSER_URL -> radioBrowserJson
                    else -> null
                }
            }
        )

        val stations = repository.getStations(forceRefresh = true).getOrThrow()

        assertEquals("MRTV Live", stations.first().name)
        assertTrue(stations.first().isHls)
        assertEquals("tv,news", stations.first().tags)
        assertEquals(1, stations.count { it.name == "Shwe FM" })
        assertEquals(3, stations.size)
    }

    @Test
    fun ignoresOtaFailureAndStillReturnsRadioBrowserStations() {
        val repository = MyanmarRadioRepository(
            cache = FakeCache(),
            nowMs = { 0L },
            httpGet = { url ->
                when (url) {
                    MyanmarRadioRepository.OTA_URL -> null
                    MyanmarRadioRepository.RADIO_BROWSER_URL -> radioBrowserJson
                    else -> null
                }
            }
        )

        val stations = repository.getStations(forceRefresh = true).getOrThrow()

        assertEquals(2, stations.size)
        assertEquals("Shwe FM", stations[0].name)
    }

    @Test
    fun fallsBackToCacheWhenNetworkUnavailable() {
        val now = 1_700_000_000_000L
        val cachedStations = listOf(
            RadioStation("c1", "Cached FM", "https://cache.example/live", "", null, 128, false)
        )
        val cache = FakeCache(
            RadioStationCache.Entry(cachedStations, now - 7 * 60 * 60 * 1000L)
        )
        val repository = MyanmarRadioRepository(
            cache = cache,
            nowMs = { now },
            httpGet = { throw IOException("offline") }
        )

        val result = repository.getStations(forceRefresh = false)

        assertEquals(cachedStations, result.getOrThrow())
    }

    @Test
    fun failsWithIOExceptionWhenNoCacheAndNoResponse() {
        val repository = MyanmarRadioRepository(
            cache = null,
            nowMs = { 0L },
            httpGet = { null }
        )

        val result = repository.getStations(forceRefresh = false)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IOException)
    }
}
