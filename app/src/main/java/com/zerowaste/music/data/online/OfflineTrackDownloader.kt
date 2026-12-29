package com.zerowaste.music.data.online

import com.zerowaste.music.core.db.DownloadedTrackEntity
import com.zerowaste.music.core.db.TrackKeys
import com.zerowaste.music.core.db.UserCollectionsDao
import com.zerowaste.music.domain.enrichment.OnlineArtworkEnricher
import com.zerowaste.music.domain.enrichment.YouTubeMetadataCleaner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

interface DownloadedTrackStore {
    suspend fun getDownloadedByVideoId(videoId: String): DownloadedTrackEntity?
    suspend fun upsertDownloaded(track: DownloadedTrackEntity)
    suspend fun deleteDownloaded(videoId: String): Int
}

class RoomDownloadedTrackStore(private val dao: UserCollectionsDao) : DownloadedTrackStore {
    override suspend fun getDownloadedByVideoId(videoId: String): DownloadedTrackEntity? =
        dao.getDownloadedByVideoId(videoId)

    override suspend fun upsertDownloaded(track: DownloadedTrackEntity) = dao.upsertDownloaded(track)

    override suspend fun deleteDownloaded(videoId: String): Int = dao.deleteDownloaded(videoId)
}

data class OfflinePlaybackSource(
    val videoId: String,
    val audioUri: String,
    val localCoverPath: String?,
    val artworkUrl: String?,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val isDownloaded: Boolean
)

