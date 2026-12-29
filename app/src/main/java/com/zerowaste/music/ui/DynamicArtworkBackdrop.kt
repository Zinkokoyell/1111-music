package com.zerowaste.music.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

data class DynamicArtworkPalette(
    val dominant: Color,
    val vibrant: Color,
    val muted: Color,
    val isFallback: Boolean
)

object DynamicArtworkColors {
    const val FADE_START = 0.34f
    const val FADE_END = 0.66f
    private const val HUE_BINS = 16
    private const val BIN_WIDTH_DEG = 360f / HUE_BINS
    private const val MIN_SECONDARY_HUE_GAP = 35f
    private const val MIN_CHROMATIC_RATIO = 0.03f

    val Amoled = Color(0xFF000000)
    val FallbackDark = Color(0xFF1F2630)
    val FallbackVibrant = Color(0xFF2D3745)
    val FallbackMuted = Color(0xFF11151B)
    val Fallback = DynamicArtworkPalette(FallbackDark, FallbackVibrant, FallbackMuted, isFallback = true)

    fun hsvOf(color: Color): FloatArray {
        val r = color.red
        val g = color.green
        val b = color.blue
        val mx = maxOf(r, g, b)
        val mn = minOf(r, g, b)
        val d = mx - mn
        val h = when {
            d <= 1e-6f -> 0f
            mx == r -> 60f * (((g - b) / d) % 6f)
            mx == g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }.let { if (it < 0f) it + 360f else it }
        val s = if (mx <= 0f) 0f else d / mx
        return floatArrayOf(h, s, mx)
    }

    private fun fromHsv(h: Float, s: Float, v: Float): Color {
        val hue = ((h % 360f) + 360f) % 360f
        val hh = hue / 60f
        val sat = s.coerceIn(0f, 1f)
        val value = v.coerceIn(0f, 1f)
        val c = value * sat
        val x = c * (1f - abs(hh % 2f - 1f))
        val m = value - c
        val (r, g, b) = when (hh.toInt().coerceIn(0, 5)) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return Color(r + m, g + m, b + m, 1f)
    }

    fun shift(color: Color, hueShift: Float, saturation: Float, value: Float): Color {
        val hsv = hsvOf(color)
        return fromHsv(hsv[0] + hueShift, saturation, value)
    }

    fun toneMapOrb(h: Float, s: Float, v: Float, colorBuilder: (Float, Float, Float) -> Color = ::fromHsv): Color =
        colorBuilder(h, s.coerceIn(0.50f, 0.88f), v.coerceIn(0.30f, 0.48f))

    fun toneMapOrb(color: Color): Color {
        val hsv = hsvOf(color)
        return toneMapOrb(hsv[0], hsv[1], hsv[2])
    }

    fun toneMapDeepBase(h: Float, s: Float, v: Float, colorBuilder: (Float, Float, Float) -> Color = ::fromHsv): Color =
        colorBuilder(h, s.coerceIn(0.35f, 0.72f), v.coerceIn(0.08f, 0.14f))

    fun hueDistance(a: Float, b: Float): Float =
        abs(a - b).let { if (it > 180f) 360f - it else it }

    fun hueOf(color: Color): Float = hsvOf(color)[0]

