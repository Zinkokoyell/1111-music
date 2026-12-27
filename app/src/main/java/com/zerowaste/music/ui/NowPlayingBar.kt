package com.zerowaste.music.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerowaste.music.data.online.OnlineQueryParser
import com.zerowaste.music.player.PlaybackUiState
import com.zerowaste.music.ui.theme.BackdropRecordings
import com.zerowaste.music.ui.theme.LocalLiquidGlassColors
import com.zerowaste.music.ui.theme.pressScale
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy

@Composable
fun NowPlayingBar(
    state: PlaybackUiState,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onRestoreLibrary: () -> Unit,
    onClick: () -> Unit = {},
    contentUri: String? = null,
    backdrop: LayerBackdrop? = null,
    blurEnabled: Boolean = false
) {
    if (state.currentTrackId == null && state.currentMediaId == null && state.title.isBlank()) return
    val colors = LocalLiquidGlassColors.current
    val controlTint = colors.textPrimary
    val cardInteraction = remember { MutableInteractionSource() }
    val playPauseInteraction = remember { MutableInteractionSource() }
    val artworkUri = state.artworkUri ?: contentUri
    val isOnline = state.currentMediaId?.startsWith("yt:", ignoreCase = true) == true ||
        artworkUri?.startsWith("http://", ignoreCase = true) == true ||
        artworkUri?.startsWith("https://", ignoreCase = true) == true
    val displayTitle = if (isOnline) {
        OnlineQueryParser.cleanDisplayTitle(state.title, state.artist)
    } else {
        state.title
    }
    val miniArtContext = LocalContext.current
    val miniArtKey = listOf(
        state.currentTrackId?.toString(),
        state.currentMediaId,
        state.title,
        state.artist,
        artworkUri
    )
    var miniArtwork by remember(miniArtKey) {
        mutableStateOf(
            AlbumArtLoader.getCachedThumbnail(
                artworkUri, AlbumArtLoader.THUMB_SIZE_PX, state.title, state.artist
            )
        )
    }
    LaunchedEffect(miniArtKey) {
        val uri = artworkUri
        if (uri.isNullOrBlank()) {
            miniArtwork = null
            return@LaunchedEffect
        }
        val cached = AlbumArtLoader.getCachedThumbnail(
            uri, AlbumArtLoader.THUMB_SIZE_PX, state.title, state.artist
        )
        if (cached != null) {
            miniArtwork = cached
            return@LaunchedEffect
        }
        if (AlbumArtLoader.isKnownMissing(uri, AlbumArtLoader.THUMB_SIZE_PX, state.title, state.artist)) {
            miniArtwork = null
            return@LaunchedEffect
        }
        miniArtwork = AlbumArtLoader.loadArtwork(
            context = miniArtContext,
            uri = uri,
            targetSizePx = AlbumArtLoader.THUMB_SIZE_PX,
            title = state.title,
            artist = state.artist
        )
    }
    val pillShape = remember { RoundedCornerShape(28.dp) }
    val secondaryTextColor = if (colors.isLight) colors.textSecondary else Color(0xFFB8B8C2)
    val previousInteraction = remember { MutableInteractionSource() }
    val nextInteraction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clearLiquidGlass(
                backdrop = backdrop,
                useBlur = blurEnabled,
                shape = pillShape
            )
            .clickable(
                interactionSource = cardInteraction,
                indication = null,
                onClick = onClick
            )
            .padding(start = 8.dp, end = 10.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val artShape = remember { RoundedCornerShape(percent = 32) }
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(artShape)
                .background(if (colors.isLight) colors.surfaceElevated else Color(0xFF1D222E))
                .border(0.5.dp, if (colors.isLight) colors.rimColor else Color.White.copy(alpha = 0.10f), artShape),
            contentAlignment = Alignment.Center
        ) {
            val loaded = miniArtwork
            if (loaded != null) {
                Image(
                    bitmap = loaded,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = LiquidGlassIcons.MusicNote,
                    contentDescription = null,
                    tint = if (colors.isLight) colors.textMuted else Color.White.copy(alpha = 0.42f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                displayTitle,
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (state.isTemporaryPlaylist) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "${state.playlistLabel ?: "Temporary mix"} · Queue",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "Library",
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onRestoreLibrary)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        color = colors.textPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            } else {
                Text(
                    state.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = secondaryTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .pressScale(previousInteraction)
                    .clickable(
                        interactionSource = previousInteraction,
                        indication = null,
                        onClick = onPrevious
                    )
            ) {
                Icon(
                    imageVector = LiquidGlassIcons.Previous,
                    contentDescription = "Previous",
                    tint = controlTint,
                    modifier = Modifier.size(20.dp)
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .pressScale(playPauseInteraction)
                    .clickable(
                        interactionSource = playPauseInteraction,
                        indication = null,
                        onClick = onPlayPause
                    )
            ) {
                Icon(
                    imageVector = if (state.isPlaying) LiquidGlassIcons.Pause else LiquidGlassIcons.Play,
                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                    tint = controlTint,
                    modifier = Modifier.size(24.dp)
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .pressScale(nextInteraction)
                    .clickable(
                        interactionSource = nextInteraction,
                        indication = null,
                        onClick = onNext
                    )
            ) {
                Icon(
                    imageVector = LiquidGlassIcons.Next,
                    contentDescription = "Next",
                    tint = controlTint,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

private const val ClearGlassBlurDp = 10f
private const val ClearGlassLensEdgeDp = 14f
private const val ClearGlassLensBendDp = 22f
private const val ClearGlassLightTint = 0.10f
private const val ClearGlassDarkTint = 0.14f
private val ClearGlassHairline = Color.White.copy(alpha = 0.12f)

@Composable
internal fun Modifier.clearLiquidGlass(
    backdrop: LayerBackdrop?,
    useBlur: Boolean,
    shape: Shape,
    tintAlpha: Float? = null
): Modifier {
    val colors = LocalLiquidGlassColors.current
    val blurred = useBlur && backdrop != null
    val resolvedTint = tintAlpha ?: if (colors.isLight) ClearGlassLightTint else ClearGlassDarkTint
    val fill = when {
        blurred && colors.isLight -> Color.White.copy(alpha = resolvedTint)
        blurred -> Color(0xFF0B101B).copy(alpha = resolvedTint)
        colors.isLight -> colors.surfaceGlass.copy(alpha = 0.30f)
        else -> Color(0xFF0E1016).copy(alpha = 0.78f)
    }
    return this
        .then(
            if (blurred) {
                Modifier.drawBackdrop(
                    backdrop = backdrop,
                    shape = { shape },
                    effects = {
                        vibrancy()
                        blur(ClearGlassBlurDp.dp.toPx())
                        lens(
                            refractionHeight = ClearGlassLensEdgeDp.dp.toPx(),
                            refractionAmount = ClearGlassLensBendDp.dp.toPx(),
                            depthEffect = true,
                            chromaticAberration = true
                        )
                    },
                    highlight = null,
                    shadow = null,
                    onDrawSurface = {
                        with(BackdropRecordings) { follow() }
                        drawRect(fill)
                    }
                )
            } else {
                Modifier
            }
        )
        .clip(shape)
        .then(if (blurred) Modifier else Modifier.background(fill, shape))
        .border(0.5.dp, ClearGlassHairline, shape)
}

private val PrismCyanWhite = Color(0xFFD2F0FF)
private val PrismRoseWhite = Color(0xFFFFDCEB)

private val PrismRimBorderIdle = Brush.linearGradient(
    0f to PrismCyanWhite.copy(alpha = 0.48f),
    0.5f to Color.White.copy(alpha = 0.12f),
    1f to PrismRoseWhite.copy(alpha = 0.34f),
    start = Offset.Zero,
    end = Offset.Infinite
)

private val PrismRimBorderPressed = Brush.linearGradient(
    0f to PrismCyanWhite.copy(alpha = 0.66f),
    0.5f to Color.White.copy(alpha = 0.30f),
    1f to PrismRoseWhite.copy(alpha = 0.52f),
    start = Offset.Zero,
    end = Offset.Infinite
)

@Composable
internal fun CircularGlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    tint: Color = Color.White,
    modifier: Modifier = Modifier,
    adaptive: Boolean = false
) {
    val colors = LocalLiquidGlassColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val useLightStyle = adaptive && colors.isLight
    val fillAlpha = if (isPressed) 0.18f else 0.10f
    val fill = if (useLightStyle) colors.surfaceElevated else Color.White.copy(alpha = fillAlpha)
    val borderBrush = when {
        useLightStyle -> Brush.verticalGradient(listOf(colors.rimColor, colors.rimColor))
        isPressed -> PrismRimBorderPressed
        else -> PrismRimBorderIdle
    }
    IconButton(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .size(size)
            .pressScale(interactionSource)
            .clip(CircleShape)
            .background(fill, CircleShape)
            .border(0.9.dp, borderBrush, CircleShape)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (useLightStyle) colors.textPrimary else tint,
            modifier = Modifier.size(iconSize)
        )
    }
}


fun formatDuration(durationMs: Long): String {
    val seconds = durationMs.coerceAtLeast(0L) / 1000
    return String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
}
