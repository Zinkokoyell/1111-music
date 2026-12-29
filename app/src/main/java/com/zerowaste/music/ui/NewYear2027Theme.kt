package com.zerowaste.music.ui

import android.content.Context
import android.graphics.Paint as AndroidPaint
import android.graphics.RuntimeShader as AndroidRuntimeShader
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zerowaste.music.R
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

val NEW_YEAR_2027_START: LocalDate = LocalDate.of(2026, 12, 28)
val NEW_YEAR_2027_END: LocalDate = LocalDate.of(2027, 1, 5)

fun isNewYear2027Window(date: LocalDate = LocalDate.now()): Boolean =
    !date.isBefore(NEW_YEAR_2027_START) && !date.isAfter(NEW_YEAR_2027_END)

object NewYear2027Prefs {
    private const val PREFS_NAME = "seasonal_theme_prefs"
    private const val KEY_ENABLED = "new_year_2027_enabled"

    @Volatile
    private var loaded = false
    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _enabled.value = prefs.getBoolean(KEY_ENABLED, true)
            loaded = true
        }
    }

    fun setEnabled(context: Context, value: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_ENABLED, value).apply()
        loaded = true
        _enabled.value = value
    }
}

@Composable
fun rememberNewYear2027Enabled(): Boolean {
    if (!isNewYear2027Window()) return false
    val context = LocalContext.current
    remember(context) { NewYear2027Prefs.ensureLoaded(context) }
    val enabled by NewYear2027Prefs.enabled.collectAsState()
    return enabled
}

fun Modifier.observeIdleInteraction(onInteraction: () -> Unit): Modifier =
    pointerInput(onInteraction) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent(PointerEventPass.Initial)
                onInteraction()
            }
        }
    }

@Composable
fun rememberIdleFrostAlpha(active: Boolean, interactionTick: Int): Float {
    if (!active) return 0f
    var frosted by remember { mutableStateOf(false) }
    LaunchedEffect(active, interactionTick) {
        frosted = false
        delay(5_000L)
        frosted = true
    }
    val alpha by animateFloatAsState(
        targetValue = if (frosted) 1f else 0f,
        animationSpec = tween(durationMillis = if (frosted) 1_500 else 300),
        label = "ny2027-frost-alpha"
    )
    return alpha
}

private const val ICE_RIM_SHADER = """
uniform float2 iResolution;
uniform float iCorner;
uniform float iFrost;

float hash21(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + float2(45.32, 45.32));
    return fract(p.x * p.y);
}

float vnoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + float2(1.0, 0.0));
    float c = hash21(i + float2(0.0, 1.0));
    float d = hash21(i + float2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float crystalFbm(float2 p) {
    float s = 0.0;
    float amp = 0.55;
    for (int i = 0; i < 4; i++) {
        float n = vnoise(p);
        float ridge = 1.0 - abs(n * 2.0 - 1.0);
        s += amp * ridge * ridge;
        p = p * 2.11 + float2(5.3, 13.7);
        amp *= 0.5;
    }
    return clamp(s, 0.0, 1.0);
}

float driftFbm(float2 p) {
    float s = 0.0;
    float amp = 0.5;
    for (int i = 0; i < 3; i++) {
        s += amp * vnoise(p);
        p = p * 2.03 + float2(17.1, 9.2);
        amp *= 0.5;
    }
    return s;
}

float sdRoundedBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r, r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0, 0.0))) - r;
}

half4 main(float2 fragCoord) {
    float2 halfSize = 0.5 * iResolution;
    float2 p = fragCoord - halfSize;
    float r = clamp(iCorner, 0.0, min(halfSize.x, halfSize.y));
    float d = sdRoundedBox(p, halfSize, r);
    float minDim = min(halfSize.x, halfSize.y) * 2.0;
    float rimW = clamp(minDim * 0.11, 5.0, 22.0);
    float edge = smoothstep(-rimW, 0.0, d);
    float crisp = smoothstep(-1.6, 0.0, d);
    float grain = crystalFbm(fragCoord * 0.075);
    float drift = driftFbm(fragCoord * 0.035 + float2(11.0, 3.0));
    float veins = smoothstep(0.34, 0.82, grain * 0.72 + drift * 0.38);
    float rim = edge * (0.22 + 0.78 * veins);
    float cornerMask = 0.0;
    if (r > 0.5) {
        float2 cc = abs(p) - (halfSize - float2(r, r));
        cornerMask = 1.0 - smoothstep(r * 0.15, r * 1.9, length(cc));
    }
    float corner = smoothstep(-rimW * 2.4, 0.0, d) * cornerMask * (0.20 + 0.80 * veins);
    float alpha = clamp(rim * 0.85 + corner * 0.45 + crisp * (0.30 + 0.45 * veins), 0.0, 1.0) * iFrost;
    float3 iceCyan = float3(0.490, 0.827, 0.988);
    float3 iceWhite = float3(0.878, 0.949, 0.996);
    float3 col = mix(iceCyan, iceWhite, clamp(veins * 0.65 + crisp * 0.35, 0.0, 1.0));
    half a = half(alpha);
    return half4(half3(col.x * alpha, col.y * alpha, col.z * alpha), a);
}
"""

