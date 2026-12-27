package com.zerowaste.music.data.charts

import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

enum class Storefront(val code: String) {
    MYANMAR("mm"),
    GLOBAL_US("us"),
    KPOP("kr"),
    UK("gb"),
    JAPAN("jp"),

    // Apple's public RSS/marketing feeds do not publish a worldwide storefront; this entry
    // attempts the global path with its own cache key ("global.json") and fails gracefully
    // (callers hide the tile) when the feed is unavailable or empty.
    GLOBAL_VIRAL("global"),
}

data class ChartTrack(
    val rank: Int,
    val title: String,
    val artist: String,
    val artworkUrl: String,
    val previewSearchQuery: String,
    val genre: String? = null,
)

data class ChartResult(
    val tracks: List<ChartTrack>,
    val fetchedAtMs: Long,
)

class AppleMusicChartsClient(
    private val cacheDir: File,
    private val fetch: (String) -> String = ::defaultFetch,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val memory = ConcurrentHashMap<Storefront, ChartResult>()

    suspend fun fetchTopSongs(
        storefront: Storefront,
        forceRefresh: Boolean = false,
    ): Result<ChartResult> = withContext(dispatcher) {
        val now = nowMs()
        if (!forceRefresh) {
            memory[storefront]?.takeIf { isFresh(it, now) }?.let {
                return@withContext Result.success(it)
            }
            readDisk(storefront)?.takeIf { isFresh(it, now) }?.let {
                memory[storefront] = it
                return@withContext Result.success(it)
            }
        }
        val network = runCatching {
            val primary = runCatching {
                parseAppleRssV2(fetch(primaryUrl(storefront)))
            }.getOrNull().orEmpty()
            if (primary.isNotEmpty()) primary
            else parseItunesRss(fetch(fallbackUrl(storefront)))
        }
        val fresh = network.getOrNull()?.takeIf { it.isNotEmpty() }
        if (fresh != null) {
            val entry = ChartResult(fresh, now)
            memory[storefront] = entry
            writeDisk(storefront, entry)
            return@withContext Result.success(entry)
        }
        val stale = memory[storefront] ?: readDisk(storefront)
        if (stale != null && stale.tracks.isNotEmpty()) {
            memory[storefront] = stale
            return@withContext Result.success(stale)
        }
        Result.failure(
            network.exceptionOrNull() ?: IllegalStateException("No chart data for ${storefront.code}")
        )
    }

    private fun isFresh(entry: ChartResult, now: Long): Boolean {
        val age = now - entry.fetchedAtMs
        return age in 0 until TTL_MS
    }

    private fun readDisk(storefront: Storefront): ChartResult? = runCatching {
        val file = cacheFile(storefront)
        if (!file.exists()) return@runCatching null
        val root = JSONObject(file.readText())
        val fetchedAt = root.optLong("fetchedAtMs", -1L)
        val array = root.optJSONArray("tracks") ?: return@runCatching null
        val tracks = buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val title = item.optString("title")
                val artist = item.optString("artist")
                if (title.isBlank()) continue
                add(
                    ChartTrack(
                        rank = item.optInt("rank", size + 1),
                        title = title,
                        artist = artist,
                        artworkUrl = item.optString("artworkUrl"),
                        previewSearchQuery = item.optString("previewSearchQuery")
                            .ifBlank { "$artist - $title" },
                        genre = item.optString("genre").trim().ifBlank { null },
                    )
                )
            }
        }
        if (tracks.isEmpty()) null else ChartResult(tracks, fetchedAt)
    }.getOrNull()

    private fun writeDisk(storefront: Storefront, entry: ChartResult) {
        runCatching {
            cacheDir.mkdirs()
            val array = JSONArray()
            entry.tracks.forEach { track ->
                array.put(
                    JSONObject()
                        .put("rank", track.rank)
                        .put("title", track.title)
                        .put("artist", track.artist)
                        .put("artworkUrl", track.artworkUrl)
                        .put("previewSearchQuery", track.previewSearchQuery)
                        .apply {
                            if (!track.genre.isNullOrBlank()) put("genre", track.genre)
                        }
                )
            }
            val root = JSONObject()
                .put("fetchedAtMs", entry.fetchedAtMs)
                .put("tracks", array)
            cacheFile(storefront).writeText(root.toString())
        }
    }

    private fun cacheFile(storefront: Storefront): File = File(cacheDir, "${storefront.code}.json")

    companion object {
        const val TTL_MS = 30L * 60L * 1000L
        private const val CONNECT_TIMEOUT_MS = 6_000
        private const val READ_TIMEOUT_MS = 8_000
        private const val USER_AGENT = "ZeroWasteMusicPlayer/1.0 (Android; Apple Music charts)"

        @Volatile
        private var instance: AppleMusicChartsClient? = null

        fun getInstance(context: Context): AppleMusicChartsClient = instance ?: synchronized(this) {
            instance ?: AppleMusicChartsClient(
                File(context.applicationContext.filesDir, "charts")
            ).also { instance = it }
        }

        fun primaryUrl(storefront: Storefront): String =
            "https://rss.marketingtools.apple.com/api/v2/${storefront.code}/music/most-played/25/songs.json"

        fun fallbackUrl(storefront: Storefront): String =
            "https://itunes.apple.com/${storefront.code}/rss/topsongs/limit=25/json"

        fun parseAppleRssV2(json: String): List<ChartTrack> {
            val results = JSONObject(json).optJSONObject("feed")?.optJSONArray("results")
                ?: return emptyList()
            val tracks = ArrayList<ChartTrack>()
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val title = item.optString("name").trim()
                if (title.isEmpty()) continue
                val artist = item.optString("artistName").trim()
                val artwork = upgradeArtworkUrl(item.optString("artworkUrl100"), LIST_ARTWORK_SIZE)
                val genre = item.optJSONArray("genres")
                    ?.optJSONObject(0)
                    ?.optString("name")
                    ?.trim()
                    ?.ifBlank { null }
                tracks.add(
                    ChartTrack(
                        rank = i + 1,
                        title = title,
                        artist = artist,
                        artworkUrl = artwork,
                        previewSearchQuery = "$artist - $title",
                        genre = genre,
                    )
                )
            }
            return tracks
        }

        fun parseItunesRss(json: String): List<ChartTrack> {
            val feed = JSONObject(json).optJSONObject("feed") ?: return emptyList()
            val entries = when {
                feed.optJSONArray("entry") != null -> feed.optJSONArray("entry")!!
                feed.optJSONObject("entry") != null -> JSONArray().put(feed.optJSONObject("entry"))
                else -> return emptyList()
            }
            val tracks = ArrayList<ChartTrack>()
            for (i in 0 until entries.length()) {
                val entry = entries.optJSONObject(i) ?: continue
                val title = entry.optJSONObject("im:name")?.optString("label").orEmpty().trim()
                if (title.isEmpty()) continue
                val artist = entry.optJSONObject("im:artist")?.optString("label").orEmpty().trim()
                val images = entry.optJSONArray("im:image")
                val bestImage = if (images != null && images.length() > 0) {
                    (0 until images.length())
                        .mapNotNull { images.optJSONObject(it) }
                        .maxByOrNull { it.optJSONObject("attributes")?.optInt("height", 0) ?: 0 }
                        ?.optString("label")
                        .orEmpty()
                } else ""
                val artwork = upgradeArtworkUrl(bestImage, LIST_ARTWORK_SIZE)
                val rank = entry.optJSONObject("im:rank")?.optString("label")?.trim()?.toIntOrNull()
                    ?: (i + 1)
                val genre = entry.optJSONObject("category")
                    ?.optJSONObject("attributes")
                    ?.optString("label")
                    ?.trim()
                    ?.ifBlank { null }
                tracks.add(
                    ChartTrack(
                        rank = rank,
                        title = title,
                        artist = artist,
                        artworkUrl = artwork,
                        previewSearchQuery = "$artist - $title",
                        genre = genre,
                    )
                )
            }
            return tracks
        }

        fun upgradeArtworkUrl(url: String, size: String = LIST_ARTWORK_SIZE): String {
            val trimmed = url.trim()
            if (trimmed.isEmpty()) return ""
            return ARTWORK_SIZE_REGEX.replace(trimmed, size)
        }

        private const val LIST_ARTWORK_SIZE = "300x300bb"
        private const val PLAYBACK_ARTWORK_SIZE = "600x600bb"
        private val ARTWORK_SIZE_REGEX =
            Regex("""\d+x\d+(?:bb|bf|cc|sr)?(?=\.(?:jpe?g|png|webp)(?:$|\?))""", RegexOption.IGNORE_CASE)

        fun playbackArtworkUrl(url: String): String = upgradeArtworkUrl(url, PLAYBACK_ARTWORK_SIZE)

        private fun defaultFetch(url: String): String {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
                instanceFollowRedirects = true
            }
            try {
                val code = connection.responseCode
                if (code !in 200..299) throw IllegalStateException("HTTP $code for $url")
                return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }
    }
}
