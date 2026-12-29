package com.zerowaste.music.data.vibe

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.MonthDay
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

data class VibeContext(
    val weatherTag: String? = null,
    val eventTag: String? = null
) {
    fun promptLine(): String? = listOfNotNull(weatherTag, eventTag)
        .filter { it.isNotBlank() }
        .takeIf { it.isNotEmpty() }
        ?.joinToString(", ")
}

class VibeContextProvider internal constructor(
    private val store: VibeKeyValueStore,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val getJson: suspend (String) -> String? = { url -> fetchUrl(url) }
) {
    constructor(context: Context) : this(
        store = SharedPrefsVibeStore(
            context.applicationContext.getSharedPreferences(VibeCopyManager.PREFS_NAME, Context.MODE_PRIVATE)
        )
    )

    suspend fun getContext(now: LocalDate): VibeContext = VibeContext(
        weatherTag = weatherTag(),
        eventTag = eventTagFor(now)
    )

    fun getEventTag(now: LocalDate): String? = eventTagFor(now)

    private suspend fun weatherTag(): String? {
        val current = nowMs()
        val ts = store.getString(KEY_WEATHER_TS, null)?.toLongOrNull()
        val cached = store.getString(KEY_WEATHER_TAG, null)
        if (ts != null && cached != null) {
            val age = current - ts
            val ttl = if (cached.isNotEmpty()) WEATHER_TTL_MS else WEATHER_FAIL_TTL_MS
            if (age in 0 until ttl) return cached.ifEmpty { null }
        }
        val fresh = fetchWeatherTag()
        store.putString(KEY_WEATHER_TS, current.toString())
        store.putString(KEY_WEATHER_TAG, fresh.orEmpty())
        return fresh
    }

    private suspend fun fetchWeatherTag(): String? {
        return try {
            val geoBody = getJson(GEO_URL) ?: return null
            val geo = JSONObject(geoBody)
            val lat = geo.optDouble("latitude", Double.NaN)
            val lon = geo.optDouble("longitude", Double.NaN)
            if (lat.isNaN() || lon.isNaN()) return null
            val weatherUrl = String.format(
                Locale.US,
                "%s?latitude=%.3f&longitude=%.3f&current=temperature_2m,weather_code",
                WEATHER_URL, lat, lon
            )
            val weatherBody = getJson(weatherUrl) ?: return null
            val current = JSONObject(weatherBody).optJSONObject("current") ?: return null
            val temp = current.optDouble("temperature_2m", Double.NaN)
            val code = current.optInt("weather_code", -1)
            if (temp.isNaN() || code < 0) return null
            weatherTagFor(code, temp)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            null
        }
    }

    companion object {
        const val GEO_URL = "https://get.geojs.io/v1/ip/geo.json"
        const val WEATHER_URL = "https://api.open-meteo.com/v1/forecast"
        const val WEATHER_TTL_MS = 6 * 60 * 60 * 1000L
        const val WEATHER_FAIL_TTL_MS = 15 * 60 * 1000L
        private const val HTTP_TIMEOUT_MS = 2_500
        private const val KEY_WEATHER_TS = "weather_ts"
        private const val KEY_WEATHER_TAG = "weather_tag"

        private val FIXED_EVENTS = listOf(
            MonthDay.of(1, 1) to "New Year's Day",
            MonthDay.of(12, 31) to "New Year's Eve",
            MonthDay.of(2, 14) to "Valentine's Day",
            MonthDay.of(10, 31) to "Halloween",
            MonthDay.of(12, 24) to "Christmas Eve",
            MonthDay.of(12, 25) to "Christmas Day"
        )

        fun eventTagFor(date: LocalDate): String? {
            val today = MonthDay.from(date)
            FIXED_EVENTS.firstOrNull { it.first == today }?.let { return it.second }
            val upcoming = FIXED_EVENTS.mapNotNull { (monthDay, name) ->
                val year = if (monthDay.isBefore(today)) date.year + 1 else date.year
                val delta = ChronoUnit.DAYS.between(date, monthDay.atYear(year))
                if (delta in 1..2) delta.toInt() to name else null
            }.minByOrNull { it.first }
            return upcoming?.let { "${it.second} soon" }
        }

        fun weatherTagFor(weatherCode: Int, tempC: Double): String {
            val label = when (weatherCode) {
                0, 1 -> "clear"
                2, 3 -> "cloudy"
                45, 48 -> "foggy"
                51, 53, 55, 56, 57 -> "drizzle"
                61, 63, 65, 66, 67, 80, 81, 82 -> "rainy"
                71, 73, 75, 77, 85, 86 -> "snowy"
                95, 96, 99 -> "stormy"
                else -> "cloudy"
            }
            return "$label ${tempC.roundToInt()}C"
        }

        private suspend fun fetchUrl(url: String): String? = withContext(Dispatchers.IO) {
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
    }
}