fun Modifier.newYear2027FrostRim(
    frostAlpha: Float,
    shape: Shape
): Modifier {
    if (frostAlpha <= 0.005f) return this
    return this.drawWithContent {
        drawContent()
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@drawWithContent
        val outline = shape.createOutline(size, layoutDirection, this)
        val clip = Path().apply {
            when (outline) {
                is Outline.Rectangle -> addRect(outline.rect)
                is Outline.Rounded -> addRoundRect(outline.roundRect)
                is Outline.Generic -> addPath(outline.path)
            }
        }
        val a = frostAlpha.coerceIn(0f, 1f)

        if (Build.VERSION.SDK_INT >= 33) {
            val cornerPx = when (outline) {
                is Outline.Rounded -> outline.roundRect.topLeftCornerRadius.x.coerceAtMost(min(w, h) * 0.5f)
                is Outline.Rectangle -> 0f
                is Outline.Generic -> 0f
            }
            val drawn = runCatching {
                val shader = AndroidRuntimeShader(ICE_RIM_SHADER)
                shader.setFloatUniform("iResolution", w, h)
                shader.setFloatUniform("iCorner", cornerPx)
                shader.setFloatUniform("iFrost", a)
                val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG)
                paint.shader = shader
                clipPath(clip) {
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawRect(0f, 0f, w, h, paint)
                    }
                }
                true
            }.getOrDefault(false)
            if (drawn) return@drawWithContent
        }

        val iceWhite = Color(0xFFE0F2FE)
        val iceSoft = Color(0xFFBAE6FD)
        val iceCyan = Color(0xFF7DD3FC)
        val feather = 18.dp.toPx().coerceAtMost(min(w, h) * 0.30f)

        clipPath(clip) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(iceWhite.copy(alpha = 0.34f * a), iceSoft.copy(alpha = 0.16f * a), Color.Transparent),
                    startY = 0f,
                    endY = feather
                ),
                size = Size(w, feather)
            )
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, iceSoft.copy(alpha = 0.14f * a), iceCyan.copy(alpha = 0.30f * a)),
                    startY = h - feather,
                    endY = h
                ),
                topLeft = Offset(0f, h - feather),
                size = Size(w, feather)
            )
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(iceWhite.copy(alpha = 0.28f * a), iceCyan.copy(alpha = 0.12f * a), Color.Transparent),
                    startX = 0f,
                    endX = feather
                ),
                size = Size(feather, h)
            )
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, iceCyan.copy(alpha = 0.12f * a), iceWhite.copy(alpha = 0.28f * a)),
                    startX = w - feather,
                    endX = w
                ),
                topLeft = Offset(w - feather, 0f),
                size = Size(feather, h)
            )
            val sheenRadius = min(w, h) * 0.55f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(iceWhite.copy(alpha = 0.30f * a), iceSoft.copy(alpha = 0.12f * a), Color.Transparent),
                    center = Offset(0f, 0f),
                    radius = sheenRadius
                ),
                center = Offset(0f, 0f),
                radius = sheenRadius
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(iceSoft.copy(alpha = 0.18f * a), Color.Transparent),
                    center = Offset(w, h),
                    radius = sheenRadius * 0.8f
                ),
                center = Offset(w, h),
                radius = sheenRadius * 0.8f
            )

            val stroke = 0.75.dp.toPx()
            val inset = stroke * 0.5f
            val rimBrush = Brush.linearGradient(
                colors = listOf(
                    iceWhite.copy(alpha = 0.92f * a),
                    iceSoft.copy(alpha = 0.58f * a),
                    iceCyan.copy(alpha = 0.48f * a),
                    iceWhite.copy(alpha = 0.86f * a)
                ),
                start = Offset.Zero,
                end = Offset(w, h)
            )
            val rimStyle = Stroke(width = stroke)
            when (outline) {
                is Outline.Rounded -> {
                    val rr = outline.roundRect
                    val corner = (min(rr.topLeftCornerRadius.x, rr.topLeftCornerRadius.y) - inset).coerceAtLeast(0f)
                    drawRoundRect(
                        brush = rimBrush,
                        topLeft = Offset(inset, inset),
                        size = Size((w - stroke).coerceAtLeast(0f), (h - stroke).coerceAtLeast(0f)),
                        cornerRadius = CornerRadius(corner, corner),
                        style = rimStyle
                    )
                }
                is Outline.Rectangle -> drawRect(
                    brush = rimBrush,
                    topLeft = Offset(inset, inset),
                    size = Size((w - stroke).coerceAtLeast(0f), (h - stroke).coerceAtLeast(0f)),
                    style = rimStyle
                )
                is Outline.Generic -> drawPath(outline.path, rimBrush, style = rimStyle)
            }
        }
    }
}

