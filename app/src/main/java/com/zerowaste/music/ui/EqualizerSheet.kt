package com.zerowaste.music.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zerowaste.music.player.dsp.EqMode
import com.zerowaste.music.player.dsp.EqPreset
import com.zerowaste.music.player.dsp.EqUiState
import com.zerowaste.music.ui.theme.LocalLiquidGlassColors
import com.zerowaste.music.ui.theme.withTabularNumerals
import java.util.Locale
import kotlin.math.abs

val LocalOpenEqualizer = staticCompositionLocalOf<() -> Unit> { {} }

private val EqModalShape = RoundedCornerShape(28.dp)

internal val EqualizerIcon: ImageVector by lazy {
    val path = PathParser()
        .parsePathString("M4 17V7 M9 20V4 M14 15V9 M19 19V5")
        .toNodes()
    ImageVector.Builder("Equalizer", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            pathData = path,
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2.0f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        )
        .build()
}

@Composable
fun EqualizerSheet(
    state: EqUiState,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectMode: (EqMode) -> Unit,
    onBandChange: (Int, Float) -> Unit,
    onResetFlat: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalLiquidGlassColors.current
    val activeBands = state.activeBandsDb

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.48f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.94f)
                    .heightIn(max = 680.dp)
                    .clip(EqModalShape)
                    .background(if (colors.isLight) Color(0xFFF8F8FA).copy(alpha = 0.95f) else Color(0xFF1C1C1E).copy(alpha = 0.96f))
                    .border(0.5.dp, if (colors.isLight) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.12f), EqModalShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Equalizer",
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = state.enabled,
                        onCheckedChange = onToggleEnabled,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = if (colors.isLight) colors.pillActiveBg else Color(0xFF94A3B8),
                            checkedBorderColor = if (colors.isLight) colors.pillActiveBg else Color(0xFFCBD5E1),
                            uncheckedThumbColor = if (colors.isLight) colors.textSecondary else Color(0xFF94A3B8),
                            uncheckedTrackColor = if (colors.isLight) colors.textPrimary.copy(alpha = 0.08f) else Color(0xFF1E293B),
                            uncheckedBorderColor = if (colors.isLight) colors.rimColor else Color(0xFF64748B)
                        )
                    )
                    EqPillButton(label = "Close", onClick = onDismiss)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(EqMode.BASS_BOOSTED, EqMode.INSTRUMENT_SPECIAL, EqMode.ROCK).forEach { mode ->
                        EqModeChip(
                            label = mode.label,
                            selected = state.mode == mode,
                            onClick = { onSelectMode(mode) }
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (colors.isLight) colors.textPrimary.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.04f))
                        .border(0.8.dp, colors.rimColor, RoundedCornerShape(18.dp))
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (index in 0 until EqPreset.BAND_COUNT) {
                        val gain = activeBands.getOrElse(index) { 0f }
                        VerticalEqSlider(
                            label = EqPreset.frequencyLabels[index],
                            gainDb = gain,
                            onGainChange = { newGain -> onBandChange(index, newGain) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.mode.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textSecondary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = String.format(Locale.US, "Preamp %.1f dB", state.preampDb),
                        style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                        color = colors.textPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    EqPillButton(
                        label = "Flat (0 dB)",
                        outlined = true,
                        onClick = onResetFlat
                    )
                }

                Spacer(Modifier.height(2.dp))
            }
        }
    }
}

