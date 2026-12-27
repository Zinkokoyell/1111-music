package com.zerowaste.music.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.kyant.backdrop.backdrops.LayerBackdrop

enum class ThemeMode { DARK, LIGHT, SYSTEM }

@Immutable
data class LiquidGlassColors(
    val isLight: Boolean,
    val background: Color,
    val surfaceGlass: Color,
    val surfaceElevated: Color,
    val rimColor: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val scrimStart: Color,
    val scrimEnd: Color,
    val pillActiveBg: Color,
    val pillActiveText: Color,
    val pillInactiveText: Color,
    val orbAlpha: Float
) {
    companion object {
        val canvas: Color get() = DarkLiquidGlassColors.background
        val elevated: Color get() = DarkLiquidGlassColors.surfaceElevated
        val primaryText: Color get() = DarkLiquidGlassColors.textPrimary
        val secondaryText: Color get() = DarkLiquidGlassColors.textSecondary
        val mutedText: Color get() = DarkLiquidGlassColors.textMuted
        val specularRimStart: Color get() = Color.White.copy(alpha = 0.28f)
        val specularRimMid: Color get() = Color.White.copy(alpha = 0.09f)
        val specularRimEnd: Color get() = Color.White.copy(alpha = 0.05f)
    }
}

val DarkLiquidGlassColors = LiquidGlassColors(
    isLight = false,
    background = Color(0xFF09090B),
    surfaceGlass = Color(0xFF0E1016),
    surfaceElevated = Color(0xFF0A0A0D),
    rimColor = Color.White.copy(alpha = 0.16f),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFF9A9AA3),
    textMuted = Color(0xFF5E5E66),
    scrimStart = Color(0xCC09090B),
    scrimEnd = Color(0x0009090B),
    pillActiveBg = Color.White.copy(alpha = 0.18f),
    pillActiveText = Color(0xFFFFFFFF),
    pillInactiveText = Color(0xFF9A9AA3),
    orbAlpha = 0.85f
)

val LightLiquidGlassColors = LiquidGlassColors(
    isLight = true,
    background = Color(0xFFF4F5F7),
    surfaceGlass = Color(0xCCFFFFFF),
    surfaceElevated = Color(0xE6FFFFFF),
    rimColor = Color(0x1F000000),
    textPrimary = Color(0xFF111114),
    textSecondary = Color(0xFF5A5A62),
    textMuted = Color(0xFF8E8E96),
    scrimStart = Color(0xCCF4F5F7),
    scrimEnd = Color(0x00F4F5F7),
    pillActiveBg = Color(0xFF111114),
    pillActiveText = Color(0xFFFFFFFF),
    pillInactiveText = Color(0xFF5A5A62),
    orbAlpha = 0.35f
)

val LocalLiquidGlassColors = staticCompositionLocalOf { DarkLiquidGlassColors }

private val SpecularRimBrush = Brush.linearGradient(
    0f to LiquidGlassColors.specularRimStart,
    0.45f to LiquidGlassColors.specularRimMid,
    1f to LiquidGlassColors.specularRimEnd,
    start = Offset.Zero,
    end = Offset.Infinite
)

fun Modifier.specularRim(shape: Shape, width: Dp = 0.9.dp): Modifier =
    border(width, SpecularRimBrush, shape)

@Composable
fun Modifier.frostedGlass(
    backdrop: LayerBackdrop? = null,
    blurEnabled: Boolean = false,
    cornerRadius: Dp = 24.dp,
    variant: LiquidGlassVariant = LiquidGlassVariant.Smoked,
    interactionSource: InteractionSource? = null,
    lightAlpha: Float = 0.22f
): Modifier {
    val colors = LocalLiquidGlassColors.current
    if (!colors.isLight) {
        return liquidGlass(backdrop, blurEnabled, cornerRadius, variant, interactionSource)
    }
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val fill = colors.surfaceGlass.copy(alpha = if (blurEnabled && backdrop != null) lightAlpha else 0.26f)
    return glassSurface(backdrop, shape, blurEnabled, fill, isLight = true)
}

@Composable
fun LiquidGlassTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colors = if (darkTheme) DarkLiquidGlassColors else LightLiquidGlassColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = colors.textPrimary,
            onPrimary = colors.background,
            secondary = colors.textSecondary,
            onSecondary = colors.background,
            background = colors.background,
            onBackground = colors.textPrimary,
            surface = colors.surfaceElevated,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.surfaceElevated,
            onSurfaceVariant = colors.textSecondary,
            error = Color(0xFFFF6B6B),
            onError = colors.background
        )
    } else {
        lightColorScheme(
            primary = colors.textPrimary,
            onPrimary = colors.pillActiveText,
            secondary = colors.textSecondary,
            onSecondary = colors.pillActiveText,
            background = colors.background,
            onBackground = colors.textPrimary,
            surface = colors.surfaceElevated,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.surfaceGlass,
            onSurfaceVariant = colors.textSecondary,
            error = Color(0xFFD93025),
            onError = Color.White
        )
    }
    CompositionLocalProvider(LocalLiquidGlassColors provides colors) {
        MaterialTheme(colorScheme = colorScheme, content = content)
    }
}

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun TextStyle.withTabularNumerals(): TextStyle = copy(
    fontFeatureSettings = listOfNotNull(
        fontFeatureSettings?.takeIf(String::isNotBlank),
        "tnum"
    ).joinToString(", ")
)