private val GeminiFireworkPalette = listOf(
    Color(0xFF38BDF8),
    Color(0xFF818CF8),
    Color(0xFFE879F9),
    Color(0xFFF472B6),
    Color(0xFF22D3EE)
)

private const val TRAIL_POINTS = 7

private class FireworkSpark(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    val color: Color,
    val sizeScale: Float,
    val twinklePhase: Float
) {
    val trailX = FloatArray(TRAIL_POINTS)
    val trailY = FloatArray(TRAIL_POINTS)
    var trailCount = 0

    init {
        pushTrail()
    }

    fun pushTrail() {
        val n = min(trailCount + 1, TRAIL_POINTS)
        for (i in n - 1 downTo 1) {
            trailX[i] = trailX[i - 1]
            trailY[i] = trailY[i - 1]
        }
        trailX[0] = x
        trailY[0] = y
        trailCount = n
    }

    fun step(dt: Float, gravity: Float, drag: Float) {
        vy += gravity * dt
        val dragStep = drag.pow(dt * 60f)
        vx *= dragStep
        vy *= dragStep
        x += vx * dt
        y += vy * dt
        pushTrail()
    }
}

private class FireworkEmber(
    val ox: Float,
    val oy: Float,
    val phase: Float,
    val speed: Float,
    val color: Color,
    val sizeScale: Float
)

private class FireworkBurst(
    val anchorX: Float,
    val anchorY: Float,
    var age: Float,
    val duration: Float,
    val gravity: Float,
    val sparks: Array<FireworkSpark>,
    val embers: Array<FireworkEmber>
) {
    fun step(dt: Float) {
        for (s in sparks) s.step(dt, gravity, 0.982f)
    }
}

