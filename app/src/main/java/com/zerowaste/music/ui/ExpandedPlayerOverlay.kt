package com.zerowaste.music.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.zerowaste.music.core.db.MusicDatabase
import com.zerowaste.music.core.db.TrackEntity
import com.zerowaste.music.core.db.TrackRowUi
import com.zerowaste.music.data.lyrics.LrcParser
import com.zerowaste.music.data.lyrics.LyricsRepository
import com.zerowaste.music.data.lyrics.LyricsResult
import com.zerowaste.music.data.online.OnlineQueryParser
import com.zerowaste.music.player.PlaybackUiState
import com.zerowaste.music.ui.theme.pressScale
import com.zerowaste.music.ui.theme.withTabularNumerals

private val FavoriteCoral = Color(0xFFFA243C)
private val SecondaryArtistText = Color(0xFFB0B0BC)
private val LiquidGlassDarkBg = Color(0xFF07090D)
private val BackdropVoid = Color(0xFF050507)

private fun Modifier.marqueeRightFade() = graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
    drawContent()
    val startX = (size.width - 18.dp.toPx()).coerceAtLeast(0f)
    if (startX < size.width) drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = startX, endX = size.width), blendMode = BlendMode.DstIn)
}

@Composable
private fun MarqueeText(text: String, color: Color, fontSize: androidx.compose.ui.unit.TextUnit, fontWeight: FontWeight? = null) {
    var containerWidth by remember(text) { mutableIntStateOf(0) }
    var textWidth by remember(text) { mutableIntStateOf(0) }
    val overflowing = containerWidth > 0 && textWidth > containerWidth
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { containerWidth = it.width }
            .then(if (overflowing) Modifier.marqueeRightFade() else Modifier)
    ) {
        Text(
            text = text,
            modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1200, velocity = 30.dp),
            onTextLayout = { textWidth = maxOf(it.size.width, it.getLineRight(0).toInt()) },
            color = color,
            fontSize = fontSize,
            fontWeight = fontWeight,
            maxLines = 1,
            overflow = TextOverflow.Clip
        )
    }
}

private fun hueOf(r: Float, g: Float, b: Float): Float {
    val max = maxOf(r, g, b)
    val delta = max - minOf(r, g, b)
    if (delta <= 0f) return 0f
    val raw = when (max) {
        r -> ((g - b) / delta) % 6f
        g -> (b - r) / delta + 2f
        else -> (r - g) / delta + 4f
    } * 60f
    return if (raw < 0f) raw + 360f else raw
}

private fun hsvColor(hue: Float, saturation: Float, value: Float): Color =
    Color(
        android.graphics.Color.HSVToColor(
            floatArrayOf(((hue % 360f) + 360f) % 360f, saturation.coerceIn(0f, 1f), value.coerceIn(0f, 1f))
        )
    )

private fun tintFrom(base: Color, hueShift: Float, saturation: Float, value: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(base.toArgb(), hsv)
    return hsvColor(hsv[0] + hueShift, saturation, value)
}

private fun extractAccentColor(source: Bitmap, primary: Color, fallback: Color): Color {
    val scaled = try {
        Bitmap.createScaledBitmap(source, 16, 16, true)
    } catch (_: Throwable) {
        return fallback
    }
    val readable = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && scaled.config == Bitmap.Config.HARDWARE) {
            scaled.copy(Bitmap.Config.ARGB_8888, false)
        } else scaled
    } catch (_: Throwable) {
        null
    }
    if (readable == null) {
        if (scaled !== source && !scaled.isRecycled) scaled.recycle()
        return fallback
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
    val primaryHsv = FloatArray(3)
    android.graphics.Color.colorToHSV(primary.toArgb(), primaryHsv)
    val buckets = 12
    val bucketSpan = 360f / buckets
    val weights = FloatArray(buckets)
    val rSum = FloatArray(buckets)
    val gSum = FloatArray(buckets)
    val bSum = FloatArray(buckets)
    for (argb in pixels) {
        if ((argb ushr 24) < 128) continue
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val s = if (max > 0f) (max - minOf(r, g, b)) / max else 0f
        if (max < 0.12f || s < 0.18f) continue
        val bucket = (hueOf(r, g, b) / bucketSpan).toInt().coerceIn(0, buckets - 1)
        val weight = s * (0.4f + 0.6f * max)
        weights[bucket] += weight
        rSum[bucket] += r * weight
        gSum[bucket] += g * weight
        bSum[bucket] += b * weight
    }
    var best = -1
    var bestWeight = 0f
    for (i in 0 until buckets) {
        if (weights[i] <= bestWeight) continue
        val gap = kotlin.math.abs((i + 0.5f) * bucketSpan - primaryHsv[0]).let { if (it > 180f) 360f - it else it }
        if (gap < 40f) continue
        best = i
        bestWeight = weights[i]
    }
    if (best < 0 || bestWeight <= 0f) return fallback
    return hsvColor(hueOf(rSum[best] / bestWeight, gSum[best] / bestWeight, bSum[best] / bestWeight), 0.82f, 0.50f)
}

