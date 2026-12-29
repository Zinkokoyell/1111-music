package com.zerowaste.music.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zerowaste.music.R
import com.zerowaste.music.ui.theme.LocalLiquidGlassColors
import kotlinx.coroutines.delay

private const val TITLE_HOLD_MS = 3_000L
private const val VIBE_HOLD_MS = 15_000L

private val PixelHeaderFont = FontFamily(
    Font(
        resId = R.font.pixel_header,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(650),
            FontVariation.Setting("ROND", 100f)
        )
    )
)

@Composable
fun PixelVibeHeader(
    screenTitle: String,
    vibeLines: List<String> = emptyList(),
    modifier: Modifier = Modifier
) {
    val colors = LocalLiquidGlassColors.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lines = remember(vibeLines) { vibeLines.filter { it.isNotBlank() } }
    val hasVibe = lines.isNotEmpty()
    var showVibe by remember { mutableStateOf(false) }
    var lineIndex by remember { mutableIntStateOf(0) }
    var hasOverflow by remember { mutableStateOf(false) }
    var viewportWidthPx by remember { mutableIntStateOf(0) }

    LaunchedEffect(screenTitle, lines) {
        showVibe = false
        lineIndex = 0
        if (lines.isEmpty()) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                showVibe = false
                delay(TITLE_HOLD_MS)
                showVibe = true
                delay(VIBE_HOLD_MS)
                lineIndex = (lineIndex + 1) % lines.size
            }
        }
    }

    val vibeLine = if (hasVibe) lines[lineIndex.mod(lines.size)] else ""
    val displayText = if (showVibe && hasVibe) vibeLine else screenTitle
    LaunchedEffect(displayText) { hasOverflow = false }
    val textStyle = TextStyle(
        fontFamily = PixelHeaderFont,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        letterSpacing = 0.4.sp
    )
    val edgeFadeModifier = if (hasOverflow) {
        Modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.horizontalGradient(
                        0f to Color.Transparent,
                        0.08f to Color.Black,
                        0.92f to Color.Black,
                        1f to Color.Transparent
                    ),
                    blendMode = BlendMode.DstIn
                )
            }
    } else {
        Modifier
    }

    Box(
        modifier
            .fillMaxWidth()
            .onSizeChanged { viewportWidthPx = it.width }
            .then(edgeFadeModifier)
    ) {
        AnimatedContent(
            targetState = displayText,
            transitionSpec = {
                (slideInVertically(tween(280)) { height -> height } + fadeIn(tween(280))) togetherWith
                    (slideOutVertically(tween(220)) { height -> -height } + fadeOut(tween(220))) using
                    SizeTransform(clip = false)
            },
            label = "PixelVibeHeader",
            modifier = Modifier.fillMaxWidth()
        ) { text ->
            Text(
                text = text,
                style = textStyle,
                color = colors.textPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                onTextLayout = { result ->
                    hasOverflow = result.hasVisualOverflow ||
                        (viewportWidthPx > 0 && result.size.width > viewportWidthPx)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .basicMarquee(
                        iterations = Int.MAX_VALUE,
                        initialDelayMillis = 900,
                        velocity = 28.dp
                    )
            )
        }
    }
}
