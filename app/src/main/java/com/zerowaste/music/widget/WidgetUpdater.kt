package com.zerowaste.music.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.abs
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.media3.common.Player
import com.zerowaste.music.MainActivity
import com.zerowaste.music.R
import com.zerowaste.music.data.online.OnlineQueryParser
import com.zerowaste.music.ui.AlbumArtLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

object WidgetUpdater {
    const val ACTION_PLAY_PAUSE = "com.zerowaste.music.widget.ACTION_PLAY_PAUSE"
    const val ACTION_PREV = "com.zerowaste.music.widget.ACTION_PREV"
    const val ACTION_NEXT = "com.zerowaste.music.widget.ACTION_NEXT"

    private const val IDLE_TITLE = "ZeroWaste Music"
    private const val IDLE_ARTIST = "Tap to play"
    private const val MAX_ART_PX = 256
    private const val PIXEL_GRID = 32
    private const val QUANT_STEP = 16f
    private const val SATURATION_BOOST = 1.12f
    private const val CORNER_RADIUS_RATIO = 0.20f
    private const val GLASS_WIDTH_PX = 320
    private const val GLASS_HEIGHT_PX = 160
    private const val GLASS_CORNER_RADIUS_PX = 28f
    private const val GLASS_STROKE_PX = 1.5f
    private const val DEFAULT_GLASS_ACCENT = 0xB4C0D2
    private const val REQ_OPEN_APP = 100
    private const val REQ_PREV = 101
    private const val REQ_PLAY_PAUSE = 102
    private const val REQ_NEXT = 103

    private data class WidgetArtAssets(
        val pixelArt: Bitmap,
        val glassBackground: Bitmap
    )

