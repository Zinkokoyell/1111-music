package com.zerowaste.music.data.stats

import android.content.Context
import android.content.SharedPreferences
import java.net.URLDecoder
import java.net.URLEncoder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class RecentPlay(
    val trackKey: String,
    val title: String,
    val artist: String,
    val artworkUri: String? = null,
    val localTrackId: Long? = null,
    val onlineTrackId: String? = null,
    val onlineUrl: String? = null,
    val durationMs: Long = 0L,
    val playedAtMs: Long = 0L,
) {
    val isOnline: Boolean get() = !onlineTrackId.isNullOrBlank() && !onlineUrl.isNullOrBlank()
}

data class WeeklyTop(
    val title: String,
    val artist: String,
    val playCount: Int,
)

data class ListeningHistorySnapshot(
    val recent: List<RecentPlay> = emptyList(),
    val weeklyTopSong: WeeklyTop? = null,
    val weeklyTopArtist: WeeklyTop? = null,
    val weeklyPlayCount: Int = 0,
)

interface HistoryStorage {
    fun read(key: String): String?
    fun write(key: String, value: String)
}

class SharedPreferencesHistoryStorage(
    private val prefs: SharedPreferences,
) : HistoryStorage {
    override fun read(key: String): String? = prefs.getString(key, null)
    override fun write(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
}

class ListeningHistoryStore(
    private val storage: HistoryStorage,
    private val nowProvider: () -> Long,
) {
    private val _historyFlow = MutableStateFlow(buildSnapshot())
    val historyFlow: StateFlow<ListeningHistorySnapshot> = _historyFlow.asStateFlow()

    @Synchronized
    fun recordPlay(play: RecentPlay) {
        if (play.trackKey.isBlank() || play.title.isBlank()) return
        val now = nowProvider()
        val stamped = play.copy(
            playedAtMs = if (play.playedAtMs > 0L) play.playedAtMs else now,
            title = play.title.trim(),
            artist = play.artist.trim()
        )
        val recent = (listOf(stamped) + loadRecent().filterNot { it.trackKey == stamped.trackKey })
            .take(RECENT_LIMIT)
        val events = (
            listOf(HistoryEvent(stamped.trackKey, stamped.title, stamped.artist, stamped.playedAtMs)) +
                loadEvents()
            )
            .filter { it.playedAtMs >= now - EVENT_RETENTION_MS }
            .take(EVENT_LIMIT)
        storage.write(KEY_RECENT, recent.joinToString(RECORD_SEPARATOR) { encodeRecent(it) })
        storage.write(KEY_EVENTS, events.joinToString(RECORD_SEPARATOR) { encodeEvent(it) })
        _historyFlow.value = buildSnapshot(recent, events)
    }

    @Synchronized
    fun refresh() {
        _historyFlow.value = buildSnapshot()
    }

    private fun buildSnapshot(
        recent: List<RecentPlay> = loadRecent(),
        events: List<HistoryEvent> = loadEvents(),
    ): ListeningHistorySnapshot {
        val cutoff = nowProvider() - WEEK_MS
        val weekly = events.filter { it.playedAtMs >= cutoff }
        val topSong = weekly.groupBy { it.trackKey }.maxByOrNull { it.value.size }?.value
        val topArtist = weekly
            .filter { it.artist.isNotBlank() }
            .groupBy { it.artist.trim().lowercase() }
            .maxByOrNull { it.value.size }
            ?.value
        return ListeningHistorySnapshot(
            recent = recent.filter { it.title.isNotBlank() }.take(RECENT_LIMIT),
            weeklyTopSong = topSong?.firstOrNull()?.let {
                WeeklyTop(title = it.title, artist = it.artist, playCount = topSong.size)
            },
            weeklyTopArtist = topArtist?.firstOrNull()?.let {
                WeeklyTop(title = it.artist.trim(), artist = it.artist.trim(), playCount = topArtist.size)
            },
            weeklyPlayCount = weekly.size
        )
    }

    private fun loadRecent(): List<RecentPlay> = storage.read(KEY_RECENT)
        .orEmpty()
        .split(RECORD_SEPARATOR)
        .mapNotNull { decodeRecent(it) }

    private fun loadEvents(): List<HistoryEvent> = storage.read(KEY_EVENTS)
        .orEmpty()
        .split(RECORD_SEPARATOR)
        .mapNotNull { decodeEvent(it) }

    private data class HistoryEvent(
        val trackKey: String,
        val title: String,
        val artist: String,
        val playedAtMs: Long,
    )

    companion object {
        const val RECENT_LIMIT = 12
        const val EVENT_LIMIT = 400
        private const val WEEK_MS = 7L * 24L * 60L * 60L * 1000L
        private const val EVENT_RETENTION_MS = 14L * 24L * 60L * 60L * 1000L
        private const val RECORD_SEPARATOR = "\n"
        private const val FIELD_SEPARATOR = "|"
        private const val PREFS_NAME = "listening_history"
        private const val KEY_RECENT = "recent_plays"
        private const val KEY_EVENTS = "play_events"

        @Volatile
        private var instance: ListeningHistoryStore? = null

        fun getInstance(context: Context): ListeningHistoryStore = instance ?: synchronized(this) {
            instance ?: ListeningHistoryStore(
                SharedPreferencesHistoryStorage(
                    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ),
                { System.currentTimeMillis() }
            ).also { instance = it }
        }

        private fun encodeRecent(play: RecentPlay): String = listOf(
            play.trackKey,
            play.title,
            play.artist,
            play.artworkUri.orEmpty(),
            play.localTrackId?.toString().orEmpty(),
            play.onlineTrackId.orEmpty(),
            play.onlineUrl.orEmpty(),
            play.durationMs.toString(),
            play.playedAtMs.toString()
        ).joinToString(FIELD_SEPARATOR) { encodeField(it) }

        private fun decodeRecent(line: String): RecentPlay? {
            val parts = splitFields(line)
            if (parts.size < 9 || parts[0].isBlank()) return null
            return RecentPlay(
                trackKey = parts[0],
                title = parts[1],
                artist = parts[2],
                artworkUri = parts[3].takeIf { it.isNotBlank() },
                localTrackId = parts[4].toLongOrNull(),
                onlineTrackId = parts[5].takeIf { it.isNotBlank() },
                onlineUrl = parts[6].takeIf { it.isNotBlank() },
                durationMs = parts[7].toLongOrNull() ?: 0L,
                playedAtMs = parts[8].toLongOrNull() ?: 0L
            )
        }

        private fun encodeEvent(event: HistoryEvent): String = listOf(
            event.trackKey,
            event.title,
            event.artist,
            event.playedAtMs.toString()
        ).joinToString(FIELD_SEPARATOR) { encodeField(it) }

        private fun decodeEvent(line: String): HistoryEvent? {
            val parts = splitFields(line)
            if (parts.size < 4 || parts[0].isBlank()) return null
            return HistoryEvent(
                trackKey = parts[0],
                title = parts[1],
                artist = parts[2],
                playedAtMs = parts[3].toLongOrNull() ?: 0L
            )
        }

        private fun encodeField(value: String): String = URLEncoder.encode(value, "UTF-8")

        private fun splitFields(line: String): List<String> {
            if (line.isBlank()) return emptyList()
            val decoded = line.split(FIELD_SEPARATOR).map { field ->
                runCatching { URLDecoder.decode(field, "UTF-8") }.getOrDefault(field)
            }
            return decoded
        }
    }
}
