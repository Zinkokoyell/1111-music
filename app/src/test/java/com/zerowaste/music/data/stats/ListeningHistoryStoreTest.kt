package com.zerowaste.music.data.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ListeningHistoryStoreTest {

    private class FakeHistoryStorage : HistoryStorage {
        val values = mutableMapOf<String, String>()
        override fun read(key: String): String? = values[key]
        override fun write(key: String, value: String) {
            values[key] = value
        }
    }

    private val dayMs = 24L * 60L * 60L * 1000L
    private var now = 1_000L * dayMs
    private val storage = FakeHistoryStorage()
    private val store = ListeningHistoryStore(storage) { now }

    private fun localPlay(id: Long, title: String, artist: String = "Artist", playedAtMs: Long = 0L) = RecentPlay(
        trackKey = "local:$id",
        title = title,
        artist = artist,
        artworkUri = "content://media/$id",
        localTrackId = id,
        durationMs = 180_000L,
        playedAtMs = playedAtMs
    )

    private fun onlinePlay(id: String, title: String, artist: String = "Artist", playedAtMs: Long = 0L) = RecentPlay(
        trackKey = "online:$id",
        title = title,
        artist = artist,
        artworkUri = "https://img.example/$id.jpg?a=1&b=2",
        onlineTrackId = id,
        onlineUrl = "https://www.youtube.com/watch?v=$id&t=10",
        durationMs = 200_000L,
        playedAtMs = playedAtMs
    )

    @Test
    fun `recent plays dedupe by track and keep newest first`() {
        store.recordPlay(localPlay(1L, "One"))
        now += 1_000L
        store.recordPlay(onlinePlay("abc", "Two"))
        now += 1_000L
        store.recordPlay(localPlay(1L, "One"))
        val recent = store.historyFlow.value.recent
        assertEquals(listOf("local:1", "online:abc"), recent.map { it.trackKey })
        assertEquals("https://www.youtube.com/watch?v=abc&t=10", recent[1].onlineUrl)
        assertEquals("https://img.example/abc.jpg?a=1&b=2", recent[1].artworkUri)
        assertEquals(true, recent[1].isOnline)
    }

    @Test
    fun `recent plays are capped and ignore blank titles`() {
        repeat(ListeningHistoryStore.RECENT_LIMIT + 5) { index ->
            now += 1_000L
            store.recordPlay(localPlay(index.toLong(), "Track $index"))
        }
        store.recordPlay(localPlay(99L, "   "))
        val recent = store.historyFlow.value.recent
        assertEquals(ListeningHistoryStore.RECENT_LIMIT, recent.size)
        assertEquals("local:16", recent.first().trackKey)
        assertEquals("local:5", recent.last().trackKey)
    }

    @Test
    fun `weekly replay ranks plays inside the last seven days`() {
        store.recordPlay(localPlay(1L, "Old Hit", "Old Band", playedAtMs = now - 8L * dayMs))
        store.recordPlay(localPlay(2L, "Fresh", "Band A", playedAtMs = now - 3L * dayMs))
        store.recordPlay(localPlay(2L, "Fresh", "Band A", playedAtMs = now - 2L * dayMs))
        store.recordPlay(onlinePlay("x", "Other", "Band B", playedAtMs = now - dayMs))
        val snapshot = store.historyFlow.value
        assertEquals(3, snapshot.weeklyPlayCount)
        assertEquals(WeeklyTop("Fresh", "Band A", 2), snapshot.weeklyTopSong)
        assertEquals("Band A", snapshot.weeklyTopArtist?.title)
        assertEquals(2, snapshot.weeklyTopArtist?.playCount)
    }

    @Test
    fun `empty history has no weekly replay`() {
        val snapshot = store.historyFlow.value
        assertEquals(0, snapshot.weeklyPlayCount)
        assertNull(snapshot.weeklyTopSong)
        assertNull(snapshot.weeklyTopArtist)
    }

    @Test
    fun `snapshot survives reload from storage`() {
        store.recordPlay(localPlay(7L, "Pipe | Newline\nTitle"))
        val reloaded = ListeningHistoryStore(storage) { now + 1_000L }.historyFlow.value
        assertEquals("Pipe | Newline\nTitle", reloaded.recent.single().title)
        assertEquals("Pipe | Newline\nTitle", reloaded.weeklyTopSong?.title)
        assertEquals(1, reloaded.weeklyPlayCount)
    }
}