private fun moreAccent(primary: Color): Color = tintFrom(primary, hueShift = 38f, saturation = 0.82f, value = 0.50f)

@Composable
private fun AmbientBackdrop(primary: Color, accent: Color, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "ambient-backdrop")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 11000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ambient-drift"
    )
    val topTint = remember(primary) { tintFrom(primary, 0f, 0.86f, 0.40f) }
    val midTint = remember(primary) { tintFrom(primary, 0f, 0.80f, 0.17f) }
    val deepTint = remember(primary) { tintFrom(primary, 0f, 0.74f, 0.065f) }
    val primaryGlow = remember(primary) { tintFrom(primary, 0f, 0.92f, 0.56f) }
    val accentGlow = remember(accent) { tintFrom(accent, 0f, 0.90f, 0.50f) }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawRect(
            brush = Brush.verticalGradient(
                0f to topTint,
                0.34f to midTint,
                0.66f to deepTint,
                1f to BackdropVoid
            )
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(accentGlow.copy(alpha = 0.50f), accentGlow.copy(alpha = 0.16f), Color.Transparent),
                center = Offset(w * (0.16f + 0.14f * drift), h * (0.10f + 0.08f * drift)),
                radius = w * 0.95f
            )
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(primaryGlow.copy(alpha = 0.42f), primaryGlow.copy(alpha = 0.12f), Color.Transparent),
                center = Offset(w * (0.90f - 0.18f * drift), h * (0.42f + 0.10f * drift)),
                radius = w * 1.05f
            )
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(midTint.copy(alpha = 0.55f), Color.Transparent),
                center = Offset(w * 0.5f, h * (0.86f - 0.06f * drift)),
                radius = w * 0.9f
            )
        )
        drawRect(
            brush = Brush.verticalGradient(
                0.60f to Color.Transparent,
                1f to BackdropVoid.copy(alpha = 0.92f)
            )
        )
    }
}

@Composable
private fun NowPlayingTopBar(onDismiss: () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        CircularGlassIconButton(
            icon = LiquidGlassIcons.ChevronDown,
            contentDescription = "Collapse player",
            onClick = onDismiss,
            size = 40.dp,
            iconSize = 20.dp,
            modifier = Modifier.align(Alignment.CenterStart)
        )
        Text(
            text = "Now Playing",
            color = Color.White.copy(alpha = 0.72f),
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.3.sp
            )
        )
    }
}

@Composable
private fun SquircleArtwork(bitmap: ImageBitmap?, glow: Color, modifier: Modifier = Modifier, cornerRadius: Dp = 20.dp) {
    val shape = RoundedCornerShape(cornerRadius)
    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight)
        Box(
            modifier = Modifier
                .size(side)
                .shadow(
                    elevation = 30.dp,
                    shape = shape,
                    ambientColor = glow.copy(alpha = 0.65f),
                    spotColor = Color.Black.copy(alpha = 0.75f)
                )
                .clip(shape)
                .background(Brush.verticalGradient(listOf(Color(0xFF23232A), Color(0xFF121216)))),
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = LiquidGlassIcons.MusicNote,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.40f),
                    modifier = Modifier.size(side * 0.42f)
                )
            }
        }
    }
}