@Composable
private fun VerticalEqSlider(
    label: String,
    gainDb: Float,
    onGainChange: (Float) -> Unit
) {
    val colors = LocalLiquidGlassColors.current
    val fraction = ((gainDb - EqPreset.MIN_GAIN_DB) / (EqPreset.MAX_GAIN_DB - EqPreset.MIN_GAIN_DB))
        .coerceIn(0f, 1f)
    val readout = if (abs(gainDb) < 0.05f) {
        "0"
    } else if (gainDb > 0f) {
        String.format(Locale.US, "+%.1f", gainDb)
    } else {
        String.format(Locale.US, "%.1f", gainDb)
    }

    Column(
        modifier = Modifier
            .width(38.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = readout,
            color = colors.textPrimary,
            style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
            fontSize = 10.sp,
            textAlign = TextAlign.Center,
            maxLines = 1
        )

        Box(
            modifier = Modifier
                .width(32.dp)
                .height(176.dp)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val ratio = (1f - offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                        val db = EqPreset.MIN_GAIN_DB + ratio * (EqPreset.MAX_GAIN_DB - EqPreset.MIN_GAIN_DB)
                        onGainChange(db)
                    }
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        val ratio = (1f - change.position.y / size.height.toFloat()).coerceIn(0f, 1f)
                        val db = EqPreset.MIN_GAIN_DB + ratio * (EqPreset.MAX_GAIN_DB - EqPreset.MIN_GAIN_DB)
                        onGainChange(db)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val trackWidth = 4.dp.toPx()
                val centerX = size.width / 2f
                val midY = size.height / 2f
                val thumbRadius = 7.dp.toPx()
                val usableHeight = (size.height - thumbRadius * 2f).coerceAtLeast(1f)
                val thumbY = thumbRadius + (1f - fraction) * usableHeight

                // Track background
                drawRoundRect(
                    color = if (colors.isLight) colors.textPrimary.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.16f),
                    topLeft = Offset(centerX - trackWidth / 2f, thumbRadius),
                    size = Size(trackWidth, usableHeight),
                    cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f)
                )

                // Zero dB marker tick
                drawLine(
                    color = if (colors.isLight) colors.textPrimary.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.32f),
                    start = Offset(centerX - 8.dp.toPx(), midY),
                    end = Offset(centerX + 8.dp.toPx(), midY),
                    strokeWidth = 1.dp.toPx()
                )

                // Active gain fill from 0 dB toward thumb
                val activeTop = minOf(midY, thumbY)
                val activeHeight = abs(thumbY - midY)
                if (activeHeight > 0.5f) {
                    drawRoundRect(
                        color = if (colors.isLight) colors.textPrimary.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.90f),
                        topLeft = Offset(centerX - trackWidth / 2f, activeTop),
                        size = Size(trackWidth, activeHeight),
                        cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f)
                    )
                }

                // Thumb
                drawCircle(
                    color = if (colors.isLight) colors.textPrimary else Color.White,
                    radius = thumbRadius,
                    center = Offset(centerX, thumbY)
                )
            }
        }

        Text(
            text = label,
            color = colors.textSecondary,
            style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
            fontSize = 10.sp,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

@Composable
private fun EqModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalLiquidGlassColors.current
    val shape = RoundedCornerShape(18.dp)
    val fill = when {
        selected -> colors.pillActiveBg
        colors.isLight -> colors.textPrimary.copy(alpha = 0.06f)
        else -> Color.White.copy(alpha = 0.08f)
    }
    val rim = if (selected) (if (colors.isLight) colors.pillActiveBg else Color.White) else colors.rimColor
    Text(
        text = label,
        color = if (selected) colors.pillActiveText else colors.textPrimary,
        style = MaterialTheme.typography.labelLarge.copy(
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        ),
        maxLines = 1,
        modifier = Modifier
            .clip(shape)
            .background(fill)
            .border(
                width = 0.8.dp,
                color = rim,
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp)
    )
}

@Composable
private fun EqPillButton(
    label: String,
    onClick: () -> Unit,
    outlined: Boolean = false
) {
    val colors = LocalLiquidGlassColors.current
    val shape = RoundedCornerShape(18.dp)
    Text(
        text = label,
        color = colors.textPrimary,
        style = MaterialTheme.typography.labelLarge,
        maxLines = 1,
        modifier = Modifier
            .clip(shape)
            .background(
                when {
                    outlined -> Color.Transparent
                    colors.isLight -> colors.textPrimary.copy(alpha = 0.08f)
                    else -> Color.White.copy(alpha = 0.10f)
                }
            )
            .then(
                if (outlined) {
                    Modifier.border(
                        0.9.dp,
                        if (colors.isLight) colors.textPrimary.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.24f),
                        shape
                    )
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp)
    )
}
