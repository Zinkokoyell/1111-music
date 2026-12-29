package com.zerowaste.music.data.vibe

import java.time.LocalDate
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VibeCopyManagerTest {

    private class FakeStore : VibeKeyValueStore {
        val map = mutableMapOf<String, String>()
        override fun getString(key: String, default: String?): String? = map[key] ?: default
        override fun putString(key: String, value: String) {
            map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
    }

    private val utc = TimeZone.getTimeZone("UTC")
    private val now = utcMillis(2026, 12, 29, 10, 0)
    private val batchLines = listOf(
        "Chase the morning light",
        "Keep your coffee warm",
        "Let the record spin",
        "Slow down and breathe",
        "Good things are coming"
    )
    private val batchText = batchLines.joinToString("\n")

    private fun utcMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance(utc).apply {
            clear()
            set(year, month - 1, day, hour, minute, 0)
        }.timeInMillis

    private fun manager(
        store: FakeStore = FakeStore(),
        gemini: (suspend (String) -> Result<String>)? = null,
        ota: (suspend () -> String?)? = { null },
        contextProvider: VibeContextProvider? = null
    ) = VibeCopyManager(store, gemini, ota, utc, contextProvider)

    @Test
    fun `sanitize strips markers markdown quotes bullets and non ascii`() {
        assertEquals("Hello world from here", VibeCopyManager.sanitizeVibeLine("  1. **Hello** `world` \"from\" 'here' "))
        assertEquals("Fresh beats today", VibeCopyManager.sanitizeVibeLine("- Fresh beats today"))
        assertEquals("Caf vibes tonight", VibeCopyManager.sanitizeVibeLine("Caf\u00e9 vibes \u2014 tonight \uD83C\uDFB5"))
        assertEquals("Plain line without comment", VibeCopyManager.sanitizeVibeLine("Plain line without comment // trailing"))
        assertEquals("", VibeCopyManager.sanitizeVibeLine("Hi"))
        assertEquals("", VibeCopyManager.sanitizeVibeLine("   short "))
    }

    @Test
    fun `sanitize clamps to sixty chars and stays ascii`() {
        val clamped = VibeCopyManager.sanitizeVibeLine("word ".repeat(30))
        assertTrue(clamped.length in 8..60)
        assertFalse(clamped.endsWith(" "))
        assertTrue(clamped.all { it in ' '..'~' })
        val solid = VibeCopyManager.sanitizeVibeLine("a".repeat(100))
        assertEquals(60, solid.length)
    }

    @Test
    fun `tier3 caches five lines for twenty five minutes and rotates`() = runBlocking {
        var calls = 0
        val store = FakeStore()
        val mgr = manager(store = store, gemini = {
            calls++
            Result.success(batchText)
        })
        val first = mgr.getNextVibeLine(VibeBucket.CHILL, "Alex", now)
        val second = mgr.getNextVibeLine(VibeBucket.CHILL, "Alex", now + 1_000L)
        val third = mgr.getNextVibeLine(VibeBucket.CHILL, "Alex", now + 2_000L)
        assertEquals(1, calls)
        assertEquals(batchLines[0], first)
        assertEquals(batchLines[1], second)
        assertEquals(batchLines[2], third)

        val beforeExpiry = mgr.getNextVibeLine(VibeBucket.CHILL, "Alex", now + 24 * 60_000L + 59_000L)
        assertEquals(1, calls)
        assertEquals(batchLines[3], beforeExpiry)

        val afterExpiry = mgr.getNextVibeLine(VibeBucket.CHILL, "Alex", now + 25 * 60_000L)
        assertEquals(2, calls)
        assertEquals(batchLines[0], afterExpiry)
    }

    @Test
    fun `rotation wraps after five reads`() = runBlocking {
        val mgr = manager(gemini = { Result.success(batchText) })
        val read = (0 until 6).map { mgr.getNextVibeLine(VibeBucket.FOCUS, null, now + it) }
        assertEquals(batchLines, read.take(5))
        assertEquals(batchLines[0], read[5])
    }

    @Test
    fun `bucket change invalidates cache immediately`() = runBlocking {
        var calls = 0
        val mgr = manager(gemini = {
            calls++
            if (calls == 1) Result.success(batchText) else Result.success(
                "Upbeat lines for today\nDance until the sun goes down\nBright songs on repeat\nMove and feel alive\nGood energy all around"
            )
        })
        val chill = mgr.getNextVibeLine(VibeBucket.CHILL, null, now)
        assertEquals(batchLines[0], chill)
        val upbeat = mgr.getNextVibeLine(VibeBucket.UPBEAT, null, now + 1_000L)
        assertEquals(2, calls)
        assertEquals("Upbeat lines for today", upbeat)
        assertNotEquals(chill, upbeat)
    }

    @Test
    fun `tier1 fallback used when gemini fails or absent`() = runBlocking {
        val failing = manager(gemini = { Result.failure(IllegalStateException("offline")) })
        val line = failing.getNextVibeLine(VibeBucket.DEFAULT, null, now)
        assertTrue(line.startsWith("Good morning"))
        assertTrue(line.length in 8..60)
        assertTrue(line.all { it in ' '..'~' })

        val named = failing.getNextVibeLine(VibeBucket.CHILL, "Alex", now)
        assertTrue(named.contains("Alex"))
        assertTrue(named.length <= 60)

        val none = manager()
        val fallback = none.getNextVibeLine(VibeBucket.SAD, "  \u5F20\u4F1F  ", now)
        assertTrue(fallback.isNotBlank())
        assertTrue(fallback.all { it in ' '..'~' })
    }

    @Test
    fun `ota full date overrides short date and caches for six hours`() = runBlocking {
        var fetches = 0
        val json = """{"dates":{"2026-12-29":"Full date special vibe line","12-29":"Short date special vibe line"}}"""
        val mgr = manager(
            gemini = { Result.success(batchText) },
            ota = {
                fetches++
                json
            }
        )
        val line = mgr.getNextVibeLine(VibeBucket.CHILL, "Alex", now)
        assertEquals("Full date special vibe line", line)
        assertEquals(1, fetches)

        mgr.getNextVibeLine(VibeBucket.SAD, null, now + 60_000L)
        assertEquals(1, fetches)

        mgr.getNextVibeLine(VibeBucket.CHILL, null, now + 6 * 60 * 60 * 1000L)
        assertEquals(2, fetches)
    }

    @Test
    fun `ota short date matches and exact date takes priority`() = runBlocking {
        val shortOnly = """{"dates":{"12-29":"Short date special vibe line","2026-12-28":"Yesterday line only here"}}"""
        val mgr = manager(ota = { shortOnly })
        assertEquals("Short date special vibe line", mgr.getNextVibeLine(VibeBucket.DEFAULT, null, now))

        val otherDay = utcMillis(2026, 12, 28, 10, 0)
        assertEquals("Yesterday line only here", mgr.getNextVibeLine(VibeBucket.DEFAULT, null, otherDay))
    }

    @Test
    fun `ota offline or 404 fails silently to tier1`() = runBlocking {
        val offline = manager(ota = { null })
        val line = offline.getNextVibeLine(VibeBucket.DEFAULT, null, now)
        assertTrue(line.isNotBlank())
        assertTrue(line.all { it in ' '..'~' })

        val badJson = manager(ota = { "not json" })
        val badLine = badJson.getNextVibeLine(VibeBucket.DEFAULT, null, now)
        assertTrue(badLine.isNotBlank())
    }

    @Test
    fun `infer vibe bucket picks keywords and defaults`() {
        assertEquals(VibeBucket.SAD, VibeCopyManager.inferVibeBucket("Tears in the Rain", "Someone", "Pop"))
        assertEquals(VibeBucket.FOCUS, VibeCopyManager.inferVibeBucket("Deep Focus", "Lo-Fi", "instrumental"))
        assertEquals(VibeBucket.UPBEAT, VibeCopyManager.inferVibeBucket("Dance All Night", "DJ", "edm"))
        assertEquals(VibeBucket.CHILL, VibeCopyManager.inferVibeBucket("Rainy Evening", "Acoustic", "jazz"))
        assertEquals(VibeBucket.DEFAULT, VibeCopyManager.inferVibeBucket("Track 7", "Unknown", ""))
    }

    @Test
    fun `local date matches fixed international events and soon window`() {
        assertEquals("New Year's Day", VibeContextProvider.eventTagFor(LocalDate.of(2027, 1, 1)))
        assertEquals("New Year's Eve", VibeContextProvider.eventTagFor(LocalDate.of(2026, 12, 31)))
        assertEquals("Valentine's Day", VibeContextProvider.eventTagFor(LocalDate.of(2027, 2, 14)))
        assertEquals("Halloween", VibeContextProvider.eventTagFor(LocalDate.of(2026, 10, 31)))
        assertEquals("Christmas Eve", VibeContextProvider.eventTagFor(LocalDate.of(2026, 12, 24)))
        assertEquals("Christmas Day", VibeContextProvider.eventTagFor(LocalDate.of(2026, 12, 25)))
        assertEquals("Christmas Eve soon", VibeContextProvider.eventTagFor(LocalDate.of(2026, 12, 22)))
        assertEquals("Christmas Eve soon", VibeContextProvider.eventTagFor(LocalDate.of(2026, 12, 23)))
        assertEquals("New Year's Eve soon", VibeContextProvider.eventTagFor(LocalDate.of(2026, 12, 29)))
        assertEquals("New Year's Eve soon", VibeContextProvider.eventTagFor(LocalDate.of(2026, 12, 30)))
        assertEquals("Valentine's Day soon", VibeContextProvider.eventTagFor(LocalDate.of(2027, 2, 13)))
        assertEquals("Halloween soon", VibeContextProvider.eventTagFor(LocalDate.of(2026, 10, 30)))
        assertNull(VibeContextProvider.eventTagFor(LocalDate.of(2026, 12, 26)))
        assertNull(VibeContextProvider.eventTagFor(LocalDate.of(2026, 7, 4)))
    }

    @Test
    fun `wmo weather code maps to compact tag`() {
        assertEquals("clear 24C", VibeContextProvider.weatherTagFor(0, 24.4))
        assertEquals("cloudy 12C", VibeContextProvider.weatherTagFor(3, 11.6))
        assertEquals("rainy 18C", VibeContextProvider.weatherTagFor(63, 18.0))
        assertEquals("snowy -1C", VibeContextProvider.weatherTagFor(71, -1.2))
        assertEquals("drizzle 9C", VibeContextProvider.weatherTagFor(53, 9.0))
        assertEquals("foggy 6C", VibeContextProvider.weatherTagFor(45, 6.2))
        assertEquals("stormy 21C", VibeContextProvider.weatherTagFor(95, 20.7))
    }

    @Test
    fun `weather geo and open meteo cached six hours and fail silently offline`() = runBlocking {
        val store = FakeStore()
        var clock = 1_000_000L
        var geoCalls = 0
        var meteoCalls = 0
        val urls = mutableListOf<String>()
        val provider = VibeContextProvider(store, { clock }, { url ->
            urls += url
            when {
                url.startsWith(VibeContextProvider.GEO_URL) -> {
                    geoCalls++
                    """{"latitude":"-6.2000","longitude":"106.8166"}"""
                }
                url.startsWith(VibeContextProvider.WEATHER_URL) -> {
                    meteoCalls++
                    """{"current":{"temperature_2m":24.4,"weather_code":0}}"""
                }
                else -> null
            }
        })
        val first = provider.getContext(LocalDate.of(2026, 12, 29))
        assertEquals("clear 24C", first.weatherTag)
        assertEquals("New Year's Eve soon", first.eventTag)
        assertEquals("clear 24C, New Year's Eve soon", first.promptLine())
        assertEquals(1, geoCalls)
        assertEquals(1, meteoCalls)
        assertTrue(urls.last().contains("latitude=-6.200"))
        assertTrue(urls.last().contains("longitude=106.817"))
        assertTrue(urls.last().contains("current=temperature_2m,weather_code"))

        clock += 6 * 60 * 60 * 1000L - 1
        assertEquals("clear 24C", provider.getContext(LocalDate.of(2026, 12, 29)).weatherTag)
        assertEquals(1, meteoCalls)

        clock += 1
        assertEquals("clear 24C", provider.getContext(LocalDate.of(2027, 1, 1)).weatherTag)
        assertEquals(2, geoCalls)
        assertEquals(2, meteoCalls)

        val offline = VibeContextProvider(FakeStore(), { clock }, { null })
        val ctx = offline.getContext(LocalDate.of(2026, 12, 25))
        assertNull(ctx.weatherTag)
        assertEquals("Christmas Day", ctx.eventTag)
    }

    @Test
    fun `tier3 prompt injects only non null weather and event tags`() = runBlocking {
        val prompts = mutableListOf<String>()
        val weatherProvider = VibeContextProvider(FakeStore(), { now }, { url ->
            if (url.startsWith(VibeContextProvider.GEO_URL)) {
                """{"latitude":10.0,"longitude":20.0}"""
            } else {
                """{"current":{"temperature_2m":5.2,"weather_code":0}}"""
            }
        })
        val withWeather = manager(
            store = FakeStore(),
            gemini = { prompt ->
                prompts += prompt
                Result.success(batchText)
            },
            contextProvider = weatherProvider
        )
        withWeather.getNextVibeLine(VibeBucket.CHILL, null, now)
        assertTrue(prompts[0].contains("ctx: clear 5C, New Year's Eve soon."))

        val offlineProvider = VibeContextProvider(FakeStore(), { now }, { null })
        val eventOnly = manager(
            store = FakeStore(),
            gemini = { prompt ->
                prompts += prompt
                Result.success(batchText)
            },
            contextProvider = offlineProvider
        )
        eventOnly.getNextVibeLine(VibeBucket.CHILL, null, now)
        assertTrue(prompts[1].contains("ctx: New Year's Eve soon."))
        assertFalse(prompts[1].contains("clear 5C"))

        val noContext = manager(
            store = FakeStore(),
            gemini = { prompt ->
                prompts += prompt
                Result.success(batchText)
            }
        )
        noContext.getNextVibeLine(VibeBucket.CHILL, null, now)
        assertFalse(prompts[2].contains("ctx:"))
    }

    @Test
    fun `tier1 fallback adds event aware lines when context provider attached`() = runBlocking {
        val provider = VibeContextProvider(FakeStore(), { now }, { null })
        val failing = manager(
            store = FakeStore(),
            gemini = { Result.failure(IllegalStateException("offline")) },
            contextProvider = provider
        )
        val line = failing.getNextVibeLine(VibeBucket.CHILL, null, now)
        assertTrue(line.contains("new years eve"))
        assertTrue(line.length in 8..60)

        val batch = failing.getVibeBatch(VibeBucket.DEFAULT, "Alex", now)
        assertEquals(5, batch.size)
        assertTrue(batch.any { it.contains("new years eve") })
        assertTrue(batch.all { it.length in 8..60 && it.all { c -> c in ' '..'~' } })

        val plain = failing.getNextVibeLine(VibeBucket.DEFAULT, null, utcMillis(2026, 7, 4, 10, 0))
        assertTrue(plain.startsWith("Good morning"))
    }
}
