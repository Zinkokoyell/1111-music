package com.zerowaste.music.data.stats

import android.content.Context
import android.content.SharedPreferences
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.DayOfWeek
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DailyActivity(
    val dayLabel: String,
    val seconds: Long,
    val isActive: Boolean,
    val isToday: Boolean,
)

data class ListeningStatsSnapshot(
    val todaySeconds: Long = 0L,
    val weekSeconds: Long = 0L,
    val currentStreakDays: Int = 0,
    val bestStreakDays: Int = 0,
    val last7Days: List<DailyActivity> = emptyList(),
    val recentPlays: List<RecentPlay> = emptyList(),
)

interface StatsStorage {
    fun readLong(key: String, fallback: Long): Long
    fun writeLong(key: String, value: Long)
    fun readString(key: String): String? = null
    fun writeString(key: String, value: String) {}
    fun remove(key: String)
    fun keys(): Set<String>
}

class SharedPreferencesStatsStorage(
    private val prefs: SharedPreferences,
) : StatsStorage {
    override fun readLong(key: String, fallback: Long): Long = prefs.getLong(key, fallback)

    override fun writeLong(key: String, value: Long) {
        prefs.edit().putLong(key, value).apply()
    }

    override fun readString(key: String): String? = prefs.getString(key, null)

    override fun writeString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    override fun keys(): Set<String> = prefs.all.keys.toSet()
}

