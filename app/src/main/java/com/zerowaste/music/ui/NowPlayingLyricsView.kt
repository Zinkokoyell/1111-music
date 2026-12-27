package com.zerowaste.music.ui

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerowaste.music.data.lyrics.LrcParser
import com.zerowaste.music.data.lyrics.LrcLine
import com.zerowaste.music.data.lyrics.LyricsResult
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private const val ManualScrollPauseMs = 3500L
private const val ActiveLineAnchorFraction = 0.30f

private fun Modifier.verticalFadeMasks(fadeHeight: Dp): Modifier =
    graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
        drawContent()
        val fade = fadeHeight.toPx().coerceAtMost(size.height / 2f)
        if (fade <= 0f) return@drawWithContent
        drawRect(
            brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = 0f, endY = fade),
            blendMode = BlendMode.DstIn
        )
        drawRect(
            brush = Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - fade, endY = size.height),
            blendMode = BlendMode.DstIn
        )
    }

@Composable
internal fun NowPlayingLyricsView(
    result: LyricsResult,
    positionMs: Long,
    trackId: Long?,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        when (result) {
            LyricsResult.Loading -> LyricsStatusText("Loading lyrics...")
            LyricsResult.NotFound -> LyricsStatusText("No lyrics available")
            is LyricsResult.Plain ->
                if (result.text.isBlank()) LyricsStatusText("No lyrics available")
                else PlainLyrics(text = result.text, trackId = trackId, modifier = Modifier.fillMaxSize())
            is LyricsResult.Synced ->
                if (result.lines.isEmpty()) LyricsStatusText("No lyrics available")
                else SyncedLyrics(
                    lines = result.lines,
                    positionMs = positionMs,
                    trackId = trackId,
                    onSeekTo = onSeekTo,
                    modifier = Modifier.fillMaxSize()
                )
        }
    }
}

@Composable
private fun SyncedLyrics(
    lines: List<LrcLine>,
    positionMs: Long,
    trackId: Long?,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val activeIndex = LrcParser.findActiveLineIndex(lines, positionMs)
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var manualPauseUntilMs by remember { mutableLongStateOf(0L) }
    var userScrolling by remember { mutableStateOf(false) }
    val isDragged by listState.interactionSource.collectIsDraggedAsState()
    val isScrolling by remember { derivedStateOf { listState.isScrollInProgress } }
    val density = LocalDensity.current
    val topAnchor = if (viewportHeightPx > 0) (viewportHeightPx * ActiveLineAnchorFraction).roundToInt() else 0
    val contentPadding = with(density) {
        PaddingValues(
            top = topAnchor.toDp(),
            bottom = (topAnchor * 2f + 48.dp.toPx()).toDp()
        )
    }

    LaunchedEffect(trackId) {
        manualPauseUntilMs = 0L
        userScrolling = false
        listState.scrollToItem(0, 0)
    }

    LaunchedEffect(isDragged, isScrolling) {
        if (isDragged) {
            userScrolling = true
        } else if (userScrolling && !isScrolling) {
            userScrolling = false
            manualPauseUntilMs = SystemClock.uptimeMillis() + ManualScrollPauseMs
        }
    }

    LaunchedEffect(activeIndex, viewportHeightPx, userScrolling, isDragged, trackId, lines.size) {
        if (activeIndex < 0 || viewportHeightPx <= 0 || userScrolling || isDragged) return@LaunchedEffect
        val remaining = manualPauseUntilMs - SystemClock.uptimeMillis()
        if (remaining > 0L) delay(remaining)
        listState.animateScrollToItem(activeIndex, -topAnchor)
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .onSizeChanged { viewportHeightPx = it.height }
            .verticalFadeMasks(64.dp),
        contentPadding = contentPadding,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        itemsIndexed(lines, key = { index, _ -> index }) { index, line ->
            SyncedLyricLine(
                text = line.text.ifBlank { "\u2022" },
                active = index == activeIndex,
                onClick = { onSeekTo(line.timeMs.coerceAtLeast(0L)) }
            )
        }
    }
}

@Composable
private fun SyncedLyricLine(
    text: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val emphasis by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(durationMillis = 300),
        label = "lyric-line-emphasis"
    )
    val scale = 0.95f + 0.05f * emphasis
    val interactionSource = remember { MutableInteractionSource() }
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.42f + 0.58f * emphasis),
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0.5f, 0.5f)
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 6.dp, vertical = 12.dp),
        style = lyricTextStyle(
            fontSize = 22.sp,
            lineHeight = 37.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold
        ),
        textAlign = TextAlign.Center
    )
}

@Composable
private fun PlainLyrics(
    text: String,
    trackId: Long?,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    LaunchedEffect(trackId) {
        scrollState.scrollTo(0)
    }
    Column(
        modifier = modifier
            .verticalFadeMasks(56.dp)
            .verticalScroll(scrollState)
            .padding(horizontal = 10.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Plain lyrics",
            color = Color.White.copy(alpha = 0.40f),
            style = MaterialTheme.typography.labelMedium,
            fontSize = 12.sp
        )
        Text(
            text = text,
            color = Color.White.copy(alpha = 0.86f),
            modifier = Modifier.padding(bottom = 24.dp),
            style = lyricTextStyle(
                fontSize = 20.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Medium
            ),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun LyricsStatusText(text: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = text,
            color = Color.White.copy(alpha = 0.72f),
            style = MaterialTheme.typography.titleMedium.copy(
                platformStyle = PlatformTextStyle(includeFontPadding = true)
            ),
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        androidx.compose.foundation.layout.Spacer(Modifier.height(6.dp))
        Text(
            text = "Lyrics will appear here when available",
            color = Color.White.copy(alpha = 0.42f),
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
@androidx.compose.runtime.ReadOnlyComposable
private fun lyricTextStyle(
    fontSize: androidx.compose.ui.unit.TextUnit,
    lineHeight: androidx.compose.ui.unit.TextUnit,
    fontWeight: FontWeight
) = MaterialTheme.typography.headlineSmall.copy(
    platformStyle = PlatformTextStyle(includeFontPadding = true),
    lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.None
    ),
    fontSize = fontSize,
    lineHeight = lineHeight,
    fontWeight = fontWeight
)