@Composable
private fun TrackInfoRow(
    title: String,
    artist: String,
    isFavorite: Boolean,
    favoriteScale: Float,
    onFavoriteClick: () -> Unit,
    onMore: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            MarqueeText(text = title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            MarqueeText(text = artist, color = SecondaryArtistText, fontSize = 15.sp, fontWeight = FontWeight.Normal)
        }
        CircularGlassIconButton(
            icon = if (isFavorite) LiquidGlassIcons.HeartFilled else LiquidGlassIcons.HeartOutline,
            contentDescription = if (isFavorite) "Remove favorite" else "Add favorite",
            onClick = onFavoriteClick,
            size = 44.dp,
            iconSize = 21.dp,
            tint = if (isFavorite) FavoriteCoral else Color.White,
            modifier = Modifier.scale(favoriteScale)
        )
        CircularGlassIconButton(
            icon = MoreIcon,
            contentDescription = "More options",
            onClick = onMore,
            size = 44.dp,
            iconSize = 22.dp
        )
    }
}

@Composable
private fun SeekSection(
    progress: Float,
    positionMs: Long,
    remainingMs: Long,
    enabled: Boolean,
    onScrubStart: (Float) -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        AppleSeekBar(
            progress = progress,
            enabled = enabled,
            onScrubStart = onScrubStart,
            onScrubChange = onScrubChange,
            onScrubEnd = onScrubEnd
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatDuration(positionMs),
                style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                color = Color.White.copy(alpha = 0.70f)
            )
            Text(
                text = "-${formatDuration(remainingMs)}",
                style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                color = Color.White.copy(alpha = 0.48f)
            )
        }
    }
}

@Composable
private fun TransportControls(
    isPlaying: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit
) {
    val playPauseInteraction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onPrevious, modifier = Modifier.size(64.dp)) {
            Icon(
                imageVector = LiquidGlassIcons.Previous,
                contentDescription = "Previous",
                tint = Color.White,
                modifier = Modifier.size(34.dp)
            )
        }
        IconButton(
            onClick = onPlayPause,
            interactionSource = playPauseInteraction,
            modifier = Modifier
                .size(84.dp)
                .pressScale(playPauseInteraction)
        ) {
            Icon(
                imageVector = if (isPlaying) LiquidGlassIcons.Pause else LiquidGlassIcons.Play,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = Color.White,
                modifier = Modifier
                    .size(50.dp)
                    .offset(x = if (isPlaying) 0.dp else 3.dp)
            )
        }
        IconButton(onClick = onNext, modifier = Modifier.size(64.dp)) {
            Icon(
                imageVector = LiquidGlassIcons.Next,
                contentDescription = "Next",
                tint = Color.White,
                modifier = Modifier.size(34.dp)
            )
        }
    }
}

@Composable
private fun UtilityIconButton(icon: ImageVector, contentDescription: String, active: Boolean, onClick: () -> Unit) {
    val tint by animateColorAsState(
        targetValue = if (active) Color.White else Color.White.copy(alpha = 0.62f),
        animationSpec = tween(durationMillis = 180),
        label = "utility-icon-tint"
    )
    IconButton(onClick = onClick, modifier = Modifier.size(52.dp)) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
private fun UtilityRow(
    lyricsActive: Boolean,
    onLyrics: () -> Unit,
    onEqualizer: () -> Unit,
    onQueue: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        UtilityIconButton(icon = LyricsIcon, contentDescription = "Lyrics", active = lyricsActive, onClick = onLyrics)
        UtilityIconButton(icon = EqualizerIcon, contentDescription = "Equalizer", active = false, onClick = onEqualizer)
        UtilityIconButton(icon = QueueIcon, contentDescription = "Queue", active = false, onClick = onQueue)
    }
}

@Composable
private fun LyricsModePane(
    title: String,
    artist: String,
    bitmap: ImageBitmap?,
    glow: Color,
    isFavorite: Boolean,
    favoriteScale: Float,
    onFavoriteClick: () -> Unit,
    onMore: () -> Unit,
    onDismiss: () -> Unit,
    onExitLyrics: () -> Unit,
    lyricsResult: LyricsResult,
    positionMs: Long,
    trackId: Long?,
    onSeekTo: (Long) -> Unit
) {
    var arrived by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { arrived = true }
    val thumbnailSize by animateDpAsState(
        targetValue = if (arrived) 48.dp else 84.dp,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "lyrics-thumbnail-size"
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 26.dp)
            .padding(top = 8.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        NowPlayingTopBar(onDismiss = onDismiss)
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SquircleArtwork(
                bitmap = bitmap,
                glow = glow,
                cornerRadius = 10.dp,
                modifier = Modifier
                    .size(thumbnailSize)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onExitLyrics)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                MarqueeText(text = title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                MarqueeText(text = artist, color = SecondaryArtistText, fontSize = 13.sp, fontWeight = FontWeight.Normal)
            }
            CircularGlassIconButton(
                icon = if (isFavorite) LiquidGlassIcons.HeartFilled else LiquidGlassIcons.HeartOutline,
                contentDescription = if (isFavorite) "Remove favorite" else "Add favorite",
                onClick = onFavoriteClick,
                size = 40.dp,
                iconSize = 19.dp,
                tint = if (isFavorite) FavoriteCoral else Color.White,
                modifier = Modifier.scale(favoriteScale)
            )
            CircularGlassIconButton(
                icon = MoreIcon,
                contentDescription = "More options",
                onClick = onMore,
                size = 40.dp,
                iconSize = 20.dp
            )
        }
        Spacer(Modifier.height(10.dp))
        NowPlayingLyricsView(
            result = lyricsResult,
            positionMs = positionMs,
            trackId = trackId,
            onSeekTo = onSeekTo,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )
    }
}

@Composable
fun ExpandedPlayerOverlay(
    state: PlaybackUiState,
    contentUri: String?,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    onToggleShuffle: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onMore: () -> Unit = {},
    onOpenLyrics: (() -> Unit)? = null,
    onOpenQueue: () -> Unit = {},
    queueTracks: List<TrackRowUi> = emptyList(),
    onSelectQueueTrack: (TrackRowUi) -> Unit = {},
    sleepTimerRemainingMs: Long? = null,
    onSetSleepTimer: (Int?) -> Unit = {}
) {
    val context = LocalContext.current
    val onOpenEqualizer = LocalOpenEqualizer.current
    val activity = remember(context) { context.findActivity() }
    DisposableEffect(activity) {
        val controller = activity?.let { WindowCompat.getInsetsController(it.window, it.window.decorView) }
        val previous = controller?.isAppearanceLightStatusBars
        if (controller != null) controller.isAppearanceLightStatusBars = false
        onDispose {
            if (controller != null && previous != null) controller.isAppearanceLightStatusBars = previous
        }
    }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showMoreSheet by remember { mutableStateOf(false) }
    val lyricsRepository = remember(context) {
        LyricsRepository(context.applicationContext)
    }
    var lyricsResult by remember(state.currentMediaId, state.currentTrackId) {
        mutableStateOf<LyricsResult>(LyricsResult.Loading)
    }
    var showFullLyrics by remember { mutableStateOf(false) }

    LaunchedEffect(state.currentMediaId, state.currentTrackId) {
        val trackId = state.currentTrackId
        val track = trackId?.let {
            MusicDatabase.getInstance(context.applicationContext).trackDao().getById(it)
        }
        val lyricsTrack = track ?: state.title.takeIf(String::isNotBlank)?.let { title ->
            TrackEntity(
                id = -kotlin.math.abs((state.currentMediaId ?: title).hashCode().toLong())
                    .coerceAtLeast(1L),
                mediaStoreId = 0L,
                title = title,
                artist = state.artist,
                album = "",
                durationMs = state.durationMs,
                contentUri = "",
                normalizedTitle = title,
                normalizedArtist = state.artist,
                updatedAt = 0L
            )
        }
        lyricsResult = lyricsTrack?.let { lyricsRepository.getLyrics(it) } ?: LyricsResult.NotFound
    }

    val heroArtworkUri = state.artworkUri ?: contentUri

    val albumBitmap by produceState(
        initialValue = AlbumArtLoader.getCached(heroArtworkUri, AlbumArtLoader.HERO_SIZE_PX),
        key1 = heroArtworkUri,
        key2 = state.title,
        key3 = state.artist
    ) {
        value = if (heroArtworkUri.isNullOrBlank()) {
            null
        } else {
            AlbumArtLoader.getCached(heroArtworkUri, AlbumArtLoader.HERO_SIZE_PX)
                ?: if (AlbumArtLoader.isKnownMissing(heroArtworkUri)) null
                else AlbumArtLoader.loadArtwork(
                    context = context,
                    uri = heroArtworkUri,
                    targetSizePx = AlbumArtLoader.HERO_SIZE_PX,
                    title = state.title,
                    artist = state.artist
                )
        }
    }

    val dominantColor by produceState(
        initialValue = AlbumArtLoader.getCachedDominantColor(heroArtworkUri) ?: LiquidGlassDarkBg,
        key1 = heroArtworkUri,
        key2 = albumBitmap
    ) {
        value = if (heroArtworkUri.isNullOrBlank()) {
            LiquidGlassDarkBg
        } else {
            AlbumArtLoader.getCachedDominantColor(heroArtworkUri)
                ?: AlbumArtLoader.extractDominantColor(heroArtworkUri, albumBitmap, LiquidGlassDarkBg)
        }
    }

    val accentColor by produceState(
        initialValue = moreAccent(dominantColor),
        key1 = albumBitmap,
        key2 = dominantColor
    ) {
        val source = runCatching { albumBitmap?.asAndroidBitmap() }.getOrNull()
        val fallback = moreAccent(dominantColor)
        value = if (source != null) extractAccentColor(source, dominantColor, fallback) else fallback
    }

    val animatedDominantColor by animateColorAsState(
        targetValue = dominantColor,
        animationSpec = tween(durationMillis = 600),
        label = "dominant-bg-color"
    )
    val animatedAccentColor by animateColorAsState(
        targetValue = accentColor,
        animationSpec = tween(durationMillis = 600),
        label = "accent-bg-color"
    )

    val baseProgress = if (state.durationMs > 0L) {
        (state.currentPositionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
    } else {
        0f
    }

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubProgress by remember { mutableFloatStateOf(baseProgress) }
    val displayProgress = if (isScrubbing) scrubProgress else baseProgress
    val displayPositionMs = if (isScrubbing && state.durationMs > 0L) {
        (scrubProgress * state.durationMs).toLong().coerceIn(0L, state.durationMs)
    } else {
        state.currentPositionMs.coerceAtLeast(0L)
    }
    val remainingMs = (state.durationMs - displayPositionMs).coerceAtLeast(0L)

    var favoriteBounceTrigger by remember { mutableStateOf(false) }
    val heartScale by animateFloatAsState(
        targetValue = if (favoriteBounceTrigger) 1.24f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        finishedListener = { favoriteBounceTrigger = false },
        label = "favorite-heart-scale"
    )

    val isOnline = state.currentMediaId?.startsWith("yt:", ignoreCase = true) == true ||
        heroArtworkUri?.startsWith("http://", ignoreCase = true) == true ||
        heroArtworkUri?.startsWith("https://", ignoreCase = true) == true
    val displayTitle = (if (isOnline) {
        OnlineQueryParser.cleanDisplayTitle(state.title, state.artist)
    } else {
        state.title
    }).ifBlank { "Unknown Track" }
    val fullLyricsVisible = showFullLyrics && onOpenLyrics == null

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
    ) {
        AmbientBackdrop(
            primary = animatedDominantColor,
            accent = animatedAccentColor,
            modifier = Modifier.fillMaxSize()
        )
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            AnimatedContent(
                targetState = fullLyricsVisible,
                transitionSpec = {
                    (fadeIn(tween(320, delayMillis = 40)) + slideInVertically(tween(380, easing = FastOutSlowInEasing)) { it / 14 }) togetherWith
                        (fadeOut(tween(180)) + scaleOut(tween(320, easing = FastOutSlowInEasing), targetScale = 0.94f))
                },
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                label = "player-lyrics-mode"
            ) { lyricsMode ->
            if (lyricsMode) {
                LyricsModePane(
                    title = displayTitle,
                    artist = state.artist.ifBlank { "Unknown Artist" },
                    bitmap = albumBitmap,
                    glow = animatedDominantColor,
                    isFavorite = isFavorite,
                    favoriteScale = heartScale,
                    onFavoriteClick = {
                        favoriteBounceTrigger = true
                        onToggleFavorite()
                    },
                    onMore = {
                        showMoreSheet = true
                        onMore()
                    },
                    onDismiss = onDismiss,
                    onExitLyrics = { showFullLyrics = false },
                    lyricsResult = lyricsResult,
                    positionMs = state.currentPositionMs.coerceAtLeast(0L),
                    trackId = state.currentTrackId,
                    onSeekTo = onSeekTo
                )
            } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 26.dp)
                    .padding(top = 8.dp, bottom = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                NowPlayingTopBar(onDismiss = onDismiss)

                Spacer(Modifier.height(10.dp))

                SquircleArtwork(
                    bitmap = albumBitmap,
                    glow = animatedDominantColor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )

                Spacer(Modifier.height(20.dp))

                TrackInfoRow(
                    title = displayTitle,
                    artist = state.artist.ifBlank { "Unknown Artist" },
                    isFavorite = isFavorite,
                    favoriteScale = heartScale,
                    onFavoriteClick = {
                        favoriteBounceTrigger = true
                        onToggleFavorite()
                    },
                    onMore = {
                        showMoreSheet = true
                        onMore()
                    }
                )

                Spacer(Modifier.height(14.dp))

                SeekSection(
                    progress = displayProgress,
                    positionMs = displayPositionMs,
                    remainingMs = remainingMs,
                    enabled = state.durationMs > 0L,
                    onScrubStart = { fraction ->
                        isScrubbing = true
                        scrubProgress = fraction
                    },
                    onScrubChange = { fraction ->
                        scrubProgress = fraction
                    },
                    onScrubEnd = { fraction ->
                        isScrubbing = false
                        if (state.durationMs > 0L) {
                            onSeekTo((fraction * state.durationMs).toLong().coerceIn(0L, state.durationMs))
                        }
                    }
                )

                Spacer(Modifier.height(2.dp))

                TransportControls(
                    isPlaying = state.isPlaying,
                    onPrevious = onPrevious,
                    onPlayPause = onPlayPause,
                    onNext = onNext
                )

                Spacer(Modifier.height(2.dp))

                UtilityRow(
                    lyricsActive = fullLyricsVisible,
                    onLyrics = {
                        if (onOpenLyrics != null) onOpenLyrics() else showFullLyrics = !showFullLyrics
                    },
                    onEqualizer = onOpenEqualizer,
                    onQueue = {
                        showQueueSheet = true
                        onOpenQueue()
                    }
                )
            }
            }
            }
        }
    }

    if (showQueueSheet) {
        NowPlayingQueueSheet(
            tracks = queueTracks,
            currentTrackId = state.currentTrackId,
            shuffleEnabled = state.shuffleEnabled,
            repeatMode = state.repeatMode,
            onToggleShuffle = onToggleShuffle,
            onCycleRepeatMode = onCycleRepeatMode,
            onSelectTrack = onSelectQueueTrack,
            onDismiss = { showQueueSheet = false }
        )
    }
    if (showMoreSheet) {
        NowPlayingMoreSheet(
            title = displayTitle,
            artist = state.artist.ifBlank { "Unknown Artist" },
            artworkUri = heroArtworkUri,
            isFavorite = isFavorite,
            onToggleFavorite = onToggleFavorite,
            onOpenEqualizer = onOpenEqualizer,
            sleepTimerRemainingMs = sleepTimerRemainingMs,
            onSetSleepTimer = onSetSleepTimer,
            onDismiss = { showMoreSheet = false }
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private val MoreIcon: ImageVector by lazy {
    ImageVector.Builder("More", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            pathData = PathParser().parsePathString(
                "M7 12a2 2 0 1 1-4 0 2 2 0 1 1 4 0z M14 12a2 2 0 1 1-4 0 2 2 0 1 1 4 0z M21 12a2 2 0 1 1-4 0 2 2 0 1 1 4 0z"
            ).toNodes(),
            pathFillType = androidx.compose.ui.graphics.PathFillType.NonZero,
            fill = SolidColor(Color.White)
        )
        .build()
}

private val LyricsIcon: ImageVector by lazy {
    ImageVector.Builder("Lyrics", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            pathData = PathParser().parsePathString(
                "M5 5h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H10l-5 4V7a2 2 0 0 1 2-2z M8 9.5h8 M8 13h5"
            ).toNodes(),
            pathFillType = androidx.compose.ui.graphics.PathFillType.NonZero,
            fill = null,
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        )
        .build()
}

private val QueueIcon: ImageVector by lazy {
    ImageVector.Builder("Queue", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            pathData = PathParser().parsePathString("M4 6h16 M4 12h16 M4 18h7").toNodes(),
            pathFillType = androidx.compose.ui.graphics.PathFillType.NonZero,
            fill = null,
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        )
        .addPath(
            pathData = PathParser().parsePathString("M15 13.8l5.5 3.6-5.5 3.6z").toNodes(),
            pathFillType = androidx.compose.ui.graphics.PathFillType.NonZero,
            fill = SolidColor(Color.White)
        )
        .build()
}

@Composable
private fun LyricsSlot(
    result: LyricsResult,
    positionMs: Long,
    trackId: Long?,
    modifier: Modifier = Modifier
) {
    val plainLyricsScrollState = rememberScrollState()
    LaunchedEffect(trackId) {
        plainLyricsScrollState.scrollTo(0)
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        when (result) {
            LyricsResult.Loading -> LyricsStatusText("Loading lyrics...")
            LyricsResult.NotFound -> LyricsStatusText("No lyrics available")
            is LyricsResult.Plain -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(plainLyricsScrollState)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Plain lyrics · Scroll",
                        color = Color.White.copy(alpha = 0.34f),
                        style = MaterialTheme.typography.labelSmall.copy(
                            platformStyle = PlatformTextStyle(includeFontPadding = true)
                        ),
                        fontSize = 10.sp
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = result.text,
                        color = Color.White.copy(alpha = 0.62f),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            platformStyle = PlatformTextStyle(includeFontPadding = true)
                        ),
                        fontSize = 14.sp,
                        lineHeight = 23.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
            is LyricsResult.Synced -> {
                if (result.lines.isEmpty()) {
                    LyricsStatusText("No lyrics available")
                } else {
                    val activeIndex = LrcParser.findActiveLineIndex(result.lines, positionMs)
                    AnimatedContent(
                        targetState = activeIndex.coerceAtLeast(0),
                        transitionSpec = {
                            (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 6 }) togetherWith
                                (fadeOut(tween(160)) + slideOutVertically(tween(160)) { -it / 6 })
                        },
                        label = "synced-lyrics"
                    ) { centerIndex ->
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            for (offset in -1..1) {
                                val lineIndex = centerIndex + offset
                                val isActive = activeIndex >= 0 && lineIndex == activeIndex
                                Text(
                                    text = result.lines.getOrNull(lineIndex)?.text.orEmpty(),
                                    color = Color.White.copy(
                                        alpha = when {
                                            isActive -> 1f
                                            offset < 0 -> 0.35f
                                            else -> 0.45f
                                        }
                                    ),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        platformStyle = PlatformTextStyle(includeFontPadding = true)
                                    ),
                                    fontSize = if (isActive) 15.sp else 14.sp,
                                    lineHeight = 20.sp,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsStatusText(text: String) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.45f),
        style = MaterialTheme.typography.bodyMedium.copy(
            platformStyle = PlatformTextStyle(includeFontPadding = true)
        ),
        fontSize = 14.sp,
        lineHeight = 23.sp,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun AppleSeekBar(
    progress: Float,
    enabled: Boolean,
    onScrubStart: (Float) -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var lastDragFraction by remember { mutableFloatStateOf(progress) }
    val clamped = progress.coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val fraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    onScrubStart(fraction)
                    onScrubEnd(fraction)
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val fraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        lastDragFraction = fraction
                        onScrubStart(fraction)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val fraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        lastDragFraction = fraction
                        onScrubChange(fraction)
                    },
                    onDragEnd = {
                        onScrubEnd(lastDragFraction)
                    },
                    onDragCancel = {
                        onScrubEnd(lastDragFraction)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
        ) {
            val trackHeight = 4.dp.toPx()
            val trackTop = (size.height - trackHeight) / 2f
            val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            val thumbRadius = 6.dp.toPx()
            val thumbX = (size.width * clamped).coerceIn(thumbRadius, size.width - thumbRadius)

            drawRoundRect(
                color = Color.White.copy(alpha = 0.22f),
                topLeft = Offset(0f, trackTop),
                size = Size(size.width, trackHeight),
                cornerRadius = corner
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.92f),
                topLeft = Offset(0f, trackTop),
                size = Size((size.width * clamped).coerceAtLeast(0f), trackHeight),
                cornerRadius = corner
            )
            drawCircle(
                color = Color.White,
                radius = thumbRadius,
                center = Offset(thumbX, size.height / 2f)
            )
        }
    }
}