    fun extract(
        pixels: IntArray,
        toHsv: (Int, FloatArray) -> Unit = { argb, out ->
            val hsv = hsvOf(
                Color(
                    ((argb ushr 16) and 0xFF) / 255f,
                    ((argb ushr 8) and 0xFF) / 255f,
                    (argb and 0xFF) / 255f,
                    1f
                )
            )
            out[0] = hsv[0]
            out[1] = hsv[1]
            out[2] = hsv[2]
        },
        toColor: (Float, Float, Float) -> Color = ::fromHsv
    ): DynamicArtworkPalette {
        if (pixels.isEmpty()) return Fallback
        val binScore = FloatArray(HUE_BINS)
        val binSin = FloatArray(HUE_BINS)
        val binCos = FloatArray(HUE_BINS)
        val binSat = FloatArray(HUE_BINS)
        val binVal = FloatArray(HUE_BINS)
        val hsv = FloatArray(3)
        var opaqueCount = 0
        var chromaticCount = 0

        for (argb in pixels) {
            if ((argb ushr 24) < 128) continue
            opaqueCount++
            toHsv(argb, hsv)
            val h = ((hsv[0] % 360f) + 360f) % 360f
            val s = hsv[1]
            val v = hsv[2]
            if (s < 0.18f || v < 0.12f || (v > 0.93f && s < 0.25f)) continue
            chromaticCount++
            val bin = (h / BIN_WIDTH_DEG).toInt().coerceIn(0, HUE_BINS - 1)
            val score = (s * s) * (0.4f + 0.6f * v)
            val rad = Math.toRadians(h.toDouble())
            binScore[bin] += score
            binSin[bin] += (sin(rad) * score).toFloat()
            binCos[bin] += (cos(rad) * score).toFloat()
            binSat[bin] += s * score
            binVal[bin] += v * score
        }

        if (opaqueCount == 0 || chromaticCount.toFloat() / opaqueCount < MIN_CHROMATIC_RATIO) {
            return Fallback
        }

        fun meanHsv(bin: Int): FloatArray {
            val w = binScore[bin].coerceAtLeast(1e-6f)
            val meanH = Math.toDegrees(atan2(binSin[bin].toDouble(), binCos[bin].toDouble())).toFloat()
                .let { if (it < 0f) it + 360f else it }
            return floatArrayOf(meanH, binSat[bin] / w, binVal[bin] / w)
        }

        var primaryBin = -1
        var primaryBest = 0f
        for (i in 0 until HUE_BINS) {
            if (binScore[i] > primaryBest) {
                primaryBest = binScore[i]
                primaryBin = i
            }
        }
        if (primaryBin < 0) return Fallback

        val primaryHsv = meanHsv(primaryBin)
        var secondaryBin = -1
        var secondaryBest = 0f
        for (i in 0 until HUE_BINS) {
            val w = binScore[i]
            if (w <= secondaryBest) continue
            val candidateHsv = meanHsv(i)
            if (hueDistance(candidateHsv[0], primaryHsv[0]) < MIN_SECONDARY_HUE_GAP) continue
            secondaryBest = w
            secondaryBin = i
        }

        val primary = toneMapOrb(primaryHsv[0], primaryHsv[1], primaryHsv[2], toColor)
        val secondary = if (secondaryBin >= 0) {
            val secHsv = meanHsv(secondaryBin)
            toneMapOrb(secHsv[0], secHsv[1], secHsv[2], toColor)
        } else {
            toneMapOrb(primaryHsv[0] + 40f, primaryHsv[1], primaryHsv[2], toColor)
        }
        val deepBase = toneMapDeepBase(primaryHsv[0], primaryHsv[1], primaryHsv[2], toColor)
        return DynamicArtworkPalette(
            dominant = primary,
            vibrant = secondary,
            muted = deepBase,
            isFallback = false
        )
    }
}

internal object DynamicArtworkExtractor {
    private const val MAX_DIM = 48
    private val cache = object : LruCache<String, DynamicArtworkPalette>(32) {}

    fun cached(key: String): DynamicArtworkPalette? = cache.get(key)

    fun extract(key: String, image: ImageBitmap): DynamicArtworkPalette {
        cache.get(key)?.let { return it }
        val palette = runCatching { analyze(image) }.getOrNull() ?: DynamicArtworkColors.Fallback
        cache.put(key, palette)
        return palette
    }

    private fun analyze(image: ImageBitmap): DynamicArtworkPalette {
        val source = image.asAndroidBitmap()
        val sw = source.width
        val sh = source.height
        if (sw <= 0 || sh <= 0) return DynamicArtworkColors.Fallback
        val scale = MAX_DIM.toFloat() / max(sw, sh)
        val dw = (sw * scale).toInt().coerceIn(1, MAX_DIM)
        val dh = (sh * scale).toInt().coerceIn(1, MAX_DIM)
        val scaled = if (sw > MAX_DIM || sh > MAX_DIM) Bitmap.createScaledBitmap(source, dw, dh, true) else source
        return try {
            val readable = if (scaled.config == Bitmap.Config.HARDWARE && !scaled.isRecycled) {
                scaled.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                scaled
            }
            if (readable == null) return DynamicArtworkColors.Fallback
            try {
                val w = readable.width
                val h = readable.height
                val pixels = IntArray(w * h)
                readable.getPixels(pixels, 0, w, 0, 0, w, h)
                val scratch = FloatArray(3)
                DynamicArtworkColors.extract(
                    pixels = pixels,
                    toHsv = { argb, out -> AndroidColor.colorToHSV(argb, out) },
                    toColor = { hue, sat, value ->
                        scratch[0] = ((hue % 360f) + 360f) % 360f
                        scratch[1] = sat.coerceIn(0f, 1f)
                        scratch[2] = value.coerceIn(0f, 1f)
                        Color(AndroidColor.HSVToColor(scratch))
                    }
                )
            } finally {
                if (readable !== scaled && !readable.isRecycled) readable.recycle()
            }
        } finally {
            if (scaled !== source && !scaled.isRecycled) scaled.recycle()
        }
    }
}