class OfflineTrackDownloader(
    private val offlineDir: File,
    private val store: DownloadedTrackStore,
    private val resolveStreamUrl: suspend (String) -> String = { pageUrl ->
        OnlineMusicRepository.resolveAudioStreamUrl(pageUrl)
    },
    private val enricher: OnlineArtworkEnricher = OnlineArtworkEnricher(),
    private val fetchToFile: suspend (url: String, dest: File, onProgress: (Long, Long) -> Unit) -> Unit =
        ::downloadHttpToFile,
    private val resolveStreamUrls: (suspend (String) -> List<String>)? = null,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val _downloadProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloadProgress: StateFlow<Map<String, Float>> = _downloadProgress.asStateFlow()

    fun audioFileFor(videoId: String, extension: String = DEFAULT_AUDIO_EXT): File =
        File(offlineDir, "${sanitizeVideoId(videoId)}.$extension")

    fun coverFileFor(videoId: String): File =
        File(offlineDir, "${sanitizeVideoId(videoId)}_cover.jpg")

    fun partFileFor(destination: File): File =
        File(destination.parentFile, "${destination.name}.part")

    suspend fun downloadOnlineTrack(
        videoId: String,
        title: String,
        artist: String,
        thumbUrl: String?,
        durationMs: Long = 0L,
        pageUrl: String? = null
    ): Result<DownloadedTrackEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val id = sanitizeVideoId(videoId)
            require(id.isNotEmpty()) { "Invalid videoId" }
            val cleaned = YouTubeMetadataCleaner.clean(title, artist)
            val cleanedTitle = cleaned.title.ifBlank { title.trim() }
            val cleanedArtist = cleaned.artist.ifBlank { artist.trim() }
            val enriched = runCatching {
                enricher.enrich(id, cleanedTitle, cleanedArtist).getOrNull()
            }.getOrNull()
            val finalTitle = enriched?.trackName?.takeIf { it.isNotBlank() } ?: cleanedTitle
            val finalArtist = enriched?.artist?.takeIf { it.isNotBlank() } ?: cleanedArtist
            val finalAlbum = enriched?.album.orEmpty()
            val coverUrls = buildList {
                enriched?.coverUrl?.takeIf { it.isNotBlank() }?.let(::add)
                thumbUrl?.takeIf { it.isNotBlank() }?.let(::add)
                add("https://i.ytimg.com/vi/$id/hqdefault.jpg")
                add("https://i.ytimg.com/vi/$id/mqdefault.jpg")
            }.distinct()
            val watchUrl = pageUrl?.takeIf { it.isNotBlank() }
                ?: "https://www.youtube.com/watch?v=$id"
            val streamUrls = resolveCandidateUrls(watchUrl)
            require(streamUrls.isNotEmpty()) { "No audio stream found for $id" }
            offlineDir.mkdirs()

            var finalAudio: File? = null
            var audioPart: File? = null
            var coverPart: File? = null
            var lastError: Throwable? = null
            val expectedBytes = if (durationMs > 0L) {
                durationMs / 1000L * ESTIMATED_BYTES_PER_SECOND
            } else 0L
            try {
                _downloadProgress.update { it + (id to MIN_PROGRESS) }
                for (url in streamUrls) {
                    val candidateFinal = audioFileFor(id, audioExtensionFor(url))
                    val candidatePart = partFileFor(candidateFinal)
                    audioPart = candidatePart
                    runCatching { candidatePart.delete() }
                    try {
                        fetchToFile(url, candidatePart) { done, total ->
                            val effectiveTotal = if (total > 0L) total else expectedBytes
                            val progress = if (effectiveTotal > 0L) {
                                (done.toFloat() / effectiveTotal.toFloat()).coerceIn(MIN_PROGRESS, 1f)
                            } else {
                                (done.toFloat() / (done.toFloat() + FALLBACK_PROGRESS_BYTES))
                                    .coerceIn(MIN_PROGRESS, MAX_UNKNOWN_PROGRESS)
                            }
                            _downloadProgress.update { it + (id to progress) }
                        }
                        if (!candidatePart.isFile || candidatePart.length() <= 0L) {
                            error("Downloaded audio file is empty")
                        }
                        finalAudio = candidateFinal
                        break
                    } catch (t: Throwable) {
                        if (t is CancellationException) throw t
                        lastError = t
                        runCatching { candidatePart.delete() }
                    }
                }
                val succeededFinal = finalAudio
                val succeededPart = audioPart
                if (succeededFinal == null || succeededPart == null) {
                    throw lastError ?: error("Download failed for $id")
                }
                moveAtomically(succeededPart, succeededFinal)
                audioPart = null

                val finalCover = coverFileFor(id)
                val coverPartFile = partFileFor(finalCover)
                coverPart = coverPartFile
                var savedCover: String? = null
                for (candidateCoverUrl in coverUrls) {
                    val saved = runCatching {
                        runCatching { coverPartFile.delete() }
                        fetchToFile(candidateCoverUrl, coverPartFile) { _, _ -> }
                        if (!coverPartFile.isFile || coverPartFile.length() <= 0L) {
                            error("Downloaded cover file is empty")
                        }
                        moveAtomically(coverPartFile, finalCover)
                        coverPart = null
                        finalCover.absolutePath
                    }.getOrNull()
                    if (saved != null) {
                        savedCover = saved
                        break
                    }
                    runCatching { coverPartFile.delete() }
                }

                val entity = DownloadedTrackEntity(
                    videoId = id,
                    trackKey = TrackKeys.youtube(id),
                    title = finalTitle,
                    artist = finalArtist,
                    album = finalAlbum,
                    localAudioPath = succeededFinal.absolutePath,
                    localCoverPath = savedCover,
                    durationMs = durationMs,
                    fileSizeBytes = succeededFinal.length(),
                    downloadedAt = clock()
                )
                store.upsertDownloaded(entity)
                _downloadProgress.update { it + (id to 1f) }
                entity
            } catch (t: Throwable) {
                runCatching { audioPart?.delete() }
                runCatching { coverPart?.delete() }
                throw t
            } finally {
                _downloadProgress.update { it - id }
            }
        }
    }

    private suspend fun resolveCandidateUrls(watchUrl: String): List<String> {
        val urls = LinkedHashSet<String>()
        runCatching { resolveStreamUrl(watchUrl) }.getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { urls.add(it) }
        val resolver = resolveStreamUrls
        if (resolver != null) {
            runCatching { resolver(watchUrl) }.getOrNull()
                .orEmpty()
                .forEach { url ->
                    val trimmed = url.trim()
                    if (trimmed.isNotEmpty()) urls.add(trimmed)
                }
        }
        return urls.toList()
    }

    suspend fun deleteDownload(videoId: String) {
        val id = sanitizeVideoId(videoId)
        _downloadProgress.update { it - id }
        val recorded = store.getDownloadedByVideoId(id)
            ?: store.getDownloadedByVideoId(videoId)
        recorded?.localAudioPath?.let { runCatching { File(it).delete() } }
        recorded?.localCoverPath?.let { runCatching { File(it).delete() } }
        offlineDir.listFiles()?.forEach { file ->
            val name = file.name
            if (name.startsWith("$id.") || name.startsWith("${id}_cover.")) {
                runCatching { file.delete() }
            }
        }
        store.deleteDownloaded(recorded?.videoId ?: id)
    }

    suspend fun resolvePlaybackSource(
        videoId: String,
        pageUrl: String,
        fallbackArtworkUrl: String? = null,
        isNetworkAvailable: Boolean = true
    ): OfflinePlaybackSource? {
        val id = sanitizeVideoId(videoId)
        val downloaded = store.getDownloadedByVideoId(id)
            ?: store.getDownloadedByVideoId(videoId)?.takeIf { id != videoId }
        if (downloaded != null) {
            val audioFile = File(downloaded.localAudioPath)
            if (audioFile.isFile && audioFile.length() > 0L) {
                val coverFile = downloaded.localCoverPath?.let(::File)
                return OfflinePlaybackSource(
                    videoId = videoId,
                    audioUri = audioFile.toURI().toString(),
                    localCoverPath = coverFile?.takeIf { it.isFile }?.absolutePath,
                    artworkUrl = fallbackArtworkUrl,
                    title = downloaded.title,
                    artist = downloaded.artist,
                    album = downloaded.album,
                    durationMs = downloaded.durationMs,
                    fileSizeBytes = downloaded.fileSizeBytes,
                    isDownloaded = true
                )
            }
            store.deleteDownloaded(downloaded.videoId)
        }
        if (!isNetworkAvailable) return null
        val streamUrl = runCatching { resolveStreamUrl(pageUrl) }.getOrNull()
            ?.trim()
            .orEmpty()
        if (streamUrl.isEmpty()) return null
        return OfflinePlaybackSource(
            videoId = videoId,
            audioUri = streamUrl,
            localCoverPath = null,
            artworkUrl = fallbackArtworkUrl,
            title = "",
            artist = "",
            album = "",
            durationMs = 0L,
            fileSizeBytes = 0L,
            isDownloaded = false
        )
    }

    private fun moveAtomically(source: File, target: File) {
        runCatching {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        }.recoverCatching {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }.recoverCatching {
            if (!source.renameTo(target)) error("Unable to move ${source.name}")
        }.getOrThrow()
    }

    companion object {
        const val DIR_NAME = "offline_tracks"
        const val COVER_FILE_SUFFIX = "_cover.jpg"
        const val DEFAULT_AUDIO_EXT = "m4a"
        const val RANGE_CHUNK_BYTES = 768L * 1024L
        const val RANGE_THRESHOLD_BYTES = 512L * 1024L
        const val MAX_CONCURRENT_CHUNKS = 3
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val BUFFER_SIZE = 64 * 1024
        private const val MIN_PROGRESS = 0.01f
        private const val MAX_UNKNOWN_PROGRESS = 0.99f
        private const val FALLBACK_PROGRESS_BYTES = 512f * 1024f
        private const val ESTIMATED_BYTES_PER_SECOND = 16_000L
        private val SAFE_ID = Regex("[^A-Za-z0-9_-]+")
        private val KNOWN_EXTENSIONS = setOf("m4a", "mp4", "webm", "mp3", "opus", "ogg", "aac", "mkv")

        fun sanitizeVideoId(videoId: String): String =
            videoId.trim().replace(SAFE_ID, "_").trim('_')

        fun audioExtensionFor(url: String): String {
            val clean = url.substringBefore('?').substringBefore('#')
            val ext = clean.substringAfterLast('.', "").lowercase(Locale.ROOT)
            return if (ext in KNOWN_EXTENSIONS) ext else DEFAULT_AUDIO_EXT
        }

        fun rangeChunks(totalBytes: Long, chunkBytes: Long = RANGE_CHUNK_BYTES): List<LongRange> {
            require(totalBytes > 0L) { "totalBytes must be positive" }
            require(chunkBytes > 0L) { "chunkBytes must be positive" }
            val chunks = ArrayList<LongRange>(((totalBytes + chunkBytes - 1L) / chunkBytes).toInt())
            var start = 0L
            while (start < totalBytes) {
                val end = minOf(start + chunkBytes - 1L, totalBytes - 1L)
                chunks.add(start..end)
                start = end + 1L
            }
            return chunks
        }
    }
}

