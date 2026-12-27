package com.zerowaste.music.data.online

import android.content.Context
import android.util.Log
import com.zerowaste.music.domain.tier3.ApiKeyStore
import com.zerowaste.music.domain.tier3.GeminiTier3Client
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection

class OnlineRadioCurator(
    private val isGeminiReady: () -> Boolean,
    private val generateGeminiText: suspend (prompt: String) -> String?,
    private val searchTrack: suspend (query: String) -> OnlineTrack?,
    private val searchTracks: suspend (query: String) -> List<OnlineTrack>,
    private val fetchRelated: suspend (pageUrl: String) -> List<OnlineTrack>,
    private val maxTracks: Int = DEFAULT_MAX_TRACKS,
    private val maxConcurrency: Int = DEFAULT_MAX_CONCURRENCY,
    private val minGeminiTracksBeforeFallback: Int = MIN_GEMINI_TRACKS
) {
    suspend fun curate(
        seed: OnlineTrack,
        recentHistory: List<OnlineTrack> = emptyList()
    ): List<OnlineTrack> {
        val seenKeys = HashSet<String>()
        val seenUrls = HashSet<String>()
        addExclusion(seed, seenKeys, seenUrls)
        recentHistory.takeLast(MAX_HISTORY_WINDOW).forEach { addExclusion(it, seenKeys, seenUrls) }

        val results = ArrayList<OnlineTrack>(maxTracks)
        var geminiCount = 0
        var relatedCount = 0
        var searchCount = 0

        if (isGeminiReady()) {
            val geminiCandidates = fetchGeminiCandidates(seed, recentHistory)
            if (geminiCandidates.isNotEmpty()) {
                val resolved = resolveCandidates(geminiCandidates)
                val before = results.size
                appendUnique(resolved, seenKeys, seenUrls, results)
                geminiCount = results.size - before
                logWarn("source=gemini candidates=${geminiCandidates.size} resolved=${resolved.size} added=$geminiCount")
            } else {
                logWarn("source=gemini returned 0 candidates seed=${seed.artist} - ${seed.title}")
            }
        } else {
            logWarn("source=gemini skipped (tier3 not configured)")
        }

        if (results.size < maxTracks) {
            if (seed.url.isNotBlank()) {
                val related = try {
                    fetchRelated(seed.url)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logError("source=related failed url=${seed.url.take(60)}: ${e.javaClass.simpleName}: ${e.message}", e)
                    emptyList()
                }
                val before = results.size
                appendUnique(related, seenKeys, seenUrls, results)
                relatedCount = results.size - before
                logWarn("source=related fetched=${related.size} added=$relatedCount total=${results.size}")
            }

            if (results.size < maxTracks) {
                for (query in buildFallbackSearchQueries(seed)) {
                    if (results.size >= maxTracks) break
                    val searched = try {
                        searchTracks(query)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logError("source=search failed query='$query': ${e.javaClass.simpleName}: ${e.message}", e)
                        emptyList()
                    }
                    val before = results.size
                    appendUnique(searched, seenKeys, seenUrls, results)
                    val added = results.size - before
                    searchCount += added
                    logWarn("source=search query='$query' fetched=${searched.size} added=$added total=${results.size}")
                }
            }
        }

        val sourceSummary = buildList {
            if (geminiCount > 0) add("gemini=$geminiCount")
            if (relatedCount > 0) add("related=$relatedCount")
            if (searchCount > 0) add("search=$searchCount")
        }.joinToString(",").ifEmpty { "none" }
        val finalList = results.take(maxTracks)
        logWarn("curated=${finalList.size} source=$sourceSummary seed=${seed.artist} - ${seed.title}")
        return finalList
    }

    private suspend fun fetchGeminiCandidates(
        seed: OnlineTrack,
        recentHistory: List<OnlineTrack>
    ): List<Pair<String, String>> {
        val prompt = buildPrompt(seed, recentHistory)
        val raw = try {
            generateGeminiText(prompt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logError("gemini request failed: ${e.javaClass.simpleName}: ${e.message}", e)
            null
        } ?: return emptyList()
        return parseCandidateLines(raw)
    }

    private suspend fun resolveCandidates(
        candidates: List<Pair<String, String>>
    ): List<OnlineTrack> = coroutineScope {
        val semaphore = Semaphore(maxConcurrency.coerceAtLeast(1))
        candidates
            .take(maxTracks * 2)
            .map { (artist, title) ->
                async {
                    semaphore.withPermit {
                        try {
                            searchTrack("$artist $title".trim())
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            logWarn("gemini candidate resolve failed '$artist $title': ${e.javaClass.simpleName}")
                            null
                        }
                    }
                }
            }
            .awaitAll()
            .filterNotNull()
    }

    private fun isAllowedDuration(durationSeconds: Long): Boolean =
        durationSeconds <= 0L || durationSeconds in 45..900

    private fun appendUnique(
        candidates: List<OnlineTrack>,
        seenKeys: MutableSet<String>,
        seenUrls: MutableSet<String>,
        out: MutableList<OnlineTrack>
    ) {
        for (track in candidates) {
            if (out.size >= maxTracks) break
            if (!isAllowedDuration(track.durationMs / 1000)) continue
            val urlKey = track.url.trim().lowercase()
            val titleKey = normalizeTrackKey(track.title, track.artist)
            if (urlKey.isNotEmpty() && urlKey in seenUrls) continue
            if (titleKey.isNotEmpty() && titleKey in seenKeys) continue
            if (urlKey.isNotEmpty()) seenUrls += urlKey
            if (titleKey.isNotEmpty()) seenKeys += titleKey
            out += track
        }
    }

    private fun addExclusion(
        track: OnlineTrack,
        seenKeys: MutableSet<String>,
        seenUrls: MutableSet<String>
    ) {
        val urlKey = track.url.trim().lowercase()
        val titleKey = normalizeTrackKey(track.title, track.artist)
        if (urlKey.isNotEmpty()) seenUrls += urlKey
        if (titleKey.isNotEmpty()) seenKeys += titleKey
    }

    private fun buildFallbackSearchQueries(seed: OnlineTrack): List<String> {
        val queries = LinkedHashSet<String>()
        val artist = seed.artist.trim()
        if (artist.isNotEmpty() && !artist.equals("YouTube", ignoreCase = true)) {
            queries += artist
            val primaryArtist = artist.split(collabArtistSplitRegex)
                .firstOrNull()
                ?.trim()
                .orEmpty()
            if (primaryArtist.isNotEmpty() && !primaryArtist.equals(artist, ignoreCase = true)) {
                queries += primaryArtist
            }
        }
        val cleanedTitle = OnlineQueryParser.cleanDisplayTitle(seed.title, seed.artist).trim()
        if (cleanedTitle.isNotEmpty()) {
            queries += cleanedTitle
        }
        return queries.toList()
    }

    internal fun buildPrompt(seed: OnlineTrack, recentHistory: List<OnlineTrack>): String {
        val avoid = recentHistory
            .takeLast(MAX_PROMPT_AVOID)
            .map { OnlineQueryParser.cleanDisplayTitle(it.title, it.artist) }
            .filter { it.isNotBlank() }
            .distinct()
        return buildString {
            append("Recommend ")
            append(maxTracks)
            append(" songs matching the same singer, band, record label, or music style as: ")
            append(seed.artist.trim())
            append(" - ")
            append(OnlineQueryParser.cleanDisplayTitle(seed.title, seed.artist))
            append(".\n")
            if (avoid.isNotEmpty()) {
                append("Exclude: ")
                append(avoid.joinToString(", "))
                append(".\n")
            }
            append("Output strictly one track per line as Artist|Title with no numbering or commentary.")
        }
    }

    companion object {
        const val DEFAULT_MAX_TRACKS = 10
        const val DEFAULT_MAX_CONCURRENCY = 3
        const val MIN_GEMINI_TRACKS = 5
        const val MAX_HISTORY_WINDOW = 30
        private const val MAX_PROMPT_AVOID = 12
        private const val AUTOPLAY_LOG_TAG = "OnlineAutoplay"

        private val leadingListMarkerRegex = Regex("""^\s*(?:\d+\s*[.):\-]\s*|[-*•]\s+)""")
        private val collabArtistSplitRegex = Regex("""\s*(?:&|,|\bfeat\.?\b|\bft\.?\b|\bx\b)\s*""", RegexOption.IGNORE_CASE)

        private fun logWarn(msg: String) {
            try {
                Log.w(AUTOPLAY_LOG_TAG, msg)
            } catch (_: RuntimeException) {
                // Unit tests without Android Log mock
            }
        }

        private fun logError(msg: String, tr: Throwable? = null) {
            try {
                if (tr != null) Log.e(AUTOPLAY_LOG_TAG, msg, tr) else Log.e(AUTOPLAY_LOG_TAG, msg)
            } catch (_: RuntimeException) {
                // Unit tests without Android Log mock
            }
        }

        fun create(context: Context): OnlineRadioCurator {
            val apiKeyStore = ApiKeyStore(context.applicationContext)
            val geminiClient = GeminiTier3Client()
            return OnlineRadioCurator(
                isGeminiReady = { apiKeyStore.isTier3Available() },
                generateGeminiText = { prompt ->
                    val response = geminiClient.executeGenerateContent(
                        requestBody = buildGeminiRequestBody(prompt),
                        personalKey = apiKeyStore.getPersonalKey()
                    )
                    if (response.statusCode == HttpURLConnection.HTTP_OK) {
                        extractGeminiText(response.body)
                    } else {
                        logWarn("gemini non-200 status=${response.statusCode} error=${response.error.orEmpty().take(120)}")
                        null
                    }
                },
                searchTrack = { query -> OnlineMusicRepository.searchFirst(query) },
                searchTracks = { query -> OnlineMusicRepository.search(query) },
                fetchRelated = { pageUrl -> OnlineMusicRepository.getRelatedTracks(pageUrl) }
            )
        }

        internal fun parseCandidateLines(raw: String): List<Pair<String, String>> =
            raw.lineSequence()
                .map { it.trim().replace(leadingListMarkerRegex, "").trim() }
                .filter { it.isNotEmpty() && it.contains('|') }
                .mapNotNull { line ->
                    val sep = line.indexOf('|')
                    val artist = line.substring(0, sep).trim()
                    val title = line.substring(sep + 1).trim()
                    if (artist.isEmpty() || title.isEmpty()) null else artist to title
                }
                .toList()

        internal fun normalizeTrackKey(rawTitle: String, artistOrChannel: String? = null): String {
            val cleaned = OnlineQueryParser.cleanDisplayTitle(rawTitle, artistOrChannel)
            val stripped = cleaned
                .lowercase()
                .filter { it.isLetterOrDigit() }
            return stripped.ifEmpty { rawTitle.trim().lowercase() }
        }

        internal fun buildGeminiRequestBody(prompt: String): String {
            val userContent = JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", prompt)))
            }
            val generationConfig = JSONObject().apply {
                put("thinkingConfig", JSONObject().put("thinkingLevel", "MINIMAL"))
            }
            return JSONObject().apply {
                put("contents", JSONArray().put(userContent))
                put("generationConfig", generationConfig)
            }.toString()
        }

        internal fun extractGeminiText(responseBody: String): String? = try {
            val root = JSONObject(responseBody)
            val candidates = root.optJSONArray("candidates") ?: return null
            val content = candidates.optJSONObject(0)?.optJSONObject("content") ?: return null
            val parts = content.optJSONArray("parts") ?: return null
            buildString {
                for (i in 0 until parts.length()) {
                    val text = parts.optJSONObject(i)?.optString("text").orEmpty()
                    if (text.isNotEmpty()) append(text)
                }
            }.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }
}