package com.zerowaste.music.data.radio

import android.content.Context
import android.content.SharedPreferences
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject

data class RadioStation(
    val id: String,
    val name: String,
    val streamUrl: String,
    val tags: String,
    val faviconUrl: String?,
    val bitrate: Int,
    val isHls: Boolean
)

internal interface RadioStationCache {
    data class Entry(val stations: List<RadioStation>, val fetchedAtMs: Long)
    fun read(): Entry?
    fun write(stations: List<RadioStation>, fetchedAtMs: Long)
}

private class SharedPrefsRadioCache(private val prefs: SharedPreferences) : RadioStationCache {
    override fun read(): RadioStationCache.Entry? {
        val json = prefs.getString(KEY_STATIONS, null) ?: return null
        val fetchedAt = prefs.getLong(KEY_FETCHED_AT, 0L)
        val stations = runCatching { MyanmarRadioRepository.decodeStations(json) }.getOrNull() ?: return null
        return RadioStationCache.Entry(stations, fetchedAt)
    }

    override fun write(stations: List<RadioStation>, fetchedAtMs: Long) {
        prefs.edit()
            .putString(KEY_STATIONS, MyanmarRadioRepository.encodeStations(stations))
            .putLong(KEY_FETCHED_AT, fetchedAtMs)
            .apply()
    }

    private companion object {
        const val KEY_STATIONS = "stations_json"
        const val KEY_FETCHED_AT = "fetched_at"
    }
}

