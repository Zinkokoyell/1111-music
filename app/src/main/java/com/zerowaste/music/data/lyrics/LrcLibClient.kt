package com.zerowaste.music.data.lyrics

import com.zerowaste.music.core.db.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlin.math.abs

class LrcLibClient {
    suspend fun fetch(track: TrackEntity): LyricsResult? = withContext(Dispatchers.IO) {
        fetchOnIo(track)
    }

    private fun fetchOnIo(track: TrackEntity): LyricsResult? {
        val title = cleanMetadata(track.title)
        val artist = cleanMetadata(track.artist)
        if (title.isBlank() || artist.isBlank()) return null

        val query = "track_name=${encode(title)}&artist_name=${encode(artist)}"
        val durationSeconds = (track.durationMs / 1_000L).coerceAtLeast(0L)
        val response = request("$API_BASE/get?$query&duration=$durationSeconds") ?: return null

        return when {
            response.statusCode == HttpURLConnection.HTTP_NOT_FOUND ->
                search(query, durationSeconds)
            response.statusCode in 200..299 -> try {
                parseLyrics(JSONObject(response.body)) ?: LyricsResult.NotFound
            } catch (_: JSONException) {
                null
            }
            else -> null
        }
    }

    private fun search(query: String, durationSeconds: Long): LyricsResult? {
        val response = request("$API_BASE/search?$query") ?: return null
        if (response.statusCode == HttpURLConnection.HTTP_NOT_FOUND) return LyricsResult.NotFound
        if (response.statusCode !in 200..299) return null

        return try {
            val candidates = JSONArray(response.body)
                .let { array -> (0 until array.length()).mapNotNull(array::optJSONObject) }
                .mapNotNull { candidate ->
                    val result = parseLyrics(candidate) ?: return@mapNotNull null
                    val candidateDuration = candidate.optDouble("duration", Double.NaN)
                    val difference = if (candidateDuration.isNaN()) {
                        null
                    } else {
                        abs(candidateDuration - durationSeconds.toDouble())
                    }
                    Candidate(result, result is LyricsResult.Synced, difference)
                }

            val preferred = candidates.filter(Candidate::synced).ifEmpty {
                candidates.filterNot(Candidate::synced)
            }
            if (preferred.isEmpty()) {
                LyricsResult.NotFound
            } else {
                val closeMatches = preferred.filter { candidate ->
                    candidate.durationDifferenceSeconds?.let { it <= DURATION_TOLERANCE_SECONDS } == true
                }
                (closeMatches.ifEmpty { preferred })
                    .minByOrNull { it.durationDifferenceSeconds ?: Double.MAX_VALUE }
                    ?.result
            }
        } catch (_: JSONException) {
            null
        }
    }

    private fun parseLyrics(json: JSONObject): LyricsResult? {
        val syncedLyrics = json.optString("syncedLyrics", "").trim()
        if (syncedLyrics.isNotBlank()) {
            val lines = LrcParser.parse(syncedLyrics)
            if (lines.isNotEmpty()) return LyricsResult.Synced(lines)
        }
        val plainLyrics = json.optString("plainLyrics", "").trim()
        return plainLyrics.takeIf(String::isNotBlank)?.let(LyricsResult::Plain)
    }

    private fun request(url: String): HttpResponse? {
        var connection: HttpURLConnection? = null
        return try {
            connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("User-Agent", USER_AGENT)
            val statusCode = connection.responseCode
            val stream = if (statusCode in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val body = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            HttpResponse(statusCode, body)
        } catch (_: IOException) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun cleanMetadata(value: String): String =
        value
            .replace(
                Regex("""\((?:official\b|mono\b|remastered\b|feat\.?(?=\s|$))[^)]*\)""", RegexOption.IGNORE_CASE),
                " "
            )
            .replace(
                Regex("""\[(?:lyrics\b|official\b)[^]]*]""", RegexOption.IGNORE_CASE),
                " "
            )
            .replace(Regex("""\s+-\s+Topic$""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private data class HttpResponse(
        val statusCode: Int,
        val body: String
    )

    private data class Candidate(
        val result: LyricsResult,
        val synced: Boolean,
        val durationDifferenceSeconds: Double?
    )

    private companion object {
        const val API_BASE = "https://lrclib.net/api"
        const val USER_AGENT = "ZeroWasteMusic/1.0 (Android)"
        const val CONNECT_TIMEOUT_MS = 6_000
        const val READ_TIMEOUT_MS = 8_000
        const val DURATION_TOLERANCE_SECONDS = 5.0
    }
}
