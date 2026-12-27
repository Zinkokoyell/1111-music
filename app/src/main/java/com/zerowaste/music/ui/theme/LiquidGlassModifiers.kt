package com.zerowaste.music.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy

object BackdropRecordings {
    private val count = mutableIntStateOf(0)
    fun recorded() { count.intValue++ }
    fun DrawScope.follow() { count.intValue }
}

enum class LiquidGlassVariant {
    Clear,
    Smoked
}

private val ObsidianGlass = Color(0xFF0E1016)
private const val LightBlurDp = 10f
private const val DarkBlurDp = 14f
private const val LensEdgeDp = 14f
private const val LensBendDp = 22f
private val LightOuterHairline = Color.Black.copy(alpha = 0.08f)

private val DarkLensRim = Brush.linearGradient(
    0f to Color.White.copy(alpha = 0.35f),
    0.5f to Color.White.copy(alpha = 0.08f),
    1f to Color.White.copy(alpha = 0.35f),
    start = Offset.Zero,
    end = Offset.Infinite
)
private val LightLensRim = Brush.linearGradient(
    0f to Color.White.copy(alpha = 0.90f),
    0.5f to Color.White.copy(alpha = 0.30f),
    1f to Color.White.copy(alpha = 0.90f),
    start = Offset.Zero,
    end = Offset.Infinite
)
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

internal fun Modifier.glassSurface(
    backdrop: LayerBackdrop?,
    shape: Shape,
    blurEnabled: Boolean,
    fill: Color,
    isLight: Boolean
): Modifier {
    val blurred = blurEnabled && backdrop != null
    return this
        .then(
            if (blurEnabled && backdrop != null) {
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
                    onDrawSurface = { with(BackdropRecordings) { follow() }; drawRect(fill) }
                )
            } else Modifier
        )
        .then(if (isLight) Modifier.border(1.5.dp, LightOuterHairline, shape) else Modifier)
        .clip(shape)
        .then(if (blurred) Modifier else Modifier.background(fill, shape))
        .drawBehind { drawRect(if (isLight) LightInnerGlow else DarkInnerGlow) }
        .border(1.dp, if (isLight) LightLensRim else DarkLensRim, shape)
}

@Composable
fun Modifier.liquidGlass(
    backdrop: LayerBackdrop? = null,
    blurEnabled: Boolean = false,
    cornerRadius: Dp = 24.dp,
    variant: LiquidGlassVariant = LiquidGlassVariant.Smoked,
    interactionSource: InteractionSource? = null
): Modifier {
    val colors = LocalLiquidGlassColors.current
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val blurred = blurEnabled && backdrop != null
    val fill = if (colors.isLight) {
        colors.surfaceGlass.copy(alpha = if (blurred) 0.22f else 0.26f)
    } else if (blurred) {
        Color(0xFF0B101B).copy(alpha = 0.20f)
    } else {
        ObsidianGlass.copy(alpha = 0.95f)
    }
    return glassSurface(backdrop, shape, blurEnabled, fill, colors.isLight)
}

@Composable
fun Modifier.pressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.92f
): Modifier {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = 0.65f,
            stiffness = Spring.StiffnessHigh
        ),
        label = "press-scale"
    )
    return graphicsLayer {
        val current = scale.value
        scaleX = current
        scaleY = current
    }
}