class MyanmarRadioRepository internal constructor(
    private val cache: RadioStationCache?,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val httpGet: (String) -> String? = ::defaultHttpGet
) {
    fun getStations(forceRefresh: Boolean = false): Result<List<RadioStation>> {
        val now = nowMs()
        val cached = cache?.read()
        if (!forceRefresh && cached != null && now - cached.fetchedAtMs in 0 until CACHE_TTL_MS) {
            return Result.success(cached.stations)
        }
        val radioBrowserJson = runCatching { httpGet(RADIO_BROWSER_URL) }.getOrNull()
            ?: runCatching { httpGet(RADIO_BROWSER_FALLBACK_URL) }.getOrNull()
        val otaJson = runCatching { httpGet(OTA_URL) }.getOrNull()
        if (radioBrowserJson == null && otaJson == null) {
            return cached?.let { Result.success(it.stations) }
                ?: Result.failure(IOException("Unable to load radio stations"))
        }
        val merged = mergeStations(
            parseOtaStations(otaJson),
            parseRadioBrowser(radioBrowserJson.orEmpty())
        )
        if (merged.isNotEmpty()) {
            cache?.write(merged, now)
            return Result.success(merged)
        }
        return cached?.let { Result.success(it.stations) }
            ?: Result.failure(IOException("No radio stations available"))
    }

    companion object {
        const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L
        const val RADIO_BROWSER_URL =
            "https://de1.api.radio-browser.info/json/stations/bycountrycodeexact/MM?hidebroken=true&order=votes&reverse=true&limit=20"
        const val RADIO_BROWSER_FALLBACK_URL =
            "https://all.api.radio-browser.info/json/stations/bycountrycodeexact/MM?hidebroken=true&order=votes&reverse=true&limit=20"
        const val OTA_URL =
            "https://raw.githubusercontent.com/Zinkokoyell/1111-music/main/radio_stations.json"
        const val USER_AGENT = "ZeroWasteMusic/1.0"
        private const val PREFS_NAME = "myanmar_radio_cache"
        private val instances = ConcurrentHashMap<String, MyanmarRadioRepository>()

        fun getInstance(context: Context): MyanmarRadioRepository {
            val appContext = context.applicationContext
            return instances.getOrPut(appContext.packageName) {
                val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                MyanmarRadioRepository(SharedPrefsRadioCache(prefs))
            }
        }

        internal fun parseRadioBrowser(json: String): List<RadioStation> {
            val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
            val stations = ArrayList<RadioStation>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                val streamUrl = firstNonBlank(
                    obj.optString("url_resolved"),
                    obj.optString("url")
                )
                if (name.isEmpty() || streamUrl.isEmpty()) continue
                val favicon = obj.optString("favicon").trim().takeIf { it.isNotEmpty() && it != "null" }
                val bitrate = obj.optString("bitrate").toIntOrNull() ?: obj.optInt("bitrate", 0)
                stations += RadioStation(
                    id = obj.optString("stationuuid").trim().ifBlank { stableId(name, streamUrl) },
                    name = name,
                    streamUrl = streamUrl,
                    tags = obj.optString("tags").trim(),
                    faviconUrl = favicon,
                    bitrate = bitrate,
                    isHls = isHlsUrl(streamUrl) ||
                        obj.optString("codec").equals("HLS", ignoreCase = true) ||
                        obj.optInt("hls", 0) == 1
                )
            }
            return dedupe(stations)
        }

        internal fun parseOtaStations(json: String?): List<RadioStation> {
            if (json.isNullOrBlank()) return emptyList()
            val array = runCatching {
                if (json.trimStart().startsWith("[")) {
                    JSONArray(json)
                } else {
                    val root = JSONObject(json)
                    root.optJSONArray("stations")
                        ?: root.optJSONArray("radios")
                        ?: root.optJSONArray("data")
                        ?: JSONArray()
                }
            }.getOrNull() ?: return emptyList()
            val stations = ArrayList<RadioStation>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val name = firstNonBlank(obj.optString("name"), obj.optString("title"))
                val streamUrl = firstNonBlank(
                    obj.optString("streamUrl"),
                    obj.optString("stream_url"),
                    obj.optString("url_resolved"),
                    obj.optString("url")
                )
                if (name.isEmpty() || streamUrl.isEmpty()) continue
                val favicon = firstNonBlank(
                    obj.optString("favicon"),
                    obj.optString("faviconUrl"),
                    obj.optString("logo")
                ).ifEmpty { null }
                val bitrate = obj.optString("bitrate").toIntOrNull() ?: obj.optInt("bitrate", 0)
                stations += RadioStation(
                    id = firstNonBlank(obj.optString("id"), obj.optString("stationuuid"))
                        .ifEmpty { stableId(name, streamUrl) },
                    name = name,
                    streamUrl = streamUrl,
                    tags = textOrJoinedArray(obj, "tags"),
                    faviconUrl = favicon,
                    bitrate = bitrate,
                    isHls = obj.optBoolean("isHls", false) ||
                        obj.optInt("hls", 0) == 1 ||
                        isHlsUrl(streamUrl)
                )
            }
            return dedupe(stations)
        }

        internal fun mergeStations(
            primary: List<RadioStation>,
            secondary: List<RadioStation>
        ): List<RadioStation> = dedupe(primary + secondary)

        internal fun decodeStations(json: String): List<RadioStation> {
            val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
            val stations = ArrayList<RadioStation>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                val streamUrl = obj.optString("streamUrl").trim()
                if (name.isEmpty() || streamUrl.isEmpty()) continue
                stations += RadioStation(
                    id = obj.optString("id").trim().ifBlank { stableId(name, streamUrl) },
                    name = name,
                    streamUrl = streamUrl,
                    tags = obj.optString("tags").trim(),
                    faviconUrl = if (obj.isNull("faviconUrl")) null else obj.optString("faviconUrl").ifBlank { null },
                    bitrate = obj.optInt("bitrate", 0),
                    isHls = obj.optBoolean("isHls", isHlsUrl(streamUrl))
                )
            }
            return dedupe(stations)
        }

        internal fun encodeStations(stations: List<RadioStation>): String {
            val array = JSONArray()
            for (station in stations) {
                array.put(
                    JSONObject()
                        .put("id", station.id)
                        .put("name", station.name)
                        .put("streamUrl", station.streamUrl)
                        .put("tags", station.tags)
                        .put("faviconUrl", station.faviconUrl ?: JSONObject.NULL)
                        .put("bitrate", station.bitrate)
                        .put("isHls", station.isHls)
                )
            }
            return array.toString()
        }

        private fun dedupe(stations: List<RadioStation>): List<RadioStation> {
            val seenNames = HashSet<String>()
            val seenUrls = HashSet<String>()
            val result = ArrayList<RadioStation>(stations.size)
            for (station in stations) {
                val nameKey = station.name.trim().lowercase(Locale.ROOT)
                val urlKey = normalizeUrl(station.streamUrl)
                if (nameKey.isEmpty() || urlKey.isEmpty()) continue
                if (nameKey in seenNames || urlKey in seenUrls) continue
                seenNames += nameKey
                seenUrls += urlKey
                result += station
            }
            return result
        }

        private fun normalizeUrl(url: String): String =
            url.trim().lowercase(Locale.ROOT).trimEnd('/')

        private fun isHlsUrl(url: String): Boolean =
            url.substringBefore('?').lowercase(Locale.ROOT).endsWith(".m3u8") ||
                url.lowercase(Locale.ROOT).contains(".m3u8")

        private fun firstNonBlank(vararg values: String): String =
            values.firstOrNull { it.trim().isNotEmpty() && it.trim() != "null" }?.trim().orEmpty()

        private fun textOrJoinedArray(obj: JSONObject, key: String): String {
            val raw = obj.opt(key) ?: return ""
            return when (raw) {
                is JSONArray -> (0 until raw.length()).mapNotNull { raw.optString(it).takeIf(String::isNotBlank) }
                    .joinToString(",")
                JSONObject.NULL -> ""
                else -> raw.toString().trim()
            }
        }

        private fun stableId(name: String, url: String): String =
            Integer.toHexString((name.trim().lowercase(Locale.ROOT) + "|" + normalizeUrl(url)).hashCode())
    }
}

private fun defaultHttpGet(url: String): String? {
    var connection: HttpURLConnection? = null
    return try {
        connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", MyanmarRadioRepository.USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        if (connection.responseCode !in 200..299) return null
        connection.inputStream.bufferedReader().use { it.readText() }
    } catch (_: Exception) {
        null
    } finally {
        connection?.disconnect()
    }
}
