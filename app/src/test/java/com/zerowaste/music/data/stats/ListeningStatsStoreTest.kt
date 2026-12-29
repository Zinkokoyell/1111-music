package com.zerowaste.music.data.stats

import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListeningStatsStoreTest {

    private class FakeStorage : StatsStorage {
        val values = mutableMapOf<String, Long>()
        val strings = mutableMapOf<String, String>()
        override fun readLong(key: String, fallback: Long): Long = values[key] ?: fallback
        override fun writeLong(key: String, value: Long) {
            values[key] = value
        }

        override fun readString(key: String): String? = strings[key]
        override fun writeString(key: String, value: String) {
            strings[key] = value
        }

        override fun remove(key: String) {
            values.remove(key)
            strings.remove(key)
        }

        override fun keys(): Set<String> = (values.keys + strings.keys).toSet()
    }

    private var today = LocalDate.of(2026, 12, 21).with(DayOfWeek.MONDAY)
    private val storage = FakeStorage()
    private val store = ListeningStatsStore(storage) { today }

    private fun minutes(count: Long) {
        store.addListeningTime(count * 60_000L)
    }

    @Test
    fun `sub sixty seconds does not start streak`() {
        minutes(0)
        store.addListeningTime(45_000L)
        val stats = store.statsFlow.value
        assertEquals(45L, stats.todaySeconds)
        assertEquals(0, stats.currentStreakDays)
        assertEquals(0, stats.bestStreakDays)
        assertFalse(stats.last7Days.last().isActive)
    }

    @Test
    fun `sixty seconds activates today and starts streak`() {
        minutes(1)
        val stats = store.statsFlow.value
        assertEquals(60L, stats.todaySeconds)
        assertEquals(1, stats.currentStreakDays)
        assertEquals(1, stats.bestStreakDays)
        assertTrue(stats.last7Days.last().isActive)
        assertTrue(stats.last7Days.last().isToday)
    }

    @Test
    fun `streak survives next morning before listening`() {
        minutes(5)
        today = today.plusDays(1)
        val stats = store.statsFlow.value
        assertEquals(0L, stats.todaySeconds)
        assertEquals(1, stats.currentStreakDays)
    }

    @Test
    fun `missing a full day resets streak and keeps best`() {
        minutes(5)
        today = today.plusDays(1)
        minutes(5)
        assertEquals(2, store.statsFlow.value.currentStreakDays)
        today = today.plusDays(2)
        val stats = store.statsFlow.value
        assertEquals(0, stats.currentStreakDays)
        assertEquals(2, stats.bestStreakDays)
    }

    @Test
    fun `week seconds and last seven days align`() {
        minutes(2)
        today = today.plusDays(1)
        minutes(1)
        minutes(2)
        today = today.plusDays(1)
        minutes(1)
        val stats = store.statsFlow.value
        assertEquals(6L * 60L, stats.weekSeconds)
        assertEquals(7, stats.last7Days.size)
        assertEquals(120L, stats.last7Days[4].seconds)
        assertEquals(180L, stats.last7Days[5].seconds)
        assertEquals(60L, stats.last7Days[6].seconds)
        assertEquals("W", stats.last7Days.last().dayLabel)
        assertEquals(listOf("T", "F", "S", "S", "M", "T", "W"), stats.last7Days.map { it.dayLabel })
        assertTrue(stats.last7Days.last().isToday)
    }

    @Test
    fun `old day keys are pruned after retention window`() {
        minutes(2)
        repeat(40) { today = today.plusDays(1) }
        minutes(2)
        val dayKeys = storage.keys().filter { it.startsWith("day_") }
        assertTrue(dayKeys.size <= ListeningStatsStore.RETENTION_DAYS.toInt())
        assertFalse(dayKeys.contains("day_" + LocalDate.of(2026, 12, 21).toEpochDay()))
        assertEquals(1, store.statsFlow.value.bestStreakDays)
    }

    @Test
    fun `abnormal delta spike is clamped`() {
        store.addListeningTime(10_000_000L)
        assertEquals(120L, store.statsFlow.value.todaySeconds)
    }

    @Test
    fun `online recent play persists metadata without counting stats`() {
        val play = RecentPlay(
            trackKey = "online:abc123",
            title = "Online Song",
            artist = "Online Artist",
            artworkUri = "https://i.ytimg.com/vi/abc123/hqdefault.jpg",
            onlineTrackId = "abc123",
            onlineUrl = "https://www.youtube.com/watch?v=abc123",
            durationMs = 180_000L,
            playedAtMs = 1_700_000_000_000L
        )
        store.recordRecentPlay(play)
        val reloaded = ListeningStatsStore(storage) { today }
        val recent = reloaded.statsFlow.value.recentPlays
        assertEquals(listOf(play), recent)
        assertEquals(0L, reloaded.statsFlow.value.todaySeconds)
        assertEquals(0, reloaded.statsFlow.value.currentStreakDays)
    }

    @Test
    fun `recent plays are capped and deduped by track key`() {
        repeat(ListeningStatsStore.RECENT_PLAY_LIMIT + 5) { index ->
            store.recordRecentPlay(
                RecentPlay(
                    trackKey = "online:track${index}",
                    title = "Song ${index}",
                    artist = "Artist",
                    onlineTrackId = "track${index}",
                    onlineUrl = "https://www.youtube.com/watch?v=track${index}",
                    playedAtMs = 1_000L + index
                )
            )
        }
        store.recordRecentPlay(
            RecentPlay(
                trackKey = "online:track10",
                title = "Song 10 Updated",
                artist = "Artist",
                onlineTrackId = "track10",
                onlineUrl = "https://www.youtube.com/watch?v=track10",
                playedAtMs = 9_999L
            )
        )
        val recent = store.statsFlow.value.recentPlays
        assertEquals(ListeningStatsStore.RECENT_PLAY_LIMIT, recent.size)
        assertEquals("online:track10", recent.first().trackKey)
        assertEquals("Song 10 Updated", recent.first().title)
        assertEquals(1, recent.count { it.trackKey == "online:track10" })
    }
}
