package com.zerowaste.music.ui

import androidx.activity.compose.BackHandler
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.graphicsLayer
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
import com.zerowaste.music.ui.components.CheckIcon
import com.zerowaste.music.ui.components.DownloadIcon
import com.zerowaste.music.ui.components.PlaylistAddIcon
import com.zerowaste.music.ui.theme.pressScale
import com.zerowaste.music.ui.theme.withTabularNumerals

private val FavoriteCoral = Color(0xFFFA243C)
private val SecondaryArtistText = Color(0xFFB0B0BC)
private val LiveBadgeAccent = Color(0xFFFF453A)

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
        horizontalArrangement = Arrangement.spacedBy(8.dp)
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
private fun LyricsMiniHeader(
    bitmap: ImageBitmap?,
    title: String,
    artist: String,
    isFavorite: Boolean,
    favoriteScale: Float,
    onCoverClick: () -> Unit,
    onFavoriteClick: () -> Unit,
    onMore: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF23232A), Color(0xFF121216))))
                .clickable(onClick = onCoverClick),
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
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onCoverClick),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Start
            )
            Text(
                text = artist,
                color = SecondaryArtistText,
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Start
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularGlassIconButton(
                icon = if (isFavorite) LiquidGlassIcons.HeartFilled else LiquidGlassIcons.HeartOutline,
                contentDescription = if (isFavorite) "Remove favorite" else "Add favorite",
                onClick = onFavoriteClick,
                size = 42.dp,
                iconSize = 19.dp,
                tint = if (isFavorite) FavoriteCoral else Color.White,
                modifier = Modifier.scale(favoriteScale)
            )
            CircularGlassIconButton(
                icon = MoreIcon,
                contentDescription = "More options",
                onClick = onMore,
                size = 42.dp,
                iconSize = 21.dp
            )
        }
    }
}

@Composable
private fun LyricsModeLayout(
    albumBitmap: ImageBitmap?,
    title: String,
    artist: String,
    isFavorite: Boolean,
    favoriteScale: Float,
    onFavoriteClick: () -> Unit,
    onMore: () -> Unit,
    lyricsResult: LyricsResult,
    positionMs: Long,
    trackId: Long?,
    onSeekTo: (Long) -> Unit,
    onDismiss: () -> Unit,
    onExitLyrics: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        NowPlayingTopBar(onDismiss = onDismiss)
        Spacer(Modifier.height(8.dp))
        LyricsMiniHeader(
            bitmap = albumBitmap,
            title = title,
            artist = artist,
            isFavorite = isFavorite,
            favoriteScale = favoriteScale,
            onCoverClick = onExitLyrics,
            onFavoriteClick = onFavoriteClick,
            onMore = onMore
        )
        Spacer(Modifier.height(6.dp))
        NowPlayingLyricsView(
            result = lyricsResult,
            positionMs = positionMs,
            trackId = trackId,
            onSeekTo = onSeekTo,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 4.dp)
        )
    }
}

