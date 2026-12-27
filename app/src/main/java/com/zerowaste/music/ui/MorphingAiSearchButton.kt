package com.zerowaste.music.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.zerowaste.music.ui.theme.BackdropRecordings
import com.zerowaste.music.ui.theme.LocalLiquidGlassColors
import com.zerowaste.music.voice.VoiceCommandRecognizer
import com.zerowaste.music.voice.VoiceUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class AiSearchUiMode {
    Collapsed,
    TextExpanded
}

private val PillShape = RoundedCornerShape(28.dp)
private val ButtonSize = 56.dp
private const val LightBlurDp = 10f
private const val DarkBlurDp = 10f
private const val LensEdgeDp = 14f
private const val LensBendDp = 22f
private const val VoiceStartFallbackMs = 6_000L
private const val VoicePreviewAutoSubmitMs = 1_500L
private val ObsidianGlass = Color(0xFF0E1016)

private val RainbowColors = listOf(
    Color(0xFF3B82F6),
    Color(0xFFEC4899),
    Color(0xFF22C55E),
    Color(0xFFF59E0B),
    Color(0xFF3B82F6)
)

private const val CometDurationMs = 950
private const val CometFadeStart = 0.75f
private val CometColors = listOf(
    Color.Transparent,
    Color.Transparent,
    Color(0xFF3B82F6),
    Color(0xFFEC4899),
    Color(0xFF22C55E),
    Color(0xFFF59E0B),
    Color.Transparent
)
private val CometStops = listOf(0f, 0.65f, 0.72f, 0.79f, 0.86f, 0.93f, 1f)

private class CometSweepBrush(
    private val center: Offset,
    private val rotation: Float,
    private val colors: List<Color>
) : ShaderBrush() {
    override fun createShader(size: Size): Shader {
        val shader = android.graphics.SweepGradient(
            center.x,
            center.y,
            colors.map { it.toArgb() }.toIntArray(),
            CometStops.toFloatArray()
        )
        shader.setLocalMatrix(android.graphics.Matrix().apply { postRotate(rotation, center.x, center.y) })
        return shader
    }

    override fun equals(other: Any?): Boolean =
        other is CometSweepBrush && other.center == center && other.rotation == rotation && other.colors == colors

    override fun hashCode(): Int = (center.hashCode() * 31 + rotation.hashCode()) * 31 + colors.hashCode()
}

private val GlassHairline = Color.White.copy(alpha = 0.12f)
private val CoralTint = Color(0xFFFF6B6B)
private val DarkInnerGlow = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.24f),
    0.35f to Color.White.copy(alpha = 0.05f),
    1f to Color.Transparent
)
private val LightInnerGlow = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.50f),
    0.35f to Color.White.copy(alpha = 0.14f),
    1f to Color.White.copy(alpha = 0.03f)
)

private fun rainbowColorAt(phase: Float): Color {
    val t = phase.coerceIn(0f, 1f) * (RainbowColors.size - 1)
    val index = t.toInt().coerceAtMost(RainbowColors.size - 2)
    return lerp(RainbowColors[index], RainbowColors[index + 1], t - index)
}

