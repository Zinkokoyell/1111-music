package com.zerowaste.music.data.vibe

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

enum class VibeBucket { CHILL, SAD, UPBEAT, FOCUS, DEFAULT }
enum class TimeOfDay { MORNING, AFTERNOON, EVENING, LATE_NIGHT }

interface VibeKeyValueStore {
    fun getString(key: String, default: String?): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
}

class SharedPrefsVibeStore(private val prefs: SharedPreferences) : VibeKeyValueStore {
    override fun getString(key: String, default: String?): String? = prefs.getString(key, default)
    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }
}

class VibeCopyManager internal constructor(
    private val store: VibeKeyValueStore,
    private val geminiGenerate: (suspend (String) -> Result<String>)? = null,
    private val otaFetch: (suspend () -> String?)? = null,
    private val timeZone: TimeZone = TimeZone.getDefault(),
    private val contextProvider: VibeContextProvider? = null
) {
    constructor(
        context: Context,
        geminiGenerate: (suspend (String) -> Result<String>)? = null,
        otaFetch: (suspend () -> String?)? = null,
        contextProvider: VibeContextProvider? = VibeContextProvider(context)
    ) : this(
        store = SharedPrefsVibeStore(
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        ),
        geminiGenerate = geminiGenerate,
        otaFetch = otaFetch,
        contextProvider = contextProvider
    )

    suspend fun getNextVibeLine(vibeBucket: VibeBucket, displayName: String?, nowMs: Long): String {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMs }
        val timeOfDay = timeOfDayFor(cal)
        val otaLine = getOtaLine(cal, nowMs)
        if (otaLine.isNotEmpty()) return otaLine
        readCachedLine(vibeBucket, nowMs)?.let { return it }
        if (geminiGenerate != null) {
            val context = loadVibeContext(cal)
            val lines = generateTier3Lines(cal, timeOfDay, vibeBucket, displayName, context)
            if (lines.isNotEmpty()) {
                storeTier3Lines(vibeBucket, nowMs, lines)
                return readCachedLine(vibeBucket, nowMs) ?: lines.first()
            }
        }
        return tier1Line(cal, timeOfDay, vibeBucket, displayName, eventTagFor(cal))
    }

    suspend fun getVibeBatch(vibeBucket: VibeBucket, displayName: String?, nowMs: Long): List<String> {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMs }
        val timeOfDay = timeOfDayFor(cal)
        val otaLine = getOtaLine(cal, nowMs)
        if (otaLine.isNotEmpty()) return listOf(otaLine)
        readCachedBatch(vibeBucket, nowMs)?.let { return it }
        if (geminiGenerate != null) {
            val context = loadVibeContext(cal)
            val lines = generateTier3Lines(cal, timeOfDay, vibeBucket, displayName, context)
            if (lines.isNotEmpty()) {
                storeTier3Lines(vibeBucket, nowMs, lines)
                readCachedBatch(vibeBucket, nowMs)?.let { return it }
                return lines.take(BATCH_SIZE)
            }
        }
        return tier1Batch(cal, timeOfDay, vibeBucket, displayName, eventTagFor(cal))
    }

    suspend fun getOtaOverride(nowMs: Long): String {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMs }
        return getOtaLine(cal, nowMs)
    }

    private fun readCachedLine(bucket: VibeBucket, nowMs: Long): String? {
        if (store.getString(KEY_TIER3_VERSION, null) != PROMPT_VERSION) {
            clearTier3Cache()
            return null
        }
        val cachedBucket = store.getString(KEY_TIER3_BUCKET, null)
        if (cachedBucket != null && cachedBucket != bucket.name) {
            clearTier3Cache()
            return null
        }
        val ts = store.getString(KEY_TIER3_TS, null)?.toLongOrNull() ?: return null
        val age = nowMs - ts
        if (age < 0L || age >= TIER3_TTL_MS) {
            clearTier3Cache()
            return null
        }
        if (cachedBucket != bucket.name) return null
        val lines = parseStoredLines(store.getString(KEY_TIER3_LINES, null))
        if (lines.isEmpty()) return null
        val index = (store.getString(KEY_TIER3_INDEX, null)?.toIntOrNull() ?: 0).mod(lines.size)
        store.putString(KEY_TIER3_INDEX, ((index + 1) % lines.size).toString())
        return lines[index]
    }

    private fun readCachedBatch(bucket: VibeBucket, nowMs: Long): List<String>? {
        if (store.getString(KEY_TIER3_VERSION, null) != PROMPT_VERSION) {
            clearTier3Cache()
            return null
        }
        val cachedBucket = store.getString(KEY_TIER3_BUCKET, null)
        if (cachedBucket != null && cachedBucket != bucket.name) {
            clearTier3Cache()
            return null
        }
        val ts = store.getString(KEY_TIER3_TS, null)?.toLongOrNull() ?: return null
        val age = nowMs - ts
        if (age < 0L || age >= TIER3_TTL_MS) {
            clearTier3Cache()
            return null
        }
        if (cachedBucket != bucket.name) return null
        val lines = parseStoredLines(store.getString(KEY_TIER3_LINES, null))
        if (lines.isEmpty()) return null
        return lines.take(BATCH_SIZE)
    }

    private fun storeTier3Lines(bucket: VibeBucket, nowMs: Long, lines: List<String>) {
        if (lines.isEmpty()) return
        store.putString(KEY_TIER3_LINES, JSONArray(lines).toString())
        store.putString(KEY_TIER3_TS, nowMs.toString())
        store.putString(KEY_TIER3_BUCKET, bucket.name)
        store.putString(KEY_TIER3_INDEX, "0")
        store.putString(KEY_TIER3_VERSION, PROMPT_VERSION)
    }

    fun invalidateCache() {
        clearTier3Cache()
    }

    private fun clearTier3Cache() {
        store.remove(KEY_TIER3_LINES)
        store.remove(KEY_TIER3_TS)
        store.remove(KEY_TIER3_BUCKET)
        store.remove(KEY_TIER3_INDEX)
        store.remove(KEY_TIER3_VERSION)
    }

    private fun parseStoredLines(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length())
                .map { sanitizeVibeLine(array.optString(it, "")) }
                .filter { it.isNotEmpty() }
        } catch (t: Throwable) {
            emptyList()
        }
    }

    private suspend fun loadVibeContext(cal: Calendar): VibeContext {
        val provider = contextProvider ?: return VibeContext()
        return try {
            provider.getContext(localDateOf(cal))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            VibeContext()
        }
    }

    private fun eventTagFor(cal: Calendar): String? =
        contextProvider?.let { provider ->
            try {
                provider.getEventTag(localDateOf(cal))
            } catch (t: Throwable) {
                null
            }
        }

    private fun localDateOf(cal: Calendar): LocalDate =
        LocalDate.of(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))

    private suspend fun generateTier3Lines(
        cal: Calendar,
        timeOfDay: TimeOfDay,
        bucket: VibeBucket,
        displayName: String?,
        context: VibeContext = VibeContext()
    ): List<String> {
        val generator = geminiGenerate ?: return emptyList()
        val result = try {
            generator(buildPrompt(cal, timeOfDay, bucket, displayName, context))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            Result.failure(t)
        }
        val raw = result.getOrNull() ?: return emptyList()
        return raw.lineSequence()
            .map { cleanTier3Line(it) }
            .filter { it.isNotEmpty() }
            .take(BATCH_SIZE)
            .toList()
    }

    private fun cleanTier3Line(raw: String): String {
        val line = sanitizeVibeLine(raw)
        if (line.isEmpty()) return ""
        val lower = line.lowercase(Locale.US)
        if (lower.startsWith("here are") || lower.startsWith("sure") || lower.startsWith("okay") || lower.endsWith(":")) {
            return ""
        }
        return line
    }

    private fun buildPrompt(
        cal: Calendar,
        timeOfDay: TimeOfDay,
        bucket: VibeBucket,
        displayName: String?,
        context: VibeContext = VibeContext()
    ): String {
        val dateContext = String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
        val name = displayName?.let { sanitizeVibeLine(it).ifEmpty { it.filter { c -> c in ' '..'~' }.trim() } }
            .orEmpty()
        val nameClause = if (name.isNotEmpty()) {
            "Use the listener name $name naturally in 2 of the $BATCH_SIZE lines, keeping the name exact."
        } else {
            "No listener name."
        }
        val contextClause = context.promptLine()?.let { " ctx: $it." }.orEmpty()
        return "You are the editorial voice of a minimalist music player with a Nothing / CMF soul. " +
            "Write exactly $BATCH_SIZE micro-lines, one per line. " +
            "Each line: lowercase words, 3 to 6 words, crisp, poetic, industrial-calm, plain ASCII, max 55 characters. " +
            "Use concrete imagery like static, glass, mono light, dot matrix, quiet signal, wire, dust, pulse. " +
            "No greetings, no full sentences, no filler, no cliches like the room for you, no numbering, " +
            "no quotes, no //, no markdown, no emojis, no hashtags. " +
            "Context: ${timeOfDay.name}, mood ${bucket.name}, date $dateContext.$contextClause $nameClause " +
            "Output only the $BATCH_SIZE lines."
    }

    private suspend fun getOtaLine(cal: Calendar, nowMs: Long): String {
        val body = getOtaConfig(nowMs) ?: return ""
        return try {
            val dates = JSONObject(body).optJSONObject("dates") ?: return ""
            val month = cal.get(Calendar.MONTH) + 1
            val day = cal.get(Calendar.DAY_OF_MONTH)
            val fullDate = String.format(Locale.US, "%04d-%02d-%02d", cal.get(Calendar.YEAR), month, day)
            val shortDate = String.format(Locale.US, "%02d-%02d", month, day)
            val raw = dates.optString(fullDate, "").ifBlank { dates.optString(shortDate, "") }
            sanitizeVibeLine(raw)
        } catch (t: Throwable) {
            ""
        }
    }

    private suspend fun getOtaConfig(nowMs: Long): String? {
        val ts = store.getString(KEY_OTA_TS, null)?.toLongOrNull()
        val cached = store.getString(KEY_OTA_BODY, null)
        if (ts != null && cached != null) {
            val age = nowMs - ts
            if (age in 0 until OTA_TTL_MS) return cached.ifEmpty { null }
        }
        val fetcher = otaFetch
        val body = try {
            if (fetcher != null) fetcher() else fetchOtaUrl(OTA_URL)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            null
        }
        store.putString(KEY_OTA_TS, nowMs.toString())
        store.putString(KEY_OTA_BODY, body.orEmpty())
        return body?.takeIf { it.isNotBlank() }
    }

    private suspend fun fetchOtaUrl(url: String): String? = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = HTTP_TIMEOUT_MS
                readTimeout = HTTP_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
            connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun tier1Batch(
        cal: Calendar,
        timeOfDay: TimeOfDay,
        bucket: VibeBucket,
        displayName: String?,
        eventTag: String? = null
    ): List<String> {
        val tails = tier1Tails(timeOfDay, bucket)
        val greeting = TIER1_GREETINGS.getValue(timeOfDay)
        val name = displayName?.let { sanitizeName(it) }.orEmpty()
        val base = if (name.isNotEmpty()) {
            listOf(
                "$greeting $name, ${tails[0]}",
                "$name, ${tails[1 % tails.size]}",
                "$name, ${tails[2 % tails.size]}",
                "quiet signal, $name, ${tails[3 % tails.size]}",
                "$name, ${tails[4 % tails.size]}"
            )
        } else {
            listOf(
                "$greeting, ${tails[0]}",
                tails[1 % tails.size],
                tails[2 % tails.size],
                "noise off, ${tails[3 % tails.size]}",
                "soft focus, ${tails[4 % tails.size]}"
            )
        }
        val eventLines = if (eventTag != null) eventTier1Lines(eventTag, greeting, name) else emptyList()
        val candidates = if (eventLines.isEmpty()) {
            base
        } else {
            eventLines + base.take((BATCH_SIZE - eventLines.size).coerceAtLeast(0))
        }
        return candidates
            .map { sanitizeVibeLine(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(BATCH_SIZE)
    }

    private fun tier1Line(
        cal: Calendar,
        timeOfDay: TimeOfDay,
        bucket: VibeBucket,
        displayName: String?,
        eventTag: String? = null
    ): String {
        val tails = tier1Tails(timeOfDay, bucket)
        val tail = tails[cal.get(Calendar.DAY_OF_YEAR) % tails.size]
        val greeting = TIER1_GREETINGS.getValue(timeOfDay)
        val name = displayName?.let { sanitizeName(it) }.orEmpty()
        if (eventTag != null) {
            val eventLines = eventTier1Lines(eventTag, greeting, name)
            if (eventLines.isNotEmpty()) {
                return eventLines[cal.get(Calendar.DAY_OF_YEAR) % eventLines.size]
            }
        }
        val raw = if (name.isNotEmpty()) "$greeting $name, $tail" else "$greeting, $tail"
        return sanitizeVibeLine(raw).ifEmpty { "$greeting, $tail" }
    }

    private fun eventTier1Lines(eventTag: String, greeting: String, name: String): List<String> {
        val event = sanitizeName(eventTag.removeSuffix(" soon").lowercase(Locale.US))
        if (event.isEmpty()) return emptyList()
        val greetingLine = if (name.isNotEmpty()) "$greeting $name, $event" else "$greeting, $event"
        return listOf("$event glow, soft static", greetingLine)
            .map { sanitizeVibeLine(it) }
            .filter { it.isNotEmpty() }
    }

    companion object {
        const val PREFS_NAME = "vibe_prefs"
        const val OTA_URL = "https://raw.githubusercontent.com/Zinkokoyell/1111-music/main/vibe_config.json"
        const val MAX_LINE_LENGTH = 60
        const val MIN_LINE_LENGTH = 8
        const val BATCH_SIZE = 5
        const val TIER3_TTL_MS = 25 * 60 * 1000L
        const val OTA_TTL_MS = 6 * 60 * 60 * 1000L
        private const val HTTP_TIMEOUT_MS = 4_000
        private const val PROMPT_VERSION = "nothing-cmf-v2"
        private const val KEY_TIER3_LINES = "tier3_lines"
        private const val KEY_TIER3_TS = "tier3_ts"
        private const val KEY_TIER3_BUCKET = "tier3_bucket"
        private const val KEY_TIER3_INDEX = "tier3_index"
        private const val KEY_TIER3_VERSION = "tier3_version"
        private const val KEY_OTA_TS = "ota_ts"
        private const val KEY_OTA_BODY = "ota_body"

        private val TIER1_GREETINGS = mapOf(
            TimeOfDay.MORNING to "Good morning",
            TimeOfDay.AFTERNOON to "Good afternoon",
            TimeOfDay.EVENING to "Good evening",
            TimeOfDay.LATE_NIGHT to "Quiet night"
        )

        private val BUCKET_TAILS = mapOf(
            VibeBucket.CHILL to listOf(
                "soft static, slow pulse",
                "low light, warm dust",
                "quiet signal, steady hum",
                "glass air, soft wire",
                "mono glow, slow drift"
            ),
            VibeBucket.SAD to listOf(
                "soft rain on glass",
                "grey light, gentle static",
                "slow ache, soft signal",
                "quiet dots, pale blue",
                "low hum, still air"
            ),
            VibeBucket.UPBEAT to listOf(
                "bright static, open sky",
                "pulse up, lights on",
                "clean sparks, wide awake",
                "warm glow, fast wire",
                "bright dots, clear air"
            ),
            VibeBucket.FOCUS to listOf(
                "one clean line of thought",
                "mono light, low noise",
                "still mind, steady signal",
                "sharp dots, quiet wire",
                "clear glass, single pulse"
            ),
            VibeBucket.DEFAULT to listOf(
                "soft static, open signal",
                "quiet dots, warm glow",
                "small signal, clear air",
                "mono light, soft wire",
                "low dust, steady pulse"
            )
        )

        private val SAD_KEYWORDS = listOf(
            "sad", "cry", "tear", "heartbreak", "lonely", "miss", "regret", "goodbye",
            "pain", "hurt", "melancholy", "sorrow", "loss", "blue", "broken"
        )
        private val FOCUS_KEYWORDS = listOf(
            "focus", "study", "lofi", "lo-fi", "instrumental", "ambient", "piano",
            "concentration", "deep work", "chillhop", "white noise", "binaural"
        )
        private val UPBEAT_KEYWORDS = listOf(
            "happy", "dance", "party", "club", "joy", "fun", "upbeat", "energetic",
            "hype", "sunshine", "celebrate", "remix", "bounce", "summer", "anthem",
            "disco", "edm", "groove", "alive"
        )
        private val CHILL_KEYWORDS = listOf(
            "chill", "relax", "calm", "sleep", "dream", "soft", "acoustic", "jazz",
            "soul", "slow", "mellow", "peace", "rain", "vibe", "easy", "r&b"
        )

        fun inferVibeBucket(title: String, artist: String, genre: String): VibeBucket {
            val haystack = "$title $artist $genre".lowercase(Locale.US)
            if (SAD_KEYWORDS.any { haystack.contains(it) }) return VibeBucket.SAD
            if (FOCUS_KEYWORDS.any { haystack.contains(it) }) return VibeBucket.FOCUS
            if (UPBEAT_KEYWORDS.any { haystack.contains(it) }) return VibeBucket.UPBEAT
            if (CHILL_KEYWORDS.any { haystack.contains(it) }) return VibeBucket.CHILL
            return VibeBucket.DEFAULT
        }

        fun timeOfDayFor(nowMs: Long, timeZone: TimeZone = TimeZone.getDefault()): TimeOfDay {
            val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMs }
            return timeOfDayFor(cal)
        }

        private fun timeOfDayFor(cal: Calendar): TimeOfDay = when (cal.get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> TimeOfDay.MORNING
            in 12..16 -> TimeOfDay.AFTERNOON
            in 17..21 -> TimeOfDay.EVENING
            else -> TimeOfDay.LATE_NIGHT
        }

        private fun tier1Tails(timeOfDay: TimeOfDay, bucket: VibeBucket): List<String> = BUCKET_TAILS.getValue(bucket)

        fun sanitizeVibeLine(raw: String): String {
            var line = raw.lineSequence().firstOrNull { it.isNotBlank() } ?: ""
            line = line.substringBefore("//")
            line = line.replace(Regex("^[\\s>]*(?:[-*+\u2022]|\\d+[.)])\\s+"), "")
            line = line.replace(Regex("[*#`\"'\u2018\u2019\u201C\u201D]"), "")
            line = line.replace(Regex("[^\\x20-\\x7E]"), "")
            line = line.replace(Regex("\\s+"), " ").trim()
            line = line.replace(Regex("^[\\s>]*(?:[-*+]|\\d+[.)])\\s+"), "").trim()
            if (line.length > MAX_LINE_LENGTH) {
                val cut = line.take(MAX_LINE_LENGTH)
                line = if (line[MAX_LINE_LENGTH] != ' ') cut.substringBeforeLast(' ', cut).trim() else cut.trim()
            }
            return if (line.length < MIN_LINE_LENGTH) "" else line
        }

        private fun sanitizeName(displayName: String): String =
            displayName.replace(Regex("[^\\x20-\\x7E]"), " ")
                .replace(Regex("[*#`\"'//]"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(16)
                .trim()
    }
}