@Composable
fun DynamicArtworkBackdrop(
    artworkModel: Any?,
    isPlaying: Boolean,
    isVisible: Boolean,
    modifier: Modifier = Modifier,
    artworkKey: String? = null,
    title: String = "",
    artist: String = "",
    content: @Composable BoxScope.(DynamicArtworkPalette) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val directBitmap: ImageBitmap? = remember(artworkModel) {
        when (artworkModel) {
            is ImageBitmap -> artworkModel
            is Bitmap -> artworkModel.takeIf { !it.isRecycled }?.asImageBitmap()
            else -> null
        }
    }
    val uriModel = artworkModel as? String
    val artwork by produceState<ImageBitmap?>(
        initialValue = directBitmap ?: uriModel?.takeIf(String::isNotBlank)?.let {
            AlbumArtLoader.getCached(it, AlbumArtLoader.HERO_SIZE_PX)
        },
        key1 = artworkModel
    ) {
        value = when {
            directBitmap != null -> directBitmap
            uriModel.isNullOrBlank() -> null
            else -> AlbumArtLoader.getCached(uriModel, AlbumArtLoader.HERO_SIZE_PX)
                ?: if (AlbumArtLoader.isKnownMissing(uriModel)) null
                else AlbumArtLoader.loadArtwork(
                    context = context.applicationContext,
                    uri = uriModel,
                    targetSizePx = AlbumArtLoader.HERO_SIZE_PX,
                    title = title,
                    artist = artist
                )
        }
    }

    val modelKey = artworkKey ?: when (val m = artworkModel) {
        null -> null
        is String -> m.takeIf { it.isNotBlank() }
        else -> "art-${System.identityHashCode(m)}"
    }
    val bitmapFace = artwork
    val cacheKey = if (modelKey != null && bitmapFace != null) {
        "$modelKey@${System.identityHashCode(bitmapFace)}"
    } else {
        null
    }
    val paletteState by produceState<DynamicArtworkPalette?>(
        initialValue = cacheKey?.let { DynamicArtworkExtractor.cached(it) },
        key1 = cacheKey,
        key2 = bitmapFace
    ) {
        val key = cacheKey
        val bmp = bitmapFace
        value = when {
            bmp == null -> DynamicArtworkColors.Fallback
            key == null -> withContext(Dispatchers.Default) {
                DynamicArtworkExtractor.extract("id-${System.identityHashCode(bmp)}", bmp)
            }
            else -> withContext(Dispatchers.Default) { DynamicArtworkExtractor.extract(key, bmp) }
        }
    }
    val targetPalette = paletteState ?: DynamicArtworkColors.Fallback
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> resumed = false
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val motionActive = isPlaying && isVisible && resumed
    val colorSpec = if (motionActive) tween<Color>(durationMillis = 750) else snap()
    val dominant by animateColorAsState(
        targetValue = targetPalette.dominant,
        animationSpec = colorSpec,
        label = "mesh-dominant"
    )
    val vibrant by animateColorAsState(
        targetValue = targetPalette.vibrant,
        animationSpec = colorSpec,
        label = "mesh-vibrant"
    )
    val muted by animateColorAsState(
        targetValue = targetPalette.muted,
        animationSpec = colorSpec,
        label = "mesh-muted"
    )
    val animatedPalette = DynamicArtworkPalette(dominant, vibrant, muted, targetPalette.isFallback)

    val motion = remember { Animatable(0f) }
    LaunchedEffect(motionActive) {
        if (motionActive) {
            motion.animateTo(
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 26_000, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse
                )
            )
        } else {
            motion.stop()
        }
    }

    Box(modifier = modifier) {
        ArtworkMeshBackdrop(
            palette = animatedPalette,
            drift = motion.value,
            modifier = Modifier.matchParentSize()
        )
        content(animatedPalette)
    }
}

@Composable
private fun ArtworkMeshBackdrop(
    palette: DynamicArtworkPalette,
    drift: Float,
    modifier: Modifier = Modifier
) {
    val primaryOrb = if (palette.isFallback) palette.dominant else DynamicArtworkColors.toneMapOrb(palette.dominant)
    val secondaryOrb = if (palette.isFallback) palette.vibrant else DynamicArtworkColors.toneMapOrb(palette.vibrant)
    val deepBase = palette.muted
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val d = drift
        drawRect(
            brush = Brush.verticalGradient(
                0f to deepBase,
                0.55f to deepBase,
                1f to DynamicArtworkColors.Amoled
            )
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(primaryOrb.copy(alpha = 0.80f), primaryOrb.copy(alpha = 0.28f), Color.Transparent),
                center = Offset(w * (0.28f + 0.16f * d), h * (0.24f + 0.08f * d)),
                radius = w * 0.92f
            )
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(secondaryOrb.copy(alpha = 0.72f), secondaryOrb.copy(alpha = 0.24f), Color.Transparent),
                center = Offset(w * (0.80f - 0.16f * d), h * (0.34f + 0.09f * d)),
                radius = w * 0.88f
            )
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(primaryOrb.copy(alpha = 0.36f), Color.Transparent),
                center = Offset(w * (0.50f + 0.10f * d), h * (0.52f - 0.06f * d)),
                radius = w * 0.80f
            )
        )
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Transparent,
                0.48f to Color.Transparent,
                0.76f to Color.Black.copy(alpha = 0.26f),
                1f to Color.Black.copy(alpha = 0.52f)
            )
        )
    }
}
