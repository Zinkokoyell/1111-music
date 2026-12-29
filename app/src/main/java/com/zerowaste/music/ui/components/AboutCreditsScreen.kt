package com.zerowaste.music.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.zerowaste.music.BuildConfig
import com.zerowaste.music.R
import com.zerowaste.music.ui.clearLiquidGlass
import com.zerowaste.music.ui.theme.BackdropRecordings
import com.zerowaste.music.ui.theme.pressScale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val NothingDotFont = FontFamily(
    Font(
        resId = R.font.pixel_header,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(650),
            FontVariation.Setting("ROND", 100f)
        )
    )
)

private val GuideBodyColor = Color.White.copy(alpha = 0.78f)
private val GuideAccent = Color(0xFFFA243C)
private const val GuideResumeDelayMs = 1_500L
private const val GuideSpeedDpPerSecond = 26f

@Composable
fun AboutCreditsDialog(onDismissRequest: () -> Unit) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        AboutCreditsScreen(onClose = onDismissRequest)
    }
}

@Composable
fun AboutCreditsScreen(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    var manuallyPaused by remember { mutableStateOf(false) }
    var lastInteractionAt by remember { mutableLongStateOf(0L) }
    val pixelsPerSecond = with(density) { GuideSpeedDpPerSecond.dp.toPx() }
    val captureLayer = rememberGraphicsLayer()
    val backdrop = rememberLayerBackdrop(captureLayer) {
        drawRect(Color.Black)
        drawContent()
        BackdropRecordings.recorded()
    }
    val toggleInteraction = remember { MutableInteractionSource() }
    val closeInteraction = remember { MutableInteractionSource() }

    LaunchedEffect(scrollState) {
        snapshotFlow { scrollState.isScrollInProgress }.collect {
            lastInteractionAt = System.currentTimeMillis()
        }
    }

    LaunchedEffect(scrollState, manuallyPaused) {
        if (manuallyPaused) return@LaunchedEffect
        var lastFrame = 0L
        var carry = 0f
        while (isActive) {
            var step = 0
            withFrameNanos { now ->
                val dt = if (lastFrame == 0L) 0f else ((now - lastFrame) / 1_000_000_000f).coerceAtMost(0.05f)
                lastFrame = now
                val idle = System.currentTimeMillis() - lastInteractionAt
                if (!scrollState.isScrollInProgress && idle >= GuideResumeDelayMs) {
                    carry += pixelsPerSecond * dt
                    val whole = carry.toInt()
                    if (whole > 0) {
                        carry -= whole
                        step = whole
                    }
                }
            }
            if (step > 0 && scrollState.maxValue > 0) {
                if (scrollState.value >= scrollState.maxValue) {
                    scrollState.scrollTo(0)
                    delay(600L)
                } else {
                    scrollState.scrollTo((scrollState.value + step).coerceAtMost(scrollState.maxValue))
                }
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 28.dp)
            ) {
                Spacer(Modifier.statusBarsPadding().height(112.dp))
                Text(
                    "1111 MUSIC",
                    color = Color.White,
                    fontFamily = NothingDotFont,
                    fontSize = 34.sp,
                    lineHeight = 40.sp,
                    letterSpacing = 1.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "v${BuildConfig.VERSION_NAME}",
                    color = GuideAccent,
                    fontFamily = NothingDotFont,
                    fontSize = 12.sp,
                    letterSpacing = 2.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(56.dp))

                GuideSection(
                    title = "WHAT YOU CAN DO",
                    bullets = listOf(
                        "Offline-first library with chunked downloads for your tracks.",
                        "3-tier voice control: local rules → on-device semantic → optional Cloud / Gemini.",
                        "Myanmar FM live radio, custom playlists and favorites.",
                        "16-band equalizer, crossfade and gapless playback.",
                        "GitHub OTA updates to keep the app up to date."
                    )
                )
                Spacer(Modifier.height(44.dp))
                GuideSection(
                    title = "WHAT TO AVOID",
                    bullets = listOf(
                        "Avoid clearing app data if you want to keep downloaded offline tracks.",
                        "Never share your personal Gemini API key with anyone.",
                        "Keep media and notification permissions enabled for uninterrupted background playback."
                    )
                )
                Spacer(Modifier.height(44.dp))
                GuideSection(
                    title = "ARCHITECTURE",
                    bullets = listOf(
                        "Jetpack Compose + Material 3 interface driven by a single MusicViewModel state holder.",
                        "Media3 / ExoPlayer playback behind a foreground media service.",
                        "Room database for library, playlists, favorites and learned voice aliases.",
                        "Voice pipeline: local rules → on-device semantic matching → optional Gemini cloud tier.",
                        "GitHub OTA update manager for release checks and in-app installs."
                    )
                )
                Spacer(Modifier.height(44.dp))

                Text(
                    "CREDITS & LICENSE",
                    color = Color.White,
                    fontFamily = NothingDotFont,
                    fontSize = 16.sp,
                    letterSpacing = 1.5.sp
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .width(44.dp)
                        .height(2.dp)
                        .background(GuideAccent, RoundedCornerShape(1.dp))
                )
                Spacer(Modifier.height(18.dp))
                Text(
                    "v${BuildConfig.VERSION_NAME}",
                    color = Color.White,
                    fontFamily = NothingDotFont,
                    fontSize = 14.sp,
                    letterSpacing = 1.sp
                )
                Spacer(Modifier.height(14.dp))
                GuideLine("Designed & Built by Zin Ko Ko Yell")
                GuideLine("© 2026 Zin Ko Ko Yell · MIT License")
                GuideLine("github.com/Zinkokoyell/1111-music", color = Color.White.copy(alpha = 0.92f))

                Spacer(Modifier.height(56.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Color.White.copy(alpha = 0.10f))
                )
                Spacer(Modifier.height(20.dp))
                Text(
                    "Made with care for music lovers in Myanmar and beyond.",
                    color = Color.White.copy(alpha = 0.45f),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.navigationBarsPadding().height(160.dp))
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .height(120.dp)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.92f),
                            0.55f to Color.Black.copy(alpha = 0.58f),
                            1f to Color.Transparent
                        )
                    )
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .height(56.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))
                        )
                    )
            )
        }

        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .align(Alignment.TopCenter)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val toggleLabel = if (manuallyPaused) "RESUME" else "PAUSE"
            Row(
                Modifier
                    .pressScale(toggleInteraction)
                    .clearLiquidGlass(
                        backdrop = backdrop,
                        useBlur = true,
                        shape = CircleShape
                    )
                    .padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = { manuallyPaused = !manuallyPaused },
                    interactionSource = toggleInteraction,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        if (manuallyPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = if (manuallyPaused) "Resume auto-scroll" else "Pause auto-scroll",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    toggleLabel,
                    color = Color.White.copy(alpha = 0.72f),
                    fontFamily = NothingDotFont,
                    fontSize = 10.sp,
                    letterSpacing = 1.sp
                )
            }
            IconButton(
                onClick = onClose,
                interactionSource = closeInteraction,
                modifier = Modifier
                    .size(42.dp)
                    .pressScale(closeInteraction)
                    .clearLiquidGlass(
                        backdrop = backdrop,
                        useBlur = true,
                        shape = CircleShape
                    )
            ) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "Close",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun GuideSection(title: String, bullets: List<String>) {
    Text(
        title,
        color = Color.White,
        fontFamily = NothingDotFont,
        fontSize = 16.sp,
        letterSpacing = 1.5.sp
    )
    Spacer(Modifier.height(6.dp))
    Box(
        Modifier
            .width(44.dp)
            .height(2.dp)
            .background(GuideAccent, RoundedCornerShape(1.dp))
    )
    Spacer(Modifier.height(18.dp))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        bullets.forEach { bullet ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("•", color = GuideAccent, fontSize = 15.sp, lineHeight = 22.sp)
                Text(
                    bullet,
                    color = GuideBodyColor,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun GuideLine(text: String, color: Color = GuideBodyColor) {
    Text(
        text,
        color = color,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}
