package com.zerowaste.music.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object AlbumArtLoader {
    const val THUMB_SIZE_PX = 192
    const val HERO_SIZE_PX = 1024
    private const val MAX_CACHE_KB = 24 * 1024
    private     const val MAX_CONCURRENT_DECODES = 4
    private const val ITUNES_CONNECT_TIMEOUT_MS = 4_000
    private const val ITUNES_READ_TIMEOUT_MS = 4_000
    private const val ITUNES_USER_AGENT = "ZeroWasteMusicPlayer/1.0 (Android; album art resolver)"


    private data class CacheKey(val uri: String, val maxPx: Int, val artKey: String = "")
    private data class MissingArtworkKey(val uri: String, val sizeTier: Int, val artKey: String = "")

    private val cache: LruCache<CacheKey, ImageBitmap> =
        object : LruCache<CacheKey, ImageBitmap>(MAX_CACHE_KB) {
            override fun sizeOf(key: CacheKey, value: ImageBitmap): Int {
                return (value.width * value.height * 4 / 1024).coerceAtLeast(1)
            }
        }

    private val missingArtwork = ConcurrentHashMap.newKeySet<MissingArtworkKey>()
    private val thumbnailDecodeSemaphore = Semaphore(MAX_CONCURRENT_DECODES)
    private val dominantColorCache = ConcurrentHashMap<String, Color>()
    private val officialArtworkUrlCache = ConcurrentHashMap<String, String>()
    private val officialArtworkMisses = ConcurrentHashMap.newKeySet<String>()
    private val officialLookupsInFlight = ConcurrentHashMap<String, CompletableDeferred<String?>>()

    private fun isRemoteUri(uri: String): Boolean =
        uri.startsWith("http://", true) || uri.startsWith("https://", true)

    private fun officialTermKey(cleanTitle: String, cleanArtist: String): String =
        "$cleanTitle|$cleanArtist".lowercase()

    private fun artworkKey(uri: String, title: String?, artist: String?): String {
        if (!isRemoteUri(uri)) return ""
        if (title.isNullOrBlank() || artist.isNullOrBlank()) return "raw"
        return "official|" + officialTermKey(cleanQueryPart(title), cleanQueryPart(artist))
    }

    fun getCached(
        contentUri: String?,
        targetSizePx: Int = THUMB_SIZE_PX,
        title: String? = null,
        artist: String? = null
    ): ImageBitmap? {
        if (contentUri.isNullOrBlank()) return null
        return cache.get(CacheKey(contentUri, targetSizePx, artworkKey(contentUri, title, artist)))
    }

    fun getCachedThumbnail(
        contentUri: String?,
        targetSizePx: Int = THUMB_SIZE_PX,
        title: String? = null,
        artist: String? = null
    ): ImageBitmap? = getCached(contentUri, targetSizePx, title, artist)

    fun getCachedDominantColor(contentUri: String?): Color? {
        if (contentUri.isNullOrBlank()) return null
        return dominantColorCache[contentUri]
    }

    fun isKnownMissing(
        contentUri: String?,
        targetSizePx: Int = HERO_SIZE_PX,
        title: String? = null,
        artist: String? = null
    ): Boolean {
        if (contentUri.isNullOrBlank()) return true
        if (isRemoteUri(contentUri) && (title.isNullOrBlank() || artist.isNullOrBlank())) return false
        return MissingArtworkKey(
            contentUri,
            sizeTier(targetSizePx),
            artworkKey(contentUri, title, artist)
        ) in missingArtwork
    }

    suspend fun loadArtwork(
        context: Context,
        uri: String,
        targetSizePx: Int = THUMB_SIZE_PX,
        title: String? = null,
        artist: String? = null
    ): ImageBitmap? {
        val artKey = artworkKey(uri, title, artist)
        val key = CacheKey(uri, targetSizePx, artKey)
        cache.get(key)?.let { return it }
        val missingKey = MissingArtworkKey(uri, sizeTier(targetSizePx), artKey)
        if (missingKey in missingArtwork) return null

        val appContext = context.applicationContext
        return withContext(Dispatchers.IO) {
            thumbnailDecodeSemaphore.withPermit {
                cache.get(key)?.let { return@withPermit it }
                if (missingKey in missingArtwork) return@withPermit null
                currentCoroutineContext().ensureActive()

                val bitmap = decodeArtwork(appContext, uri, targetSizePx, title, artist)
                currentCoroutineContext().ensureActive()
                if (bitmap != null) {
                    val imageBitmap = bitmap.asImageBitmap()
                    cache.put(key, imageBitmap)
                    imageBitmap
                } else {
                    missingArtwork.add(missingKey)
                    null
                }
            }
        }
    }

    suspend fun loadThumbnail(
        context: Context,
        contentUri: String,
        targetSizePx: Int = THUMB_SIZE_PX,
        title: String? = null,
        artist: String? = null
    ): ImageBitmap? = loadArtwork(context, contentUri, targetSizePx, title, artist)

    private fun sizeTier(targetSizePx: Int): Int =
        if (targetSizePx >= HERO_SIZE_PX) HERO_SIZE_PX else THUMB_SIZE_PX

    suspend fun extractDominantColor(
        contentUri: String,
        imageBitmap: ImageBitmap?,
        fallback: Color
    ): Color {
        dominantColorCache[contentUri]?.let { return it }
        if (imageBitmap == null) return fallback
        return withContext(Dispatchers.Default) {
            dominantColorCache[contentUri]?.let { return@withContext it }
            val androidBitmap = runCatching { imageBitmap.asAndroidBitmap() }.getOrNull()
                ?: return@withContext fallback
            val color = DominantColorExtractor.extract(androidBitmap, fallback)
            dominantColorCache[contentUri] = color
            color
        }
    }

    private suspend fun decodeArtwork(
        context: Context,
        contentUri: String,
        targetSizePx: Int,
        title: String? = null,
        artist: String? = null
    ): Bitmap? {
        val uri = runCatching { Uri.parse(contentUri) }.getOrNull() ?: return null
        if (uri.scheme.equals("http", ignoreCase = true) || uri.scheme.equals("https", ignoreCase = true)) {
            return decodeRemoteArtwork(contentUri, targetSizePx, title, artist)
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme == null || scheme == "file") {
            decodeFileArtwork(uri.path ?: contentUri, targetSizePx)?.let { return it }
        }
        val preferEmbedded = targetSizePx >= HERO_SIZE_PX

        if (preferEmbedded) {
            decodeEmbeddedPicture(context, uri, targetSizePx)?.let { return it }
            return decodeSystemThumbnail(context, uri, targetSizePx)
        }

        decodeSystemThumbnail(context, uri, targetSizePx)?.let { return it }
        return decodeEmbeddedPicture(context, uri, targetSizePx)
    }

    private suspend fun decodeRemoteArtwork(
        url: String,
        targetSizePx: Int,
        title: String?,
        artist: String?
    ): Bitmap? {
        if (!title.isNullOrBlank() && !artist.isNullOrBlank()) {
            val cleanTitle = cleanQueryPart(title)
            val cleanArtist = cleanQueryPart(artist)
            resolveOfficialArtworkCached(cleanTitle, cleanArtist)?.let { official ->
                decodeUrlBytes(official, targetSizePx)?.let { return it }
            }
        }
        return decodeUrlBytes(url, targetSizePx)
    }

    private suspend fun resolveOfficialArtworkCached(cleanTitle: String, cleanArtist: String): String? {
        val termKey = officialTermKey(cleanTitle, cleanArtist)
        officialArtworkUrlCache[termKey]?.let { return it }
        if (termKey in officialArtworkMisses) return null
        val pending = CompletableDeferred<String?>()
        val existing = officialLookupsInFlight.putIfAbsent(termKey, pending)
        if (existing != null) {
            val url = existing.await() ?: return null
            return officialArtworkUrlCache[termKey] ?: url
        }
        var resolved: String? = null
        try {
            currentCoroutineContext().ensureActive()
            resolved = resolveOfficialArtworkUrl(cleanTitle, cleanArtist)
            if (resolved != null) officialArtworkUrlCache[termKey] = resolved else officialArtworkMisses.add(termKey)
        } finally {
            officialLookupsInFlight.remove(termKey, pending)
            pending.complete(resolved)
        }
        return resolved
    }

    private fun decodeUrlBytes(url: String, targetSizePx: Int): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 6_000
            connection.readTimeout = 8_000
            connection.setRequestProperty("User-Agent", ITUNES_USER_AGENT)
            if (connection.responseCode !in 200..299) return null
            connection.inputStream.use { decodeSampledByteArray(it.readBytes(), targetSizePx, targetSizePx) }
        } catch (_: Throwable) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun resolveOfficialArtworkUrl(cleanTitle: String, cleanArtist: String): String? {
        return runCatching {
            val term = listOf(cleanTitle, cleanArtist).filter { it.isNotBlank() }.joinToString(" ")
            if (term.isBlank()) return@runCatching null

            val encoded = URLEncoder.encode(term, "UTF-8")
            val searchUrl = "https://itunes.apple.com/search?term=$encoded&entity=song&limit=1"
            val json = fetchText(searchUrl, ITUNES_CONNECT_TIMEOUT_MS, ITUNES_READ_TIMEOUT_MS) ?: return@runCatching null
            val results = JSONObject(json).optJSONArray("results") ?: return@runCatching null
            if (results.length() == 0) return@runCatching null
            val artworkUrl = results.getJSONObject(0).optString("artworkUrl100")
            upgradeArtworkUrl(artworkUrl)
        }.getOrNull()
    }

    private fun fetchText(url: String, connectTimeoutMs: Int, readTimeoutMs: Int): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.setRequestProperty("User-Agent", ITUNES_USER_AGENT)
            connection.setRequestProperty("Accept", "application/json")
            if (connection.responseCode !in 200..299) return null
            connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } catch (_: Throwable) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    internal fun cleanQueryPart(raw: String): String {
        val text = raw
            .replace(Regex("""\s*[\(\[](?:feat\.?|ft\.?|featuring)[^\)\]]*[\)\]]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\b(?:feat\.?|ft\.?|featuring)\b.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*[\(\[](?:official|lyrics?|remastered?|audio|video|mono|sped\s+up|slowed)[^\)\]]*[\)\]]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return text.ifEmpty { raw.trim() }
    }

    internal fun upgradeArtworkUrl(artworkUrl100: String?): String? {
        val raw = artworkUrl100?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return if (raw.contains("/100x100bb")) raw.replace("/100x100bb", "/600x600bb") else raw
    }

    private fun decodeFileArtwork(path: String, targetSizePx: Int): Bitmap? {
        val file = File(path)
        if (!file.isFile || file.length() <= 0L) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            val options = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, targetSizePx, targetSizePx)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, options)
        }.getOrNull()
    }

    private fun decodeSystemThumbnail(context: Context, uri: Uri, targetSizePx: Int): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching {
            context.contentResolver.loadThumbnail(uri, Size(targetSizePx, targetSizePx), null)
        }.getOrNull()
    }

    private fun decodeEmbeddedPicture(context: Context, uri: Uri, targetSizePx: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val bytes = retriever.embeddedPicture ?: return null
            decodeSampledByteArray(bytes, targetSizePx, targetSizePx)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun decodeSampledByteArray(bytes: ByteArray, reqWidth: Int, reqHeight: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, reqWidth, reqHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    internal fun calculateInSampleSize(width: Int, height: Int, reqWidth: Int, reqHeight: Int): Int {
        var inSampleSize = 1
        while (width / inSampleSize > reqWidth || height / inSampleSize > reqHeight) {
            inSampleSize *= 2
        }
        return inSampleSize.coerceAtLeast(1)
    }
}

object DominantColorExtractor {
    private const val SAMPLE_SIZE = 24
    private const val BUCKET_COUNT = 24

    fun extract(source: Bitmap, fallback: Color): Color {
        if (source.isRecycled || source.width <= 0 || source.height <= 0) return fallback

        val scaled = Bitmap.createScaledBitmap(source, SAMPLE_SIZE, SAMPLE_SIZE, true)
        val readable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            scaled.config == Bitmap.Config.HARDWARE
        ) {
            scaled.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            scaled
        }

        val pixels = IntArray(readable.width * readable.height)
        try {
            readable.getPixels(pixels, 0, readable.width, 0, 0, readable.width, readable.height)
        } catch (_: Throwable) {
            return fallback
        } finally {
            if (readable !== scaled && !readable.isRecycled) readable.recycle()
            if (scaled !== source && !scaled.isRecycled) scaled.recycle()
        }

        return extractFromPixels(pixels, fallback)
    }

    internal fun extractFromPixels(pixels: IntArray, fallback: Color): Color {
        val weights = FloatArray(BUCKET_COUNT)
        val rSums = FloatArray(BUCKET_COUNT)
        val gSums = FloatArray(BUCKET_COUNT)
        val bSums = FloatArray(BUCKET_COUNT)

        for (argb in pixels) {
            val a = (argb ushr 24) and 0xFF
            if (a < 128) continue

            val r = ((argb ushr 16) and 0xFF) / 255f
            val g = ((argb ushr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f

            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            val delta = max - min
            val v = max
            val s = if (max > 0f) delta / max else 0f

            if (v < 0.14f || (v > 0.94f && s < 0.18f) || s < 0.22f) continue

            val h = computeHue(r, g, b, max, delta)
            val bucket = ((h / (360f / BUCKET_COUNT)).toInt()).coerceIn(0, BUCKET_COUNT - 1)
            val weight = s * (0.5f + 0.5f * v)

            weights[bucket] += weight
            rSums[bucket] += r * weight
            gSums[bucket] += g * weight
            bSums[bucket] += b * weight
        }

        var bestBucket = -1
        var bestWeight = 0f
        for (i in 0 until BUCKET_COUNT) {
            if (weights[i] > bestWeight) {
                bestWeight = weights[i]
                bestBucket = i
            }
        }
        if (bestBucket < 0 || bestWeight <= 0f) return fallback

        val avgR = (rSums[bestBucket] / bestWeight).coerceIn(0f, 1f)
        val avgG = (gSums[bestBucket] / bestWeight).coerceIn(0f, 1f)
        val avgB = (bSums[bestBucket] / bestWeight).coerceIn(0f, 1f)

        val max = maxOf(avgR, avgG, avgB)
        val min = minOf(avgR, avgG, avgB)
        val delta = max - min
        val h = computeHue(avgR, avgG, avgB, max, delta)
        val s = (if (max > 0f) delta / max else 0f).coerceIn(0.35f, 0.72f)
        val v = max.coerceIn(0.20f, 0.40f)

        return hsvToColor(h, s, v)
    }

    private fun computeHue(r: Float, g: Float, b: Float, max: Float, delta: Float): Float {
        if (delta <= 0f) return 0f
        val raw = when (max) {
            r -> ((g - b) / delta) % 6f
            g -> (b - r) / delta + 2f
            else -> (r - g) / delta + 4f
        } * 60f
        return if (raw < 0f) raw + 360f else raw
    }

    private fun hsvToColor(h: Float, s: Float, v: Float): Color {
        val c = v * s
        val x = c * (1f - kotlin.math.abs(((h / 60f) % 2f) - 1f))
        val m = v - c
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return Color(
            red = (r1 + m).coerceIn(0f, 1f),
            green = (g1 + m).coerceIn(0f, 1f),
            blue = (b1 + m).coerceIn(0f, 1f),
            alpha = 1f
        )
    }
}

@Composable
fun AlbumArtTile(
    contentUri: String?,
    size: Dp,
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
    targetSizePx: Int = AlbumArtLoader.THUMB_SIZE_PX,
    filterQuality: FilterQuality = FilterQuality.Low,
    title: String? = null,
    artist: String? = null
) {
    val context = LocalContext.current
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val initialBitmap = AlbumArtLoader.getCachedThumbnail(contentUri, targetSizePx)

    val bitmap by produceState(initialValue = initialBitmap, key1 = contentUri, key2 = targetSizePx, key3 = "$title|$artist") {
        if (contentUri.isNullOrBlank()) {
            value = null
            return@produceState
        }
        val cached = AlbumArtLoader.getCachedThumbnail(contentUri, targetSizePx)
        if (cached != null) {
            value = cached
            return@produceState
        }
        if (AlbumArtLoader.isKnownMissing(contentUri, targetSizePx)) {
            value = null
            return@produceState
        }
        value = AlbumArtLoader.loadArtwork(context, contentUri, targetSizePx, title, artist)
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(Color(0xFF1D222E))
            .border(0.5.dp, Color.White.copy(alpha = 0.08f), shape),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = filterQuality,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = LiquidGlassIcons.MusicNote,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.42f),
                modifier = Modifier.size(size * 0.46f)
            )
        }
    }
}