private fun spawnBurst(random: Random, primaryRight: Boolean): FireworkBurst {
    val anchorX = if (primaryRight) {
        0.64f + random.nextFloat() * 0.30f
    } else {
        0.07f + random.nextFloat() * 0.24f
    }
    val anchorY = if (primaryRight) {
        0.55f + random.nextFloat() * 0.12f
    } else {
        0.60f + random.nextFloat() * 0.12f
    }
    val count = if (primaryRight) 20 + random.nextInt(6) else 13 + random.nextInt(4)
    val baseColor = GeminiFireworkPalette[random.nextInt(GeminiFireworkPalette.size)]
    val accentColor = GeminiFireworkPalette[random.nextInt(GeminiFireworkPalette.size)]
    val radiusScale = if (primaryRight) 1.0f + random.nextFloat() * 0.40f else 0.62f + random.nextFloat() * 0.28f
    val sparks = Array(count) { i ->
        val angle = (2.0 * PI * i / count).toFloat() + (random.nextFloat() - 0.5f) * 0.20f
        val ring = if (i % 4 == 0) 0.62f else 1f
        val speed = (0.34f + random.nextFloat() * 0.24f) * radiusScale * ring
        val color = when {
            i % 5 == 0 -> Color.White
            i % 3 == 0 -> accentColor
            else -> baseColor
        }
        FireworkSpark(
            x = 0f,
            y = 0f,
            vx = cos(angle) * speed,
            vy = sin(angle) * speed,
            color = color,
            sizeScale = 0.75f + random.nextFloat() * 0.55f,
            twinklePhase = random.nextFloat() * 6.283f
        )
    }
    val emberCount = 8 + random.nextInt(5)
    val embers = Array(emberCount) {
        val a = random.nextFloat() * 6.283f
        val r = random.nextFloat() * 0.30f * radiusScale
        val c = if (random.nextBoolean()) baseColor else accentColor
        FireworkEmber(
            ox = cos(a) * r,
            oy = sin(a) * r,
            phase = random.nextFloat() * 6.283f,
            speed = 5f + random.nextFloat() * 8f,
            color = c,
            sizeScale = 0.6f + random.nextFloat() * 0.7f
        )
    }
    return FireworkBurst(
        anchorX = anchorX,
        anchorY = anchorY,
        age = 0f,
        duration = if (primaryRight) 1.35f + random.nextFloat() * 0.45f else 1.55f + random.nextFloat() * 0.45f,
        gravity = (if (primaryRight) 0.22f else 0.18f) * (0.9f + random.nextFloat() * 0.25f),
        sparks = sparks,
        embers = embers
    )
}

@Composable
fun NewYear2027FireworksBackdrop(
    active: Boolean,
    modifier: Modifier = Modifier,
    alpha: Float = 1f
) {
    if (!active || alpha <= 0.005f) return
    val lifecycleOwner = LocalLifecycleOwner.current
    val random = remember { Random(2027) }
    val bursts = remember {
        arrayOf(
            spawnBurst(random, primaryRight = true).apply { age = 0.15f },
            spawnBurst(random, primaryRight = true).apply { age = 0.85f },
            spawnBurst(random, primaryRight = false).apply { age = 0.45f }
        )
    }
    var frameTick by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(active, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastNanos = 0L
            while (true) {
                withFrameNanos { nanos ->
                    val dt = if (lastNanos == 0L) 0.016f else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    lastNanos = nanos
                    for (i in bursts.indices) {
                        val b = bursts[i]
                        b.age += dt
                        if (b.age >= b.duration) {
                            bursts[i] = spawnBurst(random, primaryRight = i != 2)
                        } else {
                            b.step(dt)
                        }
                    }
                    frameTick = (frameTick + dt) % 1000f
                }
            }
        }
    }

    Canvas(modifier = modifier.graphicsLayer { clip = false }) {
        if (frameTick < 0f) return@Canvas
        val w = size.width
        val h = size.height
        val unit = min(w, h)
        val hairline = 1.5.dp.toPx()
        val white = Color.White
        for (i in bursts.indices) {
            val b = bursts[i]
            val p = (b.age / b.duration).coerceIn(0f, 1f)
            val fade = when {
                p < 0.10f -> p / 0.10f
                else -> (1f - (p - 0.10f) / 0.90f).coerceIn(0f, 1f)
            }
            if (fade <= 0.01f) continue
            val isSubtleLeft = i == 2
            val layerAlpha = (fade * alpha.coerceIn(0f, 1f) * if (isSubtleLeft) 0.72f else 1f).coerceIn(0f, 1f)
            val cx = w * b.anchorX
            val cy = h * b.anchorY

            if (p < 0.22f) {
                val coreFade = (1f - p / 0.22f) * layerAlpha
                val coreR = 15.dp.toPx() * (0.6f + p)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            white.copy(alpha = 0.55f * coreFade),
                            b.sparks[0].color.copy(alpha = 0.28f * coreFade),
                            Color.Transparent
                        ),
                        center = Offset(cx, cy),
                        radius = coreR
                    ),
                    center = Offset(cx, cy),
                    radius = coreR
                )
            }

            for (s in b.sparks) {
                val count = s.trailCount
                if (count < 2) continue
                for (j in count - 1 downTo 1) {
                    val t = 1f - j.toFloat() / (count - 1)
                    val segAlpha = (t * t * layerAlpha * 1.05f).coerceIn(0f, 1f)
                    if (segAlpha <= 0.01f) continue
                    val tipMix = ((t - 0.62f) / 0.38f).coerceIn(0f, 1f)
                    val segColor = Color(
                        red = s.color.red + (white.red - s.color.red) * tipMix,
                        green = s.color.green + (white.green - s.color.green) * tipMix,
                        blue = s.color.blue + (white.blue - s.color.blue) * tipMix,
                        alpha = 1f
                    ).copy(alpha = segAlpha)
                    val sx0 = cx + s.trailX[j] * unit
                    val sy0 = cy + s.trailY[j] * unit
                    val sx1 = cx + s.trailX[j - 1] * unit
                    val sy1 = cy + s.trailY[j - 1] * unit
                    drawLine(
                        color = segColor,
                        start = Offset(sx0, sy0),
                        end = Offset(sx1, sy1),
                        strokeWidth = (0.35f + 0.95f * t) * hairline * s.sizeScale,
                        cap = StrokeCap.Round
                    )
                }
                val hx = cx + s.trailX[0] * unit
                val hy = cy + s.trailY[0] * unit
                val twinkle = 0.72f + 0.28f * sin(b.age * 22f + s.twinklePhase)
                val headAlpha = (layerAlpha * twinkle).coerceIn(0f, 1f)
                val glowR = 2.6.dp.toPx() * s.sizeScale
                drawCircle(
                    color = s.color.copy(alpha = 0.28f * headAlpha),
                    radius = glowR,
                    center = Offset(hx, hy)
                )
                drawCircle(
                    color = white.copy(alpha = 0.95f * headAlpha),
                    radius = 0.85.dp.toPx() * s.sizeScale,
                    center = Offset(hx, hy)
                )
            }

            for (e in b.embers) {
                val twinkle = 0.5f + 0.5f * sin(b.age * e.speed + e.phase)
                val emberAlpha = (twinkle * twinkle * layerAlpha * 0.85f).coerceIn(0f, 1f)
                if (emberAlpha <= 0.02f) continue
                val ex = cx + e.ox * unit
                val ey = cy + e.oy * unit + b.age * b.age * b.gravity * unit * 0.35f
                drawCircle(
                    color = e.color.copy(alpha = 0.35f * emberAlpha),
                    radius = 1.9.dp.toPx() * e.sizeScale,
                    center = Offset(ex, ey)
                )
                drawCircle(
                    color = white.copy(alpha = 0.8f * emberAlpha),
                    radius = 0.55.dp.toPx() * e.sizeScale,
                    center = Offset(ex, ey)
                )
            }
        }
    }
}