private const val HTTP_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
private const val HTTP_CONNECT_TIMEOUT_MS = 15_000
private const val HTTP_READ_TIMEOUT_MS = 30_000
private const val HTTP_BUFFER_SIZE = 64 * 1024
private const val HTTP_MAX_REDIRECTS = 5

private fun openHttpConnection(url: String): HttpURLConnection =
    (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = HTTP_CONNECT_TIMEOUT_MS
        readTimeout = HTTP_READ_TIMEOUT_MS
        instanceFollowRedirects = false
        setRequestProperty("User-Agent", HTTP_USER_AGENT)
        setRequestProperty("Accept", "*/*")
        setRequestProperty("Accept-Encoding", "identity")
    }

private suspend fun downloadHttpToFile(
    url: String,
    dest: File,
    onProgress: (Long, Long) -> Unit
) {
    dest.parentFile?.mkdirs()
    currentCoroutineContext().ensureActive()
    val total = probeRangeTotal(url)
    if (total != null && total > OfflineTrackDownloader.RANGE_THRESHOLD_BYTES) {
        val chunked = runCatching { downloadChunkedRange(url, dest, total, onProgress) }
        if (chunked.isSuccess) return
        val error = chunked.exceptionOrNull()
        if (error is CancellationException) throw error
        runCatching { dest.delete() }
    }
    downloadSingleStream(url, dest, onProgress)
}

