package com.zerowaste.music.domain.enrichment

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.util.Locale

data class EnrichedTrackMeta(
    val trackName: String,
    val artist: String,
    val album: String,
    val coverUrl: String
)

class OnlineArtworkEnricher(
    private val fetch: ((String) -> String?)? = null,
    private val maxCacheEntries: Int = 64
) {
    private val fetcher: (String) -> String? = fetch ?: { url -> defaultFetch(url) }

    private val cache = object : LinkedHashMap<String, EnrichedTrackMeta?>(maxCacheEntries + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, EnrichedTrackMeta?>?): Boolean =
            size > maxCacheEntries
    }

    suspend fun enrich(
        videoId: String,
        cleanedTitle: String,
        cleanedArtist: String
    ): Result<EnrichedTrackMeta?> = withContext(Dispatchers.IO) {
        runCatching { enrichBlocking(videoId, cleanedTitle, cleanedArtist) }
    }

    internal fun enrichBlocking(videoId: String, cleanedTitle: String, cleanedArtist: String): EnrichedTrackMeta? {
        val key = videoId.ifBlank { "${normalize(cleanedArtist)}|${normalize(cleanedTitle)}" }
        synchronized(cache) {
            if (cache.containsKey(key)) return cache[key]
        }

        val title = cleanedTitle.trim()
        val artist = cleanedArtist.trim()
        val meta = if (title.isEmpty()) {
            null
        } else {
            val term = if (artist.isNotEmpty()) "$artist $title" else title
            val url = "$SEARCH_BASE?term=${encode(term)}&entity=song&limit=3"
            val body = runCatching { fetcher(url) }.getOrNull()
            body?.let { parseResponse(it, title, artist) }
        }

        synchronized(cache) { cache[key] = meta }
        return meta
    }

    internal fun parseResponse(body: String, cleanedTitle: String, cleanedArtist: String): EnrichedTrackMeta? {
        val results = try {
            JSONObject(body).optJSONArray("results")
        } catch (_: Exception) {
            null
        } ?: return null

        for (index in 0 until results.length()) {
            val item = results.optJSONObject(index) ?: continue
            val trackName = item.optString("trackName", "").trim()
            val artistName = item.optString("artistName", "").trim()
            val album = item.optString("collectionName", "").trim()
            val artwork = item.optString("artworkUrl100", "").trim()
            if (trackName.isEmpty() || artistName.isEmpty() || artwork.isEmpty()) continue
            if (!titleMatches(trackName, cleanedTitle)) continue
            if (!artistMatches(artistName, cleanedArtist)) continue
            return EnrichedTrackMeta(
                trackName = trackName,
                artist = artistName,
                album = album,
                coverUrl = upgradeArtworkUrl(artwork)
            )
        }
        return null
    }

    internal fun upgradeArtworkUrl(url: String): String =
        url.replace(ARTWORK_SIZE, "600x600bb")

    private fun titleMatches(candidate: String, cleanedTitle: String): Boolean {
        val a = normalize(candidate)
        val b = normalize(cleanedTitle)
        if (a.isEmpty() || b.isEmpty()) return false
        return a == b || hasTokenPrefix(a, b) || hasTokenPrefix(b, a)
    }

    private fun artistMatches(candidate: String, cleanedArtist: String): Boolean {
        if (isGenericArtist(cleanedArtist)) return true
        val a = normalize(candidate)
        val b = normalize(cleanedArtist)
        if (a.isEmpty() || b.isEmpty()) return false
        return a == b || hasTokenPrefix(a, b) || hasTokenPrefix(b, a)
    }

    private fun isGenericArtist(artist: String): Boolean {
        val normalized = normalize(artist)
        if (normalized.isEmpty()) return true
        if (normalized in GENERIC_ARTISTS) return true
        return GENERIC_ARTISTS.any { generic -> normalized == generic || normalized.endsWith(" $generic") }
    }

    private fun hasTokenPrefix(longer: String, shorter: String): Boolean =
        longer.length > shorter.length && longer.startsWith(shorter) && longer[shorter.length] == ' '

    private fun normalize(value: String): String {
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
        val stripped = decomposed.replace(COMBINING_MARKS, "")
        return stripped.lowercase(Locale.ROOT)
            .replace(NON_ALNUM, " ")
            .trim()
            .replace(MULTI_SPACE, " ")
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    companion object {
        private const val SEARCH_BASE = "https://itunes.apple.com/search"
        private const val CONNECT_TIMEOUT_MS = 6_000
        private const val READ_TIMEOUT_MS = 6_000

        private val ARTWORK_SIZE = Regex("""\d+x\d+bb""")
        private val COMBINING_MARKS = Regex("""\p{M}+""")
        private val NON_ALNUM = Regex("""[^\p{L}\p{N}]+""")
        private val MULTI_SPACE = Regex("""\s+""")

        private val GENERIC_ARTISTS = setOf(
            "youtube",
            "youtube music",
            "topic",
            "vevo",
            "unknown",
            "unknown artist",
            "various artists",
            "na",
            "n a",
            "music",
            "official",
            "records",
            "entertainment",
            "label",
            "labels",
            "lyrics",
            "audio"
        )

        private fun defaultFetch(url: String): String? {
            var connection: HttpURLConnection? = null
            return try {
                connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "ZeroWasteMusic/1.0 (Android)")
                }
                if (connection.responseCode !in 200..299) return null
                connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            } catch (_: IOException) {
                null
            } finally {
                connection?.disconnect()
            }
        }
    }
}