@Composable
private fun Modifier.aiLiquidGlass(
    backdrop: LayerBackdrop?,
    useBlur: Boolean,
    shape: Shape,
    drawNeutralRim: Boolean
): Modifier {
    val colors = LocalLiquidGlassColors.current
    val isLight = colors.isLight
    val blurred = useBlur && backdrop != null
    val fill = if (isLight) {
        if (blurred) Color.White.copy(alpha = 0.10f) else colors.surfaceGlass.copy(alpha = 0.26f)
    } else if (blurred) {
        Color(0xFF0B101B).copy(alpha = 0.14f)
    } else {
        ObsidianGlass.copy(alpha = 0.55f)
    }
    return this
        .then(
            if (blurred) {
                Modifier.drawBackdrop(
                    backdrop = backdrop,
                    shape = { shape },
                    effects = {
                        vibrancy()
                        blur((if (isLight) LightBlurDp else DarkBlurDp).dp.toPx())
                        lens(
                            refractionHeight = LensEdgeDp.dp.toPx(),
                            refractionAmount = LensBendDp.dp.toPx(),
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
        .drawBehind { drawRect(if (isLight) LightInnerGlow else DarkInnerGlow) }
        .then(
            if (drawNeutralRim) {
                Modifier.border(0.5.dp, GlassHairline, shape)
            } else {
                Modifier
            }
        )
}

private fun triggerLongPressHaptic(context: Context, view: View) {
    val vibrated = runCatching {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator?.hasVibrator() == true) {
            vibrator.vibrate(
                VibrationEffect.createOneShot(35L, VibrationEffect.DEFAULT_AMPLITUDE)
            )
            true
        } else {
            false
        }
    }.getOrDefault(false)
    if (!vibrated) {
        @Suppress("DEPRECATION")
        view.performHapticFeedback(
            HapticFeedbackConstants.LONG_PRESS,
            HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
        )
    }
}

@Composable
fun MorphingAiSearchButton(
    query: String,
    onQueryChange: (String) -> Unit,
    voiceState: VoiceUiState,
    isRouting: Boolean,
    onSubmit: () -> Unit,
    onToggleVoice: () -> Unit,
    dismissKeyboard: () -> Unit,
    backdrop: LayerBackdrop?,
    useBlur: Boolean,
    modifier: Modifier = Modifier,
    rmsFlow: StateFlow<Float>? = null,
    onExpandedChange: (Boolean) -> Unit = {}
) {
    val colors = LocalLiquidGlassColors.current
    val context = LocalContext.current
    val view = LocalView.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    var mode by remember { mutableStateOf(AiSearchUiMode.Collapsed) }
    var hasSeenListeningActive by remember { mutableStateOf(false) }
    var voiceStartPending by remember { mutableStateOf(false) }
    var voiceSessionActive by remember { mutableStateOf(false) }
    var autoSubmitPending by remember { mutableStateOf(false) }
    var autoSubmitTick by remember { mutableStateOf(0) }
    val uiPreviewTranscript by VoiceCommandRecognizer.uiPreviewTranscript.collectAsState()

    val fallbackRmsFlow = remember { MutableStateFlow(0f) }
    val activeRmsFlow = rmsFlow ?: fallbackRmsFlow
    val streamRms by activeRmsFlow.collectAsState()
    val isListening = voiceState is VoiceUiState.Listening
    val partialText = (voiceState as? VoiceUiState.Listening)?.partialText.orEmpty()
    val rawRms = if (rmsFlow != null) streamRms else (voiceState as? VoiceUiState.Listening)?.rmsLevel ?: 0f
    val capturing = isListening || voiceStartPending

    LaunchedEffect(voiceState) {
        if (!voiceSessionActive) return@LaunchedEffect
        when (voiceState) {
            is VoiceUiState.Listening -> {
                hasSeenListeningActive = true
                voiceStartPending = false
            }
            is VoiceUiState.Result -> {
                voiceSessionActive = false
                hasSeenListeningActive = false
                voiceStartPending = false
                if (mode == AiSearchUiMode.TextExpanded) {
                    dismissKeyboard()
                    mode = AiSearchUiMode.Collapsed
                }
            }
            is VoiceUiState.Error, VoiceUiState.Idle -> {
                voiceSessionActive = false
                hasSeenListeningActive = false
                voiceStartPending = false
                if (mode == AiSearchUiMode.TextExpanded) {
                    focusRequester.requestFocus()
                    keyboardController?.show()
                }
            }
        }
    }

    LaunchedEffect(voiceStartPending) {
        if (!voiceStartPending) return@LaunchedEffect
        delay(VoiceStartFallbackMs)
        if (voiceStartPending && !hasSeenListeningActive) {
            voiceStartPending = false
            voiceSessionActive = false
        }
    }

    LaunchedEffect(mode) {
        onExpandedChange(mode == AiSearchUiMode.TextExpanded)
        if (mode == AiSearchUiMode.TextExpanded) {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    val cometSweep = remember { Animatable(0f) }
    LaunchedEffect(mode) {
        cometSweep.snapTo(0f)
        if (mode != AiSearchUiMode.Collapsed) {
            cometSweep.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = CometDurationMs, easing = FastOutSlowInEasing)
            )
        }
    }

    LaunchedEffect(uiPreviewTranscript) {
        val transcript = uiPreviewTranscript?.trim().orEmpty()
        if (transcript.isEmpty()) return@LaunchedEffect
        VoiceCommandRecognizer.consumeUiPreview()
        if (mode != AiSearchUiMode.TextExpanded) mode = AiSearchUiMode.TextExpanded
        onQueryChange(transcript)
        autoSubmitPending = true
        autoSubmitTick++
    }

    val collapse: () -> Unit = {
        if (isListening) onToggleVoice()
        autoSubmitPending = false
        voiceSessionActive = false
        hasSeenListeningActive = false
        voiceStartPending = false
        dismissKeyboard()
        mode = AiSearchUiMode.Collapsed
    }
    val submitAndCollapse: () -> Unit = {
        if (isListening) onToggleVoice()
        autoSubmitPending = false
        voiceSessionActive = false
        hasSeenListeningActive = false
        voiceStartPending = false
        dismissKeyboard()
        onSubmit()
        mode = AiSearchUiMode.Collapsed
    }
    val toggleInlineVoice: () -> Unit = {
        autoSubmitPending = false
        if (isListening || voiceStartPending) {
            if (isListening) onToggleVoice()
            hasSeenListeningActive = false
            voiceStartPending = false
            focusRequester.requestFocus()
            keyboardController?.show()
        } else {
            val hasPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            VoiceCommandRecognizer.requestUiPreview()
            if (!hasPermission) {
                onToggleVoice()
            } else {
                triggerLongPressHaptic(context, view)
                hasSeenListeningActive = false
                voiceStartPending = true
                voiceSessionActive = true
                onToggleVoice()
            }
        }
    }

    LaunchedEffect(autoSubmitPending, autoSubmitTick) {
        if (!autoSubmitPending) return@LaunchedEffect
        delay(VoicePreviewAutoSubmitMs)
        autoSubmitPending = false
        submitAndCollapse()
    }

    BackHandler(enabled = mode != AiSearchUiMode.Collapsed) {
        collapse()
    }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterEnd
    ) {
        AnimatedContent(
            targetState = mode,
            transitionSpec = {
                (fadeIn(tween(180)) + scaleIn(
                    initialScale = 0.92f,
                    animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)
                )) togetherWith (fadeOut(tween(140)) + scaleOut(targetScale = 0.92f))
            },
            label = "ai-search-morph"
        ) { currentMode ->
            when (currentMode) {
                AiSearchUiMode.Collapsed -> {
                    Box(
                        modifier = Modifier
                            .size(ButtonSize)
                            .aiLiquidGlass(
                                backdrop = backdrop,
                                useBlur = useBlur,
                                shape = CircleShape,
                                drawNeutralRim = true
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                mode = AiSearchUiMode.TextExpanded
                            }
                            .semantics { contentDescription = "AI search. Tap to expand." },
                        contentAlignment = Alignment.Center
                    ) {
                        AiSparkleIcon(
                            tint = colors.textPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                AiSearchUiMode.TextExpanded -> {
                    RainbowGlowPill(
                        backdrop = backdrop,
                        useBlur = useBlur,
                        sweepProgress = cometSweep.value,
                        paddingStart = 16.dp,
                        paddingEnd = 6.dp
                    ) {
                        if (isRouting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = colors.textPrimary,
                                strokeWidth = 1.5.dp
                            )
                        } else {
                            AiSparkleIcon(
                                tint = colors.textPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        val smoothedRms by animateFloatAsState(
                            targetValue = if (isListening) rawRms.coerceIn(0f, 1f) else 0f,
                            animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow),
                            label = "inline-mic-rms"
                        )
                        val pulsePhase by rememberInfiniteTransition(label = "inline-mic-pulse").animateFloat(
                            initialValue = 0f,
                            targetValue = 1f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(durationMillis = 720, easing = FastOutSlowInEasing),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "inline-mic-pulse-phase"
                        )
                        val chromaPhase by rememberInfiniteTransition(label = "inline-mic-chroma").animateFloat(
                            initialValue = 0f,
                            targetValue = 1f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(durationMillis = 2200, easing = LinearEasing),
                                repeatMode = RepeatMode.Restart
                            ),
                            label = "inline-mic-chroma-phase"
                        )
                        val accentTint = rainbowColorAt(chromaPhase)
                        val micScale = if (capturing) 1f + 0.18f * pulsePhase + 0.18f * smoothedRms else 1f

                        val livePartial = partialText.trim()
                        val displayText = if (capturing && livePartial.isNotEmpty()) livePartial else query
                        Box(Modifier.weight(1f)) {
                            if (displayText.isEmpty()) {
                                if (capturing) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            Modifier
                                                .size(6.dp)
                                                .graphicsLayer { alpha = 0.35f + 0.65f * pulsePhase }
                                                .background(CoralTint, CircleShape)
                                        )
                                        Text(
                                            text = "Listening...",
                                            color = if (colors.isLight) colors.textSecondary else Color.White.copy(alpha = 0.65f),
                                            fontSize = 14.sp,
                                            maxLines = 1
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "Ask AI or search...",
                                        color = if (colors.isLight) colors.textSecondary else Color.White.copy(alpha = 0.65f),
                                        fontSize = 14.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                            BasicTextField(
                                value = displayText,
                                onValueChange = {
                                    if (!capturing) {
                                        autoSubmitPending = false
                                        onQueryChange(it)
                                    }
                                },
                                readOnly = capturing,
                                singleLine = true,
                                textStyle = TextStyle(color = colors.textPrimary, fontSize = 14.sp),
                                cursorBrush = SolidColor(colors.textPrimary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { submitAndCollapse() }),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester)
                                    .padding(vertical = 8.dp)
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (query.isNotBlank() && !capturing) {
                                IconButton(
                                    onClick = submitAndCollapse,
                                    enabled = !isRouting,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        LiquidGlassIcons.Send,
                                        contentDescription = "Search",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = toggleInlineVoice,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    LiquidGlassIcons.Mic,
                                    contentDescription = if (capturing) "Stop voice search" else "Voice search",
                                    tint = if (capturing) {
                                        lerp(CoralTint, accentTint, 0.35f * pulsePhase)
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier
                                        .size(18.dp)
                                        .graphicsLayer {
                                            scaleX = micScale
                                            scaleY = micScale
                                        }
                                )
                            }

                            IconButton(
                                onClick = collapse,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    LiquidGlassIcons.Clear,
                                    contentDescription = "Close search",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp)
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
private fun RainbowGlowPill(
    backdrop: LayerBackdrop?,
    useBlur: Boolean,
    sweepProgress: Float,
    paddingStart: Dp,
    paddingEnd: Dp,
    content: @Composable RowScope.() -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .drawWithContent {
                drawContent()
                val fade = ((1f - sweepProgress) / (1f - CometFadeStart)).coerceIn(0f, 1f)
                if (fade <= 0f) return@drawWithContent
                val corner = CornerRadius(size.height / 2f, size.height / 2f)
                val rotation = sweepProgress * 360f
                val bloom = CometColors.map { it.copy(alpha = it.alpha * 0.22f * fade) }
                val core = CometColors.map { it.copy(alpha = it.alpha * fade) }
                drawRoundRect(
                    brush = CometSweepBrush(center, rotation, bloom),
                    cornerRadius = corner,
                    style = Stroke(width = 4.dp.toPx())
                )
                drawRoundRect(
                    brush = CometSweepBrush(center, rotation, core),
                    cornerRadius = corner,
                    style = Stroke(width = 2.dp.toPx())
                )
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(ButtonSize)
                .aiLiquidGlass(
                    backdrop = backdrop,
                    useBlur = useBlur,
                    shape = PillShape,
                    drawNeutralRim = true
                )
                .padding(start = paddingStart, end = paddingEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun AiSparkleIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val outer = minOf(w, h) * 0.46f
        val inner = outer * 0.28f
        val main = Path().apply {
            moveTo(cx, cy - outer)
            quadraticTo(cx + inner * 0.45f, cy - inner * 0.45f, cx + outer, cy)
            quadraticTo(cx + inner * 0.45f, cy + inner * 0.45f, cx, cy + outer)
            quadraticTo(cx - inner * 0.45f, cy + inner * 0.45f, cx - outer, cy)
            quadraticTo(cx - inner * 0.45f, cy - inner * 0.45f, cx, cy - outer)
            close()
        }
        drawPath(main, color = tint)

        val sx = cx + outer * 0.62f
        val sy = cy - outer * 0.62f
        val sr = outer * 0.26f
        val si = sr * 0.30f
        val small = Path().apply {
            moveTo(sx, sy - sr)
            quadraticTo(sx + si * 0.4f, sy - si * 0.4f, sx + sr, sy)
            quadraticTo(sx + si * 0.4f, sy + si * 0.4f, sx, sy + sr)
            quadraticTo(sx - si * 0.4f, sy + si * 0.4f, sx - sr, sy)
            quadraticTo(sx - si * 0.4f, sy - si * 0.4f, sx, sy - sr)
            close()
        }
        drawPath(small, color = tint.copy(alpha = 0.85f))
    }
}