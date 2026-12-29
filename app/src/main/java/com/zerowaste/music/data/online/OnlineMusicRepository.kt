package com.zerowaste.music.data.online

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import com.zerowaste.music.domain.enrichment.YouTubeMetadataCleaner
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchExtractor
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

object OnlineSearchCache {
    @Volatile
    private var lastQuery: String = ""

    @Volatile
    private var lastResults: List<OnlineTrack> = emptyList()

    val query: String get() = lastQuery
    val results: List<OnlineTrack> get() = lastResults

    fun save(query: String, results: List<OnlineTrack>) {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || results.isEmpty()) return
        lastQuery = trimmed
        lastResults = results.toList()
    }

    fun clear() {
        lastQuery = ""
        lastResults = emptyList()
    }
}

object OnlineMusicRepository {

    @Volatile
    private var initialized = false

    private fun ensureInitialized() {
        if (initialized) return
        synchronized(this) {
            if (!initialized) {
                NewPipe.init(NewPipeHttpDownloader(), Localization.DEFAULT)
                initialized = true
            }
        }
    }

    suspend fun search(query: String): List<OnlineTrack> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        ensureInitialized()

        val musicResults = try {
            kotlinx.coroutines.withTimeout(8_000L) {
                searchItems(
                    ServiceList.YouTube.getSearchExtractor(
                        trimmed,
                        listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS),
                        ""
                    ),
                    requireDuration = true
                )
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            if (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive == false) throw e
            emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        if (musicResults.isNotEmpty()) return@withContext musicResults

        try {
            kotlinx.coroutines.withTimeout(8_000L) {
                searchItems(ServiceList.YouTube.getSearchExtractor(trimmed), requireDuration = false)
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            if (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive == false) throw e
            emptyList()
        } catch (e: CancellationException) {
            throw e
        }
    }

    suspend fun searchFirst(query: String): OnlineTrack? = search(query).firstOrNull()

    fun getCachedRelatedTracks(pageUrl: String): List<OnlineTrack> =
        cachedRelatedTracks[pageUrl.trim()].orEmpty()

    suspend fun getRelatedTracks(pageUrl: String): List<OnlineTrack> = withContext(Dispatchers.IO) {
        val key = pageUrl.trim()
        if (key.isEmpty()) return@withContext emptyList()
        cachedRelatedTracks[key]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        ensureInitialized()
        val info = StreamInfo.getInfo(ServiceList.YouTube, key)
        extractAndCacheRelated(key, info)
    }

    private fun extractAndCacheRelated(pageUrl: String, info: StreamInfo): List<OnlineTrack> {
        val related = info.relatedItems
            .orEmpty()
            .filterIsInstance<StreamInfoItem>()
            .mapNotNull { it.toOnlineTrack() }
        if (related.isNotEmpty()) {
            if (cachedRelatedTracks.size >= MAX_CACHED_RELATED && !cachedRelatedTracks.containsKey(pageUrl)) {
                cachedRelatedTracks.keys.firstOrNull()?.let { cachedRelatedTracks.remove(it) }
            }
            cachedRelatedTracks[pageUrl] = related
        }
        return related
    }

    private fun searchItems(extractor: SearchExtractor, requireDuration: Boolean): List<OnlineTrack> {
        extractor.fetchPage()

        return extractor.initialPage.items
            .filterIsInstance<StreamInfoItem>()
            .filter { !requireDuration || it.duration > 0L }
            .mapNotNull { it.toOnlineTrack() }
    }

    private fun StreamInfoItem.toOnlineTrack(): OnlineTrack? {
        val itemUrl = url?.takeIf { it.isNotBlank() } ?: return null
        val rawTitle = name?.takeIf { it.isNotBlank() } ?: return null
        val rawArtist = uploaderName?.takeIf { it.isNotBlank() } ?: "YouTube"
        val cleaned = YouTubeMetadataCleaner.clean(rawTitle, rawArtist)
        val itemTitle = cleaned.title.ifBlank { rawTitle }
        val itemArtist = cleaned.artist.ifBlank { rawArtist }
        val itemDurationMs = if (duration > 0L) duration * 1000L else 0L
        val itemThumb = thumbnails
            .maxByOrNull { it.width * it.height }
            ?.url
        return OnlineTrack(
            id = itemUrl,
            url = itemUrl,
            title = itemTitle,
            artist = itemArtist,
            durationMs = itemDurationMs,
            thumbnailUrl = itemThumb
        )
    }

    private const val TAG = "OnlinePlayback"
    const val NEWPIPE_EXTRACTOR_VERSION = "v0.27.1"
    private const val MAX_CACHED_STREAMS = 32
    private const val MAX_CACHED_RELATED = 32
    private const val MAX_CACHED_META = 128
    @Volatile
    private var versionLogged = false
    private val cachedCandidates = ConcurrentHashMap<String, List<String>>()
    private val cachedRelatedTracks = ConcurrentHashMap<String, List<OnlineTrack>>()
    private val cachedStreamMeta = ConcurrentHashMap<String, StreamMeta>()

    internal data class StreamMeta(
        val itag: Int?,
        val format: String?,
        val delivery: String?
    )

    suspend fun resolveAudioStreamUrl(pageUrl: String, forceRefresh: Boolean = false): String =
        resolveAudioStreamCandidates(pageUrl, forceRefresh).first()

    suspend fun resolveAudioStreamCandidates(
        pageUrl: String,
        forceRefresh: Boolean = false
    ): List<String> = withContext(Dispatchers.IO) {
        ensureInitialized()
        val key = pageUrl.trim()
        val cached = cachedCandidatesFor(key, forceRefresh)
        if (cached.isNotEmpty()) return@withContext cached
        val info = try {
            kotlinx.coroutines.withTimeout(10_000L) {
                StreamInfo.getInfo(ServiceList.YouTube, pageUrl)
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            if (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive == false) throw e
            Log.e(TAG, "Stream extraction timed out for $pageUrl")
            throw IllegalStateException("Timed out getting audio stream info for $pageUrl", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SignInConfirmNotBotException) {
            Log.e(TAG, "Stream extraction blocked for $pageUrl: bot check")
            throw IllegalStateException(BOT_BLOCK_MESSAGE, e)
        } catch (e: Exception) {
            if (e.isBotBlock()) {
                Log.e(TAG, "Stream extraction blocked for $pageUrl: bot check", e)
                throw IllegalStateException(BOT_BLOCK_MESSAGE, e)
            }
            val cause = e.cause ?: e
            Log.e(TAG, "Stream extraction failed for $pageUrl: ${cause.javaClass.simpleName}: ${cause.message}")
            throw IllegalStateException(
                "Could not get audio stream info for $pageUrl: " +
                    "${cause.javaClass.simpleName}: ${cause.message}".take(140),
                e
            )
        }
        if (info.errors.any { it.isBotBlock() }) {
            Log.e(TAG, "Stream info errors include bot block for $pageUrl")
            throw IllegalStateException(BOT_BLOCK_MESSAGE)
        }
        extractAndCacheRelated(key, info)
        val candidates = selectAudioStreamCandidates(info.audioStreams)
        if (candidates.isEmpty()) {
            val cause = info.errors.firstOrNull()
            val detail = cause?.takeIf { !it.isBotBlock() }?.let {
                "${it.javaClass.simpleName}: ${it.message}".take(140)
            } ?: "no playable audio streams"
            Log.e(TAG, "No playable audio stream found for $pageUrl (raw=${info.audioStreams.size}): $detail")
            throw IllegalStateException("No playable audio stream found for $pageUrl: $detail")
        }
        val urls = candidates.map { it.content.trim() }
        if (cachedStreamMeta.size >= MAX_CACHED_META) {
            cachedStreamMeta.clear()
        }
        candidates.forEach { stream ->
            cachedStreamMeta[stream.content.trim()] = StreamMeta(
                itag = stream.itag,
                format = stream.format?.name,
                delivery = stream.deliveryMethod?.name
            )
        }
        cacheCandidates(key, urls)
        val best = candidates.first()
        val diag = redactStreamDiagnostics(best.content.trim(), httpCode = null)
        Log.w(TAG, "Selected stream candidates=${candidates.size} $diag")
        urls
    }

    fun getCachedCandidates(pageUrl: String): List<String> =
        cachedCandidates[pageUrl.trim()].orEmpty()

    fun invalidateCachedCandidates(pageUrl: String) {
        val key = pageUrl.trim()
        cachedCandidates.remove(key)?.forEach { cachedStreamMeta.remove(it) }
    }

    internal fun cachedCandidatesFor(pageUrl: String, forceRefresh: Boolean): List<String> {
        if (forceRefresh) {
            invalidateCachedCandidates(pageUrl)
            return emptyList()
        }
        return getCachedCandidates(pageUrl)
    }

    internal fun versionSuffixIfFirst(): String {
        if (versionLogged) return ""
        synchronized(this) {
            if (versionLogged) return ""
            versionLogged = true
            return " newPipe=$NEWPIPE_EXTRACTOR_VERSION"
        }
    }

    internal fun extractQueryParam(url: String?, name: String): String? {
        if (url.isNullOrBlank()) return null
        val queryStart = url.indexOf('?')
        if (queryStart < 0) return null
        val fragmentStart = url.indexOf('#', queryStart + 1)
        val query = if (fragmentStart >= 0) {
            url.substring(queryStart + 1, fragmentStart)
        } else {
            url.substring(queryStart + 1)
        }
        return query.split('&').firstNotNullOfOrNull { pair ->
            val eq = pair.indexOf('=')
            val key = if (eq >= 0) pair.substring(0, eq) else pair
            if (key == name) {
                if (eq >= 0) pair.substring(eq + 1) else ""
            } else {
                null
            }
        }
    }

    internal fun redactStreamDiagnostics(url: String?, httpCode: Int?): String {
        val meta = url?.trim()?.let { cachedStreamMeta[it] }
        val clientParam = extractQueryParam(url, "c")?.takeIf { it.isNotBlank() } ?: "none"
        val hasPot = extractQueryParam(url, "pot") != null
        val hasN = extractQueryParam(url, "n") != null
        return "itag=${meta?.itag ?: "n/a"} format=${meta?.format ?: "n/a"} " +
            "delivery=${meta?.delivery ?: "n/a"} clientParam=$clientParam " +
            "hasPot=$hasPot hasN=$hasN http=${httpCode ?: "n/a"}${versionSuffixIfFirst()}"
    }

    internal fun nextDistinctClientCandidateIndex(
        candidates: List<String>,
        currentIndex: Int,
        httpCode: Int?
    ): Int? {
        val nextStart = currentIndex + 1
        if (nextStart >= candidates.size) return null
        if (httpCode != 403) return nextStart
        val failedClient = extractQueryParam(candidates.getOrNull(currentIndex), "c")
        return (nextStart until candidates.size).firstOrNull { idx ->
            extractQueryParam(candidates[idx], "c") != failedClient
        }
    }

    internal fun cacheCandidates(pageUrl: String, urls: List<String>) {
        val key = pageUrl.trim()
        if (key.isEmpty() || urls.isEmpty()) return
        if (cachedCandidates.size >= MAX_CACHED_STREAMS && !cachedCandidates.containsKey(key)) {
            cachedCandidates.keys.firstOrNull()?.let { cachedCandidates.remove(it) }
        }
        cachedCandidates[key] = urls.toList()
    }

    private const val BOT_BLOCK_MESSAGE =
        "YouTube blocked this VPN IP. Try another VPN server or turn VPN off."

    private fun Throwable.isBotBlock(): Boolean {
        var current: Throwable? = this
        val visited = mutableSetOf<Throwable>()
        while (current != null && visited.add(current)) {
            if (current is SignInConfirmNotBotException) return true
            val text = "${current.javaClass.simpleName}: ${current.message.orEmpty()}"
            if (text.contains("SignInConfirmNotBotException", ignoreCase = true) ||
                text.contains("LOGIN_REQUIRED", ignoreCase = true)
            ) return true
            current = current.cause
        }
        return false
    }

    internal fun selectBestAudioStream(streams: List<AudioStream>): AudioStream? =
        selectAudioStreamCandidates(streams).firstOrNull()

    internal fun selectAudioStreamCandidates(streams: List<AudioStream>): List<AudioStream> {
        val seenUrls = LinkedHashSet<String>()
        return streams
            .asSequence()
            .filter { it.isUrl && isHttpUrl(it.content) }
            .sortedWith(
                compareByDescending<AudioStream> { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
                    .thenByDescending { it.deliveryMethod != DeliveryMethod.DASH && it.deliveryMethod != DeliveryMethod.HLS }
                    .thenByDescending { it.isPreferredMp4Audio() }
                    .thenByDescending { it.averageBitrate }
            )
            .filter { seenUrls.add(it.content.trim()) }
            .toList()
    }

    private fun AudioStream.isPreferredMp4Audio(): Boolean {
        if (format == MediaFormat.M4A || format == MediaFormat.MPEG_4) return true
        val mime = format?.mimeType?.lowercase().orEmpty()
        return mime.contains("mp4a") || mime.contains("audio/mp4") || mime.contains("m4a")
    }

    private fun isHttpUrl(value: String?): Boolean {
        val trimmed = value?.trim().orEmpty()
        return trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true)
    }
}