class ListeningStatsStore(
    private val storage: StatsStorage,
    private val todayProvider: () -> LocalDate,
) {
    private val _statsFlow = MutableStateFlow(buildSnapshot(todayProvider()))

    val statsFlow: StateFlow<ListeningStatsSnapshot>
        get() {
            if (lastPublishedDay != todayProvider().toEpochDay()) refresh()
            return _statsFlow.asStateFlow()
        }

    @Synchronized
    fun addListeningTime(deltaMs: Long) {
        if (deltaMs <= 0L) return
        val seconds = deltaMs.coerceAtMost(MAX_DELTA_MS) / 1000L
        if (seconds <= 0L) return
        val today = todayProvider()
        val epoch = today.toEpochDay()
        storage.writeLong(dayKey(epoch), readDay(epoch) + seconds)
        prune(today)
        val history = loadHistory()
        storage.writeLong(KEY_BEST_STREAK, maxOf(readBest(), bestRun(history)).toLong())
        publish(today)
    }

    @Synchronized
    fun recordRecentPlay(play: RecentPlay) {
        if (play.trackKey.isBlank() || play.title.isBlank()) return
        val now = System.currentTimeMillis()
        val stamped = play.copy(
            playedAtMs = if (play.playedAtMs > 0L) play.playedAtMs else now,
            title = play.title.trim(),
            artist = play.artist.trim()
        )
        val recent = (listOf(stamped) + loadRecentPlays().filterNot { it.trackKey == stamped.trackKey })
            .take(RECENT_PLAY_LIMIT)
        storage.writeString(
            KEY_RECENT_PLAYS,
            recent.joinToString(RECORD_SEPARATOR) { encodeRecentPlay(it) }
        )
        publish(todayProvider())
    }

    @Synchronized
    fun refresh() {
        publish(todayProvider())
    }

    private var lastPublishedDay: Long = todayProvider().toEpochDay()

    private fun publish(today: LocalDate) {
        lastPublishedDay = today.toEpochDay()
        _statsFlow.value = buildSnapshot(today)
    }

    private fun buildSnapshot(today: LocalDate): ListeningStatsSnapshot {
        val history = loadHistory()
        val todayEpoch = today.toEpochDay()
        val weekStart = today.with(DayOfWeek.MONDAY).toEpochDay()
        val weekSeconds = (weekStart..todayEpoch).sumOf { history[it] ?: 0L }
        val days = (todayEpoch - 6..todayEpoch).map { epoch ->
            val seconds = history[epoch] ?: 0L
            val date = LocalDate.ofEpochDay(epoch)
            DailyActivity(
                dayLabel = DAY_LABELS[date.dayOfWeek.value - 1],
                seconds = seconds,
                isActive = isActiveDay(seconds),
                isToday = epoch == todayEpoch,
            )
        }
        return ListeningStatsSnapshot(
            todaySeconds = history[todayEpoch] ?: 0L,
            weekSeconds = weekSeconds,
            currentStreakDays = currentStreak(history, todayEpoch),
            bestStreakDays = maxOf(readBest(), bestRun(history)),
            last7Days = days,
            recentPlays = loadRecentPlays().filter { it.title.isNotBlank() }.take(RECENT_PLAY_LIMIT),
        )
    }

    private fun currentStreak(history: Map<Long, Long>, todayEpoch: Long): Int {
        var day = if (isActiveDay(history[todayEpoch] ?: 0L)) todayEpoch else todayEpoch - 1L
        var streak = 0
        while (isActiveDay(history[day] ?: 0L)) {
            streak++
            day--
        }
        return streak
    }

    private fun bestRun(history: Map<Long, Long>): Int {
        var best = 0
        var run = 0
        var previous: Long? = null
        for (epoch in history.keys.sorted()) {
            val active = isActiveDay(history[epoch] ?: 0L)
            run = if (active && previous != null && epoch == previous + 1L) run + 1 else if (active) 1 else 0
            if (run > best) best = run
            previous = epoch
        }
        return best
    }

    private fun prune(today: LocalDate) {
        val oldest = today.toEpochDay() - (RETENTION_DAYS - 1)
        storage.keys()
            .filter { it.startsWith(DAY_PREFIX) }
            .forEach { key ->
                val epoch = key.removePrefix(DAY_PREFIX).toLongOrNull() ?: return@forEach
                if (epoch < oldest) storage.remove(key)
            }
    }

    private fun loadHistory(): Map<Long, Long> = storage.keys()
        .asSequence()
        .filter { it.startsWith(DAY_PREFIX) }
        .mapNotNull { key -> key.removePrefix(DAY_PREFIX).toLongOrNull()?.let { it to readDay(it) } }
        .toMap()

    private fun readDay(epoch: Long): Long = storage.readLong(dayKey(epoch), 0L)

    private fun readBest(): Int = storage.readLong(KEY_BEST_STREAK, 0L).toInt()

    private fun loadRecentPlays(): List<RecentPlay> = storage.readString(KEY_RECENT_PLAYS)
        .orEmpty()
        .split(RECORD_SEPARATOR)
        .mapNotNull { decodeRecentPlay(it) }

    private fun isActiveDay(seconds: Long): Boolean = seconds >= ACTIVE_THRESHOLD_SECONDS

    private fun dayKey(epoch: Long): String = DAY_PREFIX + epoch

    companion object {
        const val ACTIVE_THRESHOLD_SECONDS = 60L
        const val MAX_DELTA_MS = 120_000L
        const val RETENTION_DAYS = 30L
        const val RECENT_PLAY_LIMIT = 24

        private const val PREFS_NAME = "listening_stats"
        private const val DAY_PREFIX = "day_"
        private const val KEY_BEST_STREAK = "best_streak"
        private const val KEY_RECENT_PLAYS = "recent_plays"
        private const val RECORD_SEPARATOR = "\n"
        private const val FIELD_SEPARATOR = "|"
        private val DAY_LABELS = arrayOf("M", "T", "W", "T", "F", "S", "S")

        private fun encodeRecentPlay(play: RecentPlay): String = listOf(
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

        private fun decodeRecentPlay(line: String): RecentPlay? {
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

        private fun encodeField(value: String): String = URLEncoder.encode(value, "UTF-8")

        private fun splitFields(line: String): List<String> {
            if (line.isBlank()) return emptyList()
            return line.split(FIELD_SEPARATOR).map { field ->
                runCatching { URLDecoder.decode(field, "UTF-8") }.getOrDefault(field)
            }
        }

        @Volatile
        private var instance: ListeningStatsStore? = null

        fun getInstance(context: Context): ListeningStatsStore = instance ?: synchronized(this) {
            instance ?: ListeningStatsStore(
                SharedPreferencesStatsStorage(
                    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ),
                { LocalDate.now() }
            ).also { instance = it }
        }
    }
}