    private data class WidgetState(
        val title: String,
        val artist: String,
        val isPlaying: Boolean,
        val artworkUri: String?,
        val fallbackArtworkUri: String?,
        val isOnline: Boolean
    ) {
        val artKey: String?
            get() = artworkUri?.let { "$it|${fallbackArtworkUri.orEmpty()}|$isOnline|$title|$artist" }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var lastState: WidgetState? = null

    @Volatile
    private var lastArtKey: String? = null

    @Volatile
    private var lastArtAssets: WidgetArtAssets? = null

    private var artJob: Job? = null

    fun updateFromPlayer(context: Context, player: Player) {
        val appContext = context.applicationContext
        val mediaItem = player.currentMediaItem
        if (mediaItem == null) {
            resetToIdle(appContext)
            return
        }

        val metadata = mediaItem.mediaMetadata
        val isOnline = mediaItem.mediaId.startsWith("yt:", ignoreCase = true) ||
            metadata.extras?.getBoolean("is_online", false) == true
        val rawTitle = metadata.title?.toString()?.trim().orEmpty()
        val rawArtist = metadata.artist?.toString()?.trim().orEmpty()
        val displayTitle = when {
            rawTitle.isEmpty() -> IDLE_TITLE
            isOnline -> OnlineQueryParser.cleanDisplayTitle(rawTitle, rawArtist)
            else -> rawTitle
        }
        val displayArtist = rawArtist.ifEmpty { IDLE_ARTIST }
        val localUri = mediaItem.localConfiguration?.uri?.toString()
            ?.takeIf { !isOnline && it.isNotBlank() }
        val metadataArtUri = metadata.artworkUri?.toString()?.takeIf { it.isNotBlank() }
        val artworkUri = metadataArtUri ?: localUri
        val fallbackArtworkUri = localUri?.takeIf { it != artworkUri }

        val state = WidgetState(
            title = displayTitle,
            artist = displayArtist,
            isPlaying = player.isPlaying,
            artworkUri = artworkUri,
            fallbackArtworkUri = fallbackArtworkUri,
            isOnline = isOnline
        )
        applyState(appContext, state)
    }

    fun refreshCurrent(context: Context) {
        val appContext = context.applicationContext
        val state = lastState
        if (state == null) {
            pushIdle(appContext)
        } else {
            applyState(appContext, state)
        }
    }

    fun resetToIdle(context: Context) {
        val appContext = context.applicationContext
        artJob?.cancel()
        artJob = null
        lastState = null
        lastArtKey = null
        lastArtAssets = null
        pushIdle(appContext)
    }

    private fun pushIdle(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = widgetIds(context, manager)
        if (ids.isEmpty()) return

        val views = buildBaseViews(
            context = context,
            title = IDLE_TITLE,
            artist = IDLE_ARTIST,
            isPlaying = false
        )
        applyIdleVisuals(views)
        manager.updateAppWidget(ids, views)
    }

    private fun applyState(context: Context, state: WidgetState) {
        lastState = state
        val manager = AppWidgetManager.getInstance(context)
        val ids = widgetIds(context, manager)
        if (ids.isEmpty()) return

        val views = buildBaseViews(
            context = context,
            title = state.title,
            artist = state.artist,
            isPlaying = state.isPlaying
        )

        val artworkUri = state.artworkUri
        val artKey = state.artKey
        if (artworkUri == null || artKey == null) {
            artJob?.cancel()
            artJob = null
            lastArtKey = null
            lastArtAssets = null
            applyIdleVisuals(views)
            manager.updateAppWidget(ids, views)
            return
        }

        val existing = lastArtAssets
        if (artKey == lastArtKey &&
            existing != null &&
            !existing.pixelArt.isRecycled &&
            !existing.glassBackground.isRecycled
        ) {
            applyArtVisuals(views, existing)
            manager.updateAppWidget(ids, views)
            return
        }

        val artTitle = if (state.isOnline) state.title else null
        val artArtist = if (state.isOnline) state.artist else null
        val cached = AlbumArtLoader.getCached(
            contentUri = artworkUri,
            targetSizePx = MAX_ART_PX,
            title = artTitle,
            artist = artArtist
        ) ?: state.fallbackArtworkUri?.let { fallbackUri ->
            AlbumArtLoader.getCached(
                contentUri = fallbackUri,
                targetSizePx = MAX_ART_PX,
                title = null,
                artist = null
            )
        }
        if (cached != null) {
            val assets = runCatching {
                createWidgetArtAssets(cached.asAndroidBitmap(), MAX_ART_PX)
            }.getOrNull()
            if (assets != null) {
                lastArtKey = artKey
                lastArtAssets = assets
                applyArtVisuals(views, assets)
                manager.updateAppWidget(ids, views)
                return
            }
        }

        applyIdleVisuals(views)
        manager.updateAppWidget(ids, views)

        val fallbackUri = state.fallbackArtworkUri
        artJob?.cancel()
        artJob = scope.launch {
            val loaded = runCatching {
                AlbumArtLoader.loadArtwork(
                    context = context,
                    uri = artworkUri,
                    targetSizePx = MAX_ART_PX,
                    title = artTitle,
                    artist = artArtist
                )
            }.getOrNull() ?: fallbackUri?.let { uri ->
                runCatching {
                    AlbumArtLoader.loadArtwork(
                        context = context,
                        uri = uri,
                        targetSizePx = MAX_ART_PX,
                        title = null,
                        artist = null
                    )
                }.getOrNull()
            } ?: return@launch

            val assets = runCatching {
                createWidgetArtAssets(loaded.asAndroidBitmap(), MAX_ART_PX)
            }.getOrNull() ?: return@launch

            val current = lastState ?: return@launch
            if (current.artKey != artKey) return@launch

            lastArtKey = artKey
            lastArtAssets = assets

            val latestIds = widgetIds(context, manager)
            if (latestIds.isEmpty()) return@launch
            val updatedViews = buildBaseViews(
                context = context,
                title = current.title,
                artist = current.artist,
                isPlaying = current.isPlaying
            )
            applyArtVisuals(updatedViews, assets)
            manager.updateAppWidget(latestIds, updatedViews)
        }
    }

    private fun applyIdleVisuals(views: RemoteViews) {
        views.setImageViewResource(R.id.widget_glass_bg, R.drawable.bg_widget_water_glass)
        views.setImageViewResource(R.id.widget_album_art, R.drawable.ic_pixel_cat_headphones)
        views.setViewVisibility(R.id.widget_mascot_badge, View.GONE)
    }

    private fun applyArtVisuals(views: RemoteViews, assets: WidgetArtAssets) {
        views.setImageViewBitmap(R.id.widget_glass_bg, assets.glassBackground)
        views.setImageViewBitmap(R.id.widget_album_art, assets.pixelArt)
        views.setViewVisibility(R.id.widget_mascot_badge, View.VISIBLE)
    }

    private fun buildBaseViews(
        context: Context,
        title: String,
        artist: String,
        isPlaying: Boolean
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_music_player)
        views.setTextViewText(R.id.widget_title, title)
        views.setTextViewText(R.id.widget_artist, artist)
        views.setImageViewResource(
            R.id.widget_btn_play_pause,
            if (isPlaying) R.drawable.ic_pixel_pause else R.drawable.ic_pixel_play
        )

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            REQ_OPEN_APP,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, openPendingIntent)
        views.setOnClickPendingIntent(R.id.widget_btn_prev, actionPendingIntent(context, ACTION_PREV, REQ_PREV))
        views.setOnClickPendingIntent(R.id.widget_btn_play_pause, actionPendingIntent(context, ACTION_PLAY_PAUSE, REQ_PLAY_PAUSE))
        views.setOnClickPendingIntent(R.id.widget_btn_next, actionPendingIntent(context, ACTION_NEXT, REQ_NEXT))
        return views
    }

    private fun actionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, ZeroWasteMusicWidgetProvider::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun widgetIds(context: Context, manager: AppWidgetManager): IntArray {
        val component = ComponentName(context, ZeroWasteMusicWidgetProvider::class.java)
        return manager.getAppWidgetIds(component)
    }

    private fun createWidgetArtAssets(source: Bitmap, outPx: Int): WidgetArtAssets? {
        if (source.isRecycled || source.width <= 0 || source.height <= 0) return null
        val readable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            source.config == Bitmap.Config.HARDWARE
        ) {
            source.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            source
        }

        val small = Bitmap.createBitmap(PIXEL_GRID, PIXEL_GRID, Bitmap.Config.ARGB_8888)
        var upscaled: Bitmap? = null
        try {
            val cropSize = minOf(readable.width, readable.height)
            val left = (readable.width - cropSize) / 2
            val top = (readable.height - cropSize) / 2
            val srcRect = Rect(left, top, left + cropSize, top + cropSize)
            val dstRect = Rect(0, 0, PIXEL_GRID, PIXEL_GRID)

            Canvas(small).drawBitmap(
                readable,
                srcRect,
                dstRect,
                Paint(Paint.FILTER_BITMAP_FLAG)
            )

            val pixels = IntArray(PIXEL_GRID * PIXEL_GRID)
            small.getPixels(pixels, 0, PIXEL_GRID, 0, 0, PIXEL_GRID, PIXEL_GRID)
            val dominantColor = extractDominantColor(pixels)

            for (i in pixels.indices) {
                val argb = pixels[i]
                val a = (argb ushr 24) and 0xFF
                var r = ((argb ushr 16) and 0xFF).toFloat()
                var g = ((argb ushr 8) and 0xFF).toFloat()
                var b = (argb and 0xFF).toFloat()

                val luma = 0.299f * r + 0.587f * g + 0.114f * b
                r = (luma + (r - luma) * SATURATION_BOOST).coerceIn(0f, 255f)
                g = (luma + (g - luma) * SATURATION_BOOST).coerceIn(0f, 255f)
                b = (luma + (b - luma) * SATURATION_BOOST).coerceIn(0f, 255f)

                val qr = quantizeChannel(r)
                val qg = quantizeChannel(g)
                val qb = quantizeChannel(b)
                pixels[i] = (a shl 24) or (qr shl 16) or (qg shl 8) or qb
            }
            small.setPixels(pixels, 0, PIXEL_GRID, 0, 0, PIXEL_GRID, PIXEL_GRID)

            upscaled = Bitmap.createScaledBitmap(small, outPx, outPx, false)
            val pixelArt = Bitmap.createBitmap(outPx, outPx, Bitmap.Config.ARGB_8888)
            val artPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = BitmapShader(upscaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
            val radius = outPx * CORNER_RADIUS_RATIO
            Canvas(pixelArt).drawRoundRect(
                RectF(0f, 0f, outPx.toFloat(), outPx.toFloat()),
                radius,
                radius,
                artPaint
            )

            val glassBackground = createGlassBackgroundBitmap(dominantColor)
            return WidgetArtAssets(pixelArt = pixelArt, glassBackground = glassBackground)
        } finally {
            if (readable !== source && !readable.isRecycled) readable.recycle()
            if (!small.isRecycled) small.recycle()
            if (upscaled != null && upscaled !== small && !upscaled.isRecycled) upscaled.recycle()
        }
    }

    private fun extractDominantColor(pixels: IntArray): Int {
        val hsv = FloatArray(3)
        var sumR = 0f
        var sumG = 0f
        var sumB = 0f
        var totalWeight = 0f

        for (argb in pixels) {
            if (((argb ushr 24) and 0xFF) < 128) continue
            Color.colorToHSV(argb, hsv)
            val s = hsv[1]
            val v = hsv[2]
            if (v < 0.12f || (s < 0.08f && v > 0.90f)) continue

            val weight = (0.15f + s * 1.4f) * (0.25f + (1f - abs(v - 0.58f)) * 0.75f)
            sumR += ((argb ushr 16) and 0xFF) * weight
            sumG += ((argb ushr 8) and 0xFF) * weight
            sumB += (argb and 0xFF) * weight
            totalWeight += weight
        }

        if (totalWeight <= 0.001f) {
            return Color.rgb(
                (DEFAULT_GLASS_ACCENT ushr 16) and 0xFF,
                (DEFAULT_GLASS_ACCENT ushr 8) and 0xFF,
                DEFAULT_GLASS_ACCENT and 0xFF
            )
        }

        val avgColor = Color.rgb(
            (sumR / totalWeight).roundToInt().coerceIn(0, 255),
            (sumG / totalWeight).roundToInt().coerceIn(0, 255),
            (sumB / totalWeight).roundToInt().coerceIn(0, 255)
        )
        Color.colorToHSV(avgColor, hsv)
        hsv[1] = hsv[1].coerceAtMost(0.72f)
        hsv[2] = hsv[2].coerceIn(0.45f, 0.92f)
        return Color.HSVToColor(hsv)
    }

    private fun createGlassBackgroundBitmap(accentColor: Int): Bitmap {
        val w = GLASS_WIDTH_PX.toFloat()
        val h = GLASS_HEIGHT_PX.toFloat()
        val output = Bitmap.createBitmap(GLASS_WIDTH_PX, GLASS_HEIGHT_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val rect = RectF(0f, 0f, w, h)
        val radius = GLASS_CORNER_RADIUS_PX
        val r = Color.red(accentColor)
        val g = Color.green(accentColor)
        val b = Color.blue(accentColor)

        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(0x22, 0x0B, 0x10, 0x20)
        }
        canvas.drawRoundRect(rect, radius, radius, basePaint)

        val ambientPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.20f,
                h * 0.42f,
                w * 0.72f,
                intArrayOf(
                    Color.argb(0x45, r, g, b),
                    Color.argb(0x1C, r, g, b),
                    Color.argb(0x00, r, g, b)
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, radius, radius, ambientPaint)

        val sheenTop = blendTowardWhite(r, g, b, 0.22f, 0x42)
        val sheenMid = blendTowardWhite(r, g, b, 0.35f, 0x16)
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                0f,
                h * 0.52f,
                intArrayOf(sheenTop, sheenMid, Color.TRANSPARENT),
                floatArrayOf(0f, 0.38f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, radius, radius, sheenPaint)

        val halfStroke = GLASS_STROKE_PX * 0.5f
        val strokeRect = RectF(halfStroke, halfStroke, w - halfStroke, h - halfStroke)
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = GLASS_STROKE_PX
            shader = LinearGradient(
                0f,
                0f,
                w,
                h,
                intArrayOf(
                    blendTowardWhite(r, g, b, 0.28f, 0xA0),
                    Color.argb(0x4A, 0xFF, 0xFF, 0xFF),
                    blendTowardWhite(r, g, b, 0.15f, 0x30)
                ),
                floatArrayOf(0f, 0.50f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(strokeRect, radius - halfStroke, radius - halfStroke, rimPaint)
        return output
    }

    private fun blendTowardWhite(r: Int, g: Int, b: Int, tintAmount: Float, alpha: Int): Int {
        val inv = 1f - tintAmount
        return Color.argb(
            alpha.coerceIn(0, 255),
            (255f * inv + r * tintAmount).roundToInt().coerceIn(0, 255),
            (255f * inv + g * tintAmount).roundToInt().coerceIn(0, 255),
            (255f * inv + b * tintAmount).roundToInt().coerceIn(0, 255)
        )
    }

    private fun quantizeChannel(value: Float): Int =
        ((value / QUANT_STEP).roundToInt() * QUANT_STEP.toInt()).coerceIn(0, 255)
}