package com.zerowaste.music.player

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.util.Locale

@UnstableApi
class ChunkedRangeDataSource(
    private val upstream: DataSource,
    private val chunkSizeBytes: Long = DEFAULT_CHUNK_SIZE_BYTES
) : DataSource {

    class Factory(
        private val upstreamFactory: DataSource.Factory,
        private val chunkSizeBytes: Long = DEFAULT_CHUNK_SIZE_BYTES
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            ChunkedRangeDataSource(upstreamFactory.createDataSource(), chunkSizeBytes)
    }

    init {
        require(chunkSizeBytes > 0L) { "chunkSizeBytes must be positive" }
    }

    private var activeSpec: DataSpec? = null
    private val controller = ChunkedRangeController(
        chunkSizeBytes = chunkSizeBytes,
        openRange = { position, length ->
            val spec = checkNotNull(activeSpec)
            val subSpec = spec.buildUpon().setPosition(position).setLength(length).build()
            upstream.open(subSpec)
        },
        openOriginal = {
            upstream.open(checkNotNull(activeSpec))
        },
        readBytes = { buffer, offset, length ->
            upstream.read(buffer, offset, length)
        },
        getHeaders = { upstream.responseHeaders },
        closeUpstream = { upstream.close() },
        onFallback = { position, httpCode ->
            Log.w(TAG, "Chunked range fallback pos=" + position + " http=" + (httpCode?.toString() ?: "range-mismatch"))
        }
    )

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        close()
        activeSpec = dataSpec
        val uri = dataSpec.uri
        return controller.open(
            scheme = uri.scheme,
            host = uri.host,
            position = dataSpec.position,
            length = dataSpec.length
        )
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        controller.read(buffer, offset, length)

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        try {
            controller.close()
        } finally {
            activeSpec = null
        }
    }

    internal class ChunkedRangeController(
        private val chunkSizeBytes: Long,
        private val openRange: (position: Long, length: Long) -> Long,
        private val openOriginal: () -> Long,
        private val readBytes: (buffer: ByteArray, offset: Int, length: Int) -> Int,
        private val getHeaders: () -> Map<String, List<String>>,
        private val closeUpstream: () -> Unit,
        private val onFallback: ((position: Long, httpCode: Int?) -> Unit)? = null
    ) {
        private var nextPosition: Long = 0L
        private var requestedEndPosition: Long = C.LENGTH_UNSET.toLong()
        private var knownTotalLength: Long = C.LENGTH_UNSET.toLong()
        private var bytesRead: Long = 0L
        private var chunkBytesRead: Long = 0L
        private var chunkRequestedLength: Long = 0L
        private var chunkOpened: Boolean = false
        private var bypassed: Boolean = false
        private var fallbackActive: Boolean = false
        private var eof: Boolean = false
        private var upstreamFallbackLength: Long = C.LENGTH_UNSET.toLong()

        private data class ContentRange(val start: Long, val end: Long, val total: Long?)

        fun open(scheme: String?, host: String?, position: Long, length: Long): Long {
            close()
            val start = position.coerceAtLeast(0L)
            if (!shouldChunk(scheme, host, length)) {
                bypassed = true
                chunkOpened = true
                return openOriginal()
            }

            bypassed = false
            fallbackActive = false
            eof = false
            bytesRead = 0L
            chunkBytesRead = 0L
            chunkRequestedLength = 0L
            upstreamFallbackLength = C.LENGTH_UNSET.toLong()
            knownTotalLength = C.LENGTH_UNSET.toLong()
            nextPosition = start
            requestedEndPosition = when {
                length == C.LENGTH_UNSET.toLong() -> C.LENGTH_UNSET.toLong()
                length <= 0L -> start
                start > Long.MAX_VALUE - length -> Long.MAX_VALUE
                else -> start + length
            }

            val opened = openNextChunk(allowFallback = true)
            if (!opened) {
                eof = true
                return 0L
            }
            if (fallbackActive) {
                return upstreamFallbackLength
            }
            return if (knownTotalLength != C.LENGTH_UNSET.toLong()) {
                val totalRemaining = (knownTotalLength - start).coerceAtLeast(0L)
                if (requestedEndPosition != C.LENGTH_UNSET.toLong()) {
                    minOf(totalRemaining, requestedEndPosition - start)
                } else {
                    totalRemaining
                }
            } else {
                C.LENGTH_UNSET.toLong()
            }
        }

        fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (bypassed) return readBytes(buffer, offset, length)
            if (eof) return C.RESULT_END_OF_INPUT

            while (true) {
                if (isAtEnd()) {
                    closeCurrentChunk()
                    eof = true
                    return C.RESULT_END_OF_INPUT
                }
                if (!chunkOpened) {
                    val opened = try {
                        openNextChunk(allowFallback = bytesRead == 0L)
                    } catch (e: HttpDataSource.InvalidResponseCodeException) {
                        if (e.responseCode == 416 && bytesRead > 0L) {
                            eof = true
                            return C.RESULT_END_OF_INPUT
                        }
                        throw e
                    }
                    if (!opened) {
                        eof = true
                        return C.RESULT_END_OF_INPUT
                    }
                    if (bypassed) return readBytes(buffer, offset, length)
                }

                val read = readBytes(buffer, offset, length)
                if (read > 0) {
                    nextPosition += read
                    bytesRead += read
                    chunkBytesRead += read
                    return read
                }
                if (read == 0) return 0

                val chunkBytes = chunkBytesRead
                val requested = chunkRequestedLength
                closeCurrentChunk()
                if (chunkBytes == 0L || isAtEnd()) {
                    eof = true
                    return C.RESULT_END_OF_INPUT
                }
                if (chunkBytes < requested &&
                    (knownTotalLength == C.LENGTH_UNSET.toLong() || nextPosition >= knownTotalLength)
                ) {
                    eof = true
                    return C.RESULT_END_OF_INPUT
                }
            }
        }

        fun close() {
            try {
                if (chunkOpened) {
                    closeUpstream()
                }
            } finally {
                chunkOpened = false
                bypassed = false
                fallbackActive = false
                eof = false
                nextPosition = 0L
                requestedEndPosition = C.LENGTH_UNSET.toLong()
                knownTotalLength = C.LENGTH_UNSET.toLong()
                bytesRead = 0L
                chunkBytesRead = 0L
                chunkRequestedLength = 0L
                upstreamFallbackLength = C.LENGTH_UNSET.toLong()
            }
        }

        private fun openNextChunk(allowFallback: Boolean): Boolean {
            val chunkLength = computeNextChunkLength() ?: return false
            chunkBytesRead = 0L
            chunkRequestedLength = chunkLength

            val openedLength = try {
                openRange(nextPosition, chunkLength)
            } catch (e: IOException) {
                closeAfterFailedOpen()
                if (allowFallback &&
                    !fallbackActive &&
                    bytesRead == 0L &&
                    e is HttpDataSource.InvalidResponseCodeException &&
                    e.responseCode != 403
                ) {
                    return startFallback(e.responseCode)
                }
                throw e
            }
            chunkOpened = true

            val rawContentRange = contentRangeHeader()
            if (rawContentRange != null) {
                val range = parseContentRange(rawContentRange)
                if (range == null || range.start != nextPosition) {
                    closeCurrentChunk()
                    if (allowFallback && !fallbackActive && bytesRead == 0L) {
                        return startFallback(null)
                    }
                    throw IOException("Unexpected Content-Range at position " + nextPosition)
                }
                if (range.total != null) {
                    knownTotalLength = range.total
                }
            }

            if (openedLength == 0L) {
                closeCurrentChunk()
                return false
            }
            if (knownTotalLength == C.LENGTH_UNSET.toLong() &&
                openedLength != C.LENGTH_UNSET.toLong() &&
                openedLength > 0L &&
                openedLength < chunkLength
            ) {
                knownTotalLength = nextPosition + openedLength
            }
            return true
        }

        private fun startFallback(httpCode: Int?): Boolean {
            fallbackActive = true
            bypassed = true
            eof = false
            onFallback?.invoke(nextPosition, httpCode)
            chunkOpened = true
            val openedLength = try {
                openOriginal()
            } catch (e: IOException) {
                chunkOpened = false
                bypassed = false
                fallbackActive = false
                throw e
            }
            upstreamFallbackLength = openedLength
            return true
        }

        private fun closeAfterFailedOpen() {
            try {
                closeUpstream()
            } catch (_: IOException) {
            } finally {
                chunkOpened = false
                chunkBytesRead = 0L
            }
        }

        private fun computeNextChunkLength(): Long? {
            var len = chunkSizeBytes
            if (requestedEndPosition != C.LENGTH_UNSET.toLong()) {
                val remaining = requestedEndPosition - nextPosition
                if (remaining <= 0L) return null
                len = minOf(len, remaining)
            }
            if (knownTotalLength != C.LENGTH_UNSET.toLong()) {
                val remaining = knownTotalLength - nextPosition
                if (remaining <= 0L) return null
                len = minOf(len, remaining)
            }
            return if (len > 0L) len else null
        }

        private fun isAtEnd(): Boolean {
            if (requestedEndPosition != C.LENGTH_UNSET.toLong() && nextPosition >= requestedEndPosition) {
                return true
            }
            if (knownTotalLength != C.LENGTH_UNSET.toLong() && nextPosition >= knownTotalLength) {
                return true
            }
            return false
        }

        private fun contentRangeHeader(): String? =
            getHeaders().entries
                .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
                ?.value
                ?.firstOrNull()

        private fun parseContentRange(value: String): ContentRange? {
            val match = CONTENT_RANGE_REGEX.find(value.trim()) ?: return null
            val start = match.groupValues[1].toLongOrNull() ?: return null
            val end = match.groupValues[2].toLongOrNull() ?: return null
            val totalRaw = match.groupValues[3]
            val total: Long? = if (totalRaw == "*") {
                null
            } else {
                totalRaw.toLongOrNull() ?: return null
            }
            if (start < 0L || end < start) return null
            if (total != null && total <= end) return null
            return ContentRange(start, end, total)
        }

        private fun closeCurrentChunk() {
            if (!chunkOpened) return
            try {
                closeUpstream()
            } finally {
                chunkOpened = false
                chunkBytesRead = 0L
            }
        }

        private fun shouldChunk(scheme: String?, host: String?, length: Long): Boolean {
            val normalizedScheme = scheme?.lowercase(Locale.ROOT) ?: return false
            if (normalizedScheme != "http" && normalizedScheme != "https") return false
            val normalizedHost = host?.lowercase(Locale.ROOT) ?: return false
            if (normalizedHost != GOOGLE_VIDEO_DOMAIN &&
                !normalizedHost.endsWith(".$GOOGLE_VIDEO_DOMAIN")
            ) {
                return false
            }
            if (length != C.LENGTH_UNSET.toLong() && length <= chunkSizeBytes) {
                return false
            }
            return true
        }
    }

    companion object {
        const val DEFAULT_CHUNK_SIZE_BYTES = 8_388_608L
        private const val TAG = "OnlinePlayback"
        private const val GOOGLE_VIDEO_DOMAIN = "googlevideo.com"
        private val CONTENT_RANGE_REGEX =
            Regex("""^bytes\s+(\d+)-(\d+)/(\d+|\*)$""", RegexOption.IGNORE_CASE)
    }
}