private suspend fun probeRangeTotal(url: String): Long? {
    var currentUrl = url
    var redirects = 0
    while (true) {
        currentCoroutineContext().ensureActive()
        var connection: HttpURLConnection? = null
        try {
            connection = openHttpConnection(currentUrl).apply {
                setRequestProperty("Range", "bytes=0-0")
            }
            val code = connection.responseCode
            if (code in 300..399 && redirects < HTTP_MAX_REDIRECTS) {
                val location = connection.getHeaderField("Location")
                if (location.isNullOrBlank()) return null
                currentUrl = URL(URL(currentUrl), location).toString()
                redirects++
                continue
            }
            if (code != HttpURLConnection.HTTP_PARTIAL) return null
            val contentRange = connection.getHeaderField("Content-Range")
            return contentRange
                ?.substringAfterLast('/', "")
                ?.trim()
                ?.toLongOrNull()
                ?.takeIf { it > 0L }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            return null
        } finally {
            runCatching { connection?.disconnect() }
        }
    }
}

private suspend fun downloadChunkedRange(
    url: String,
    dest: File,
    total: Long,
    onProgress: (Long, Long) -> Unit
) = coroutineScope {
    dest.parentFile?.mkdirs()
    runCatching { dest.delete() }
    val progress = AtomicLong(0L)
    val semaphore = Semaphore(OfflineTrackDownloader.MAX_CONCURRENT_CHUNKS)
    RandomAccessFile(dest, "rw").use { raf ->
        raf.setLength(total)
        OfflineTrackDownloader.rangeChunks(total, OfflineTrackDownloader.RANGE_CHUNK_BYTES)
            .map { range ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        downloadRangeInto(url, raf, range, progress, total, onProgress)
                    }
                }
            }
            .awaitAll()
    }
    if (progress.get() != total) error("Incomplete range download")
}

private suspend fun downloadRangeInto(
    url: String,
    raf: RandomAccessFile,
    range: LongRange,
    progress: AtomicLong,
    total: Long,
    onProgress: (Long, Long) -> Unit
) {
    val start = range.first
    val end = range.last
    val expected = end - start + 1L
    var currentUrl = url
    var redirects = 0
    var connection: HttpURLConnection? = null
    try {
        while (true) {
            currentCoroutineContext().ensureActive()
            connection = openHttpConnection(currentUrl).apply {
                setRequestProperty("Range", "bytes=$start-$end")
            }
            val code = connection.responseCode
            if (code in 300..399 && redirects < HTTP_MAX_REDIRECTS) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) error("HTTP $code without redirect location")
                currentUrl = URL(URL(currentUrl), location).toString()
                redirects++
                continue
            }
            if (code != HttpURLConnection.HTTP_PARTIAL) error("HTTP $code for range $start-$end")
            var position = start
            var written = 0L
            connection.inputStream.use { input ->
                val buffer = ByteArray(HTTP_BUFFER_SIZE)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    synchronized(raf) {
                        raf.seek(position)
                        raf.write(buffer, 0, read)
                    }
                    position += read
                    written += read
                    val done = progress.addAndGet(read.toLong())
                    onProgress(done, total)
                }
            }
            if (written != expected) error("Short range read for $start-$end")
            return
        }
    } finally {
        runCatching { connection?.disconnect() }
    }
}

private suspend fun downloadSingleStream(
    url: String,
    dest: File,
    onProgress: (Long, Long) -> Unit
) {
    var currentUrl = url
    var redirects = 0
    var connection: HttpURLConnection? = null
    try {
        while (true) {
            currentCoroutineContext().ensureActive()
            connection = openHttpConnection(currentUrl)
            val code = connection.responseCode
            if (code in 300..399 && redirects < HTTP_MAX_REDIRECTS) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) error("HTTP $code without redirect location")
                currentUrl = URL(URL(currentUrl), location).toString()
                redirects++
                continue
            }
            if (code !in 200..299) error("HTTP $code while downloading")
            val total = connection.contentLengthLong
            dest.parentFile?.mkdirs()
            connection.inputStream.use { input ->
                BufferedOutputStream(FileOutputStream(dest), HTTP_BUFFER_SIZE).use { output ->
                    val buffer = ByteArray(HTTP_BUFFER_SIZE)
                    var written = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        output.write(buffer, 0, read)
                        written += read
                        onProgress(written, total)
                    }
                    output.flush()
                }
            }
            return
        }
    } finally {
        runCatching { connection?.disconnect() }
    }
}