@Composable
fun NewYear2027IdleScrim(
    progress: Float,
    modifier: Modifier = Modifier
) {
    if (progress <= 0.005f) return
    val a = progress.coerceIn(0f, 1f)
    Box(
        modifier.drawBehind {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color(0xFF0D0D10).copy(alpha = 0.86f * a)
                    )
                )
            )
        }
    )
}

private val WelcomeFontFamily = FontFamily(Font(R.font.pixel_header))

@Composable
fun NewYear2027WelcomeLabel(
    modifier: Modifier = Modifier,
    alpha: Float = 1f
) {
    if (alpha <= 0.005f) return
    val a = alpha.coerceIn(0f, 1f)
    Box(
        modifier = modifier.drawBehind {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@drawBehind
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF020617).copy(alpha = 0.62f * a),
                        Color(0xFF020617).copy(alpha = 0.34f * a),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.5f, h * 0.5f),
                    radius = w * 0.62f
                ),
                topLeft = Offset(-w * 0.10f, -h * 0.42f),
                size = Size(w * 1.20f, h * 1.84f)
            )
        },
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        BasicText(
            text = "WELCOME 2027",
            modifier = Modifier.graphicsLayer { this.alpha = a },
            style = TextStyle(
                brush = Brush.linearGradient(
                    colors = listOf(Color.White, Color(0xFFE0F2FE), Color(0xFFBAE6FD), Color(0xFF7DD3FC)),
                    start = Offset.Zero,
                    end = Offset(360f, 40f)
                ),
                fontSize = 13.sp,
                fontFamily = WelcomeFontFamily,
                fontWeight = FontWeight.Normal,
                letterSpacing = 2.sp,
                shadow = Shadow(
                    color = Color(0xFF38BDF8).copy(alpha = 0.80f * a),
                    offset = Offset.Zero,
                    blurRadius = 14f
                )
            ),
            maxLines = 1
        )
    }
}