@Composable
private fun SeekSection(
    progress: Float,
    positionMs: Long,
    remainingMs: Long,
    enabled: Boolean,
    isLive: Boolean,
    onScrubStart: (Float) -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        AppleSeekBar(
            progress = if (isLive) 0f else progress,
            enabled = enabled && !isLive,
            onScrubStart = onScrubStart,
            onScrubChange = onScrubChange,
            onScrubEnd = onScrubEnd
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isLive) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(LiveBadgeAccent)
                    )
                    Text(
                        text = "LIVE",
                        style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                        fontWeight = FontWeight.Bold,
                        color = LiveBadgeAccent,
                        letterSpacing = 1.2.sp
                    )
                }
                Text(
                    text = "On air",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.48f)
                )
            } else {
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
    val pill by animateColorAsState(
        targetValue = if (active) Color.White.copy(alpha = 0.18f) else Color.Transparent,
        animationSpec = tween(durationMillis = 180),
        label = "utility-icon-pill"
    )
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(pill)
    ) {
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
private fun NowPlayingControlsColumn(
    title: String,
    artist: String,
    isFavorite: Boolean,
    favoriteScale: Float,
    onFavoriteClick: () -> Unit,
    onMore: () -> Unit,
    progress: Float,
    positionMs: Long,
    remainingMs: Long,
    seekEnabled: Boolean,
    isLiveStream: Boolean,
    onScrubStart: (Float) -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
    isPlaying: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    lyricsActive: Boolean,
    onLyrics: () -> Unit,
    onEqualizer: () -> Unit,
    onQueue: () -> Unit,
    modifier: Modifier = Modifier,
    sectionSpacing: Dp = 22.dp
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        TrackInfoRow(
            title = title,
            artist = artist,
            isFavorite = isFavorite,
            favoriteScale = favoriteScale,
            onFavoriteClick = onFavoriteClick,
            onMore = onMore
        )

        Spacer(Modifier.height(sectionSpacing))

        SeekSection(
            progress = progress,
            positionMs = positionMs,
            remainingMs = remainingMs,
            enabled = seekEnabled,
            isLive = isLiveStream,
            onScrubStart = onScrubStart,
            onScrubChange = onScrubChange,
            onScrubEnd = onScrubEnd
        )

        Spacer(Modifier.height(2.dp))

        TransportControls(
            isPlaying = isPlaying,
            onPrevious = onPrevious,
            onPlayPause = onPlayPause,
            onNext = onNext
        )

        Spacer(Modifier.height(2.dp))

        UtilityRow(
            lyricsActive = lyricsActive,
            onLyrics = onLyrics,
            onEqualizer = onEqualizer,
            onQueue = onQueue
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
    onSetSleepTimer: (Int?) -> Unit = {},
    isLiveStream: Boolean = false,
    isOnlineTrack: Boolean = false,
    isDownloaded: Boolean = false,
    downloadProgress: Float? = null,
    onAddToPlaylist: () -> Unit = {},
    onDownload: () -> Unit = {},
    onDeleteDownload: () -> Unit = {}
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
        val cached = heroArtworkUri?.takeIf(String::isNotBlank)?.let {
            AlbumArtLoader.getCached(it, AlbumArtLoader.HERO_SIZE_PX)
        }
        value = when {
            heroArtworkUri.isNullOrBlank() -> null
            cached != null -> cached
            AlbumArtLoader.isKnownMissing(heroArtworkUri) -> null
            else -> {
                value = null
                AlbumArtLoader.loadArtwork(
                    context = context,
                    uri = heroArtworkUri,
                    targetSizePx = AlbumArtLoader.HERO_SIZE_PX,
                    title = state.title,
                    artist = state.artist
                )
            }
        }
    }

    val baseProgress = if (!isLiveStream && state.durationMs > 0L) {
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
    BackHandler(enabled = showFullLyrics) { showFullLyrics = false }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {}
    ) {
        DynamicArtworkBackdrop(
            artworkModel = albumBitmap,
            isPlaying = state.isPlaying,
            isVisible = true,
            artworkKey = "${heroArtworkUri.orEmpty()}|${state.title}|${state.artist}",
            title = state.title,
            artist = state.artist,
            modifier = Modifier.fillMaxSize()
        ) { palette ->
        CompositionLocalProvider(LocalContentColor provides Color.White) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 26.dp)
                        .padding(top = 8.dp, bottom = 6.dp)
                ) {
                    val landscape = maxWidth > maxHeight
                    val onScrubStart: (Float) -> Unit = { fraction ->
                        if (!isLiveStream) {
                            isScrubbing = true
                            scrubProgress = fraction
                        }
                    }
                    val onScrubChange: (Float) -> Unit = { fraction ->
                        if (!isLiveStream) scrubProgress = fraction
                    }
                    val onScrubEnd: (Float) -> Unit = { fraction ->
                        if (!isLiveStream) {
                            isScrubbing = false
                            if (state.durationMs > 0L) {
                                onSeekTo((fraction * state.durationMs).toLong().coerceIn(0L, state.durationMs))
                            }
                        }
                    }
                    if (landscape) {
                        AnimatedContent(
                            targetState = fullLyricsVisible,
                            transitionSpec = {
                                (fadeIn(tween(320, delayMillis = 40)) + slideInVertically(tween(380, easing = FastOutSlowInEasing)) { it / 18 }) togetherWith
                                    fadeOut(tween(200))
                            },
                            modifier = Modifier.fillMaxSize(),
                            label = "landscape-art-lyrics"
                        ) { lyricsMode ->
                            if (lyricsMode) {
                                LyricsModeLayout(
                                    albumBitmap = albumBitmap,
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
                                    },
                                    lyricsResult = lyricsResult,
                                    positionMs = state.currentPositionMs.coerceAtLeast(0L),
                                    trackId = state.currentTrackId,
                                    onSeekTo = { positionMs -> if (!isLiveStream) onSeekTo(positionMs) },
                                    onDismiss = onDismiss,
                                    onExitLyrics = { showFullLyrics = false },
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    NowPlayingTopBar(onDismiss = onDismiss)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f)
                                            .padding(top = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(30.dp)
                                    ) {
                                        SquircleArtwork(
                                            bitmap = albumBitmap,
                                            glow = palette.vibrant,
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxHeight()
                                        )
                                        NowPlayingControlsColumn(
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
                                            },
                                            progress = displayProgress,
                                            positionMs = displayPositionMs,
                                            remainingMs = remainingMs,
                                            seekEnabled = state.durationMs > 0L,
                                            isLiveStream = isLiveStream,
                                            onScrubStart = onScrubStart,
                                            onScrubChange = onScrubChange,
                                            onScrubEnd = onScrubEnd,
                                            isPlaying = state.isPlaying,
                                            onPrevious = onPrevious,
                                            onPlayPause = onPlayPause,
                                            onNext = onNext,
                                            lyricsActive = fullLyricsVisible,
                                            onLyrics = {
                                                if (onOpenLyrics != null) onOpenLyrics() else showFullLyrics = !showFullLyrics
                                            },
                                            onEqualizer = onOpenEqualizer,
                                            onQueue = {
                                                showQueueSheet = true
                                                onOpenQueue()
                                            },
                                            modifier = Modifier.weight(1f),
                                            sectionSpacing = 14.dp
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        AnimatedContent(
                            targetState = fullLyricsVisible,
                            transitionSpec = {
                                (fadeIn(tween(320, delayMillis = 40)) + slideInVertically(tween(380, easing = FastOutSlowInEasing)) { it / 18 }) togetherWith
                                    fadeOut(tween(200))
                            },
                            modifier = Modifier.fillMaxSize(),
                            label = "portrait-art-lyrics"
                        ) { lyricsMode ->
                            if (lyricsMode) {
                                LyricsModeLayout(
                                    albumBitmap = albumBitmap,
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
                                    },
                                    lyricsResult = lyricsResult,
                                    positionMs = state.currentPositionMs.coerceAtLeast(0L),
                                    trackId = state.currentTrackId,
                                    onSeekTo = { positionMs -> if (!isLiveStream) onSeekTo(positionMs) },
                                    onDismiss = onDismiss,
                                    onExitLyrics = { showFullLyrics = false },
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    NowPlayingTopBar(onDismiss = onDismiss)
                                    Spacer(Modifier.height(10.dp))
                                    SquircleArtwork(
                                        bitmap = albumBitmap,
                                        glow = palette.vibrant,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f)
                                    )
                                    Spacer(Modifier.height(16.dp))
                                    NowPlayingControlsColumn(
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
                                        },
                                        progress = displayProgress,
                                        positionMs = displayPositionMs,
                                        remainingMs = remainingMs,
                                        seekEnabled = state.durationMs > 0L,
                                        isLiveStream = isLiveStream,
                                        onScrubStart = onScrubStart,
                                        onScrubChange = onScrubChange,
                                        onScrubEnd = onScrubEnd,
                                        isPlaying = state.isPlaying,
                                        onPrevious = onPrevious,
                                        onPlayPause = onPlayPause,
                                        onNext = onNext,
                                        lyricsActive = fullLyricsVisible,
                                        onLyrics = {
                                            if (onOpenLyrics != null) onOpenLyrics() else showFullLyrics = !showFullLyrics
                                        },
                                        onEqualizer = onOpenEqualizer,
                                        onQueue = {
                                            showQueueSheet = true
                                            onOpenQueue()
                                        },
                                        sectionSpacing = 14.dp
                                    )
                                }
                            }
                        }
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
            isFavorite = isFavorite,
            onToggleFavorite = onToggleFavorite,
            onOpenEqualizer = onOpenEqualizer,
            sleepTimerRemainingMs = sleepTimerRemainingMs,
            onSetSleepTimer = onSetSleepTimer,
            isOnline = isOnline || isOnlineTrack,
            isDownloaded = isDownloaded,
            downloadProgress = downloadProgress,
            onAddToPlaylist = onAddToPlaylist,
            onDownload = onDownload,
            onDeleteDownload = onDeleteDownload,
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
