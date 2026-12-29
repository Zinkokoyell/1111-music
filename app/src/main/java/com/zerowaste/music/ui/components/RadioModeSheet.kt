package com.zerowaste.music.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerowaste.music.R
import com.zerowaste.music.data.radio.RadioStation

private val RadioShape = RoundedCornerShape(22.dp)
private val RadioRowShape = RoundedCornerShape(16.dp)
private val RadioPillShape = RoundedCornerShape(20.dp)
private val RadioLiveAccent = Color(0xFFFF453A)
private val RadioInk = Color(0xFFFFFFFF)
private val RadioSubInk = Color(0xFFA1A1AA)
private val RadioObsidianTop = Color(0xFF17171F)
private val RadioObsidianBottom = Color(0xFF09090C)
private val RadioSheetInk = Color(0xFF0B0B0F)

private val RadioMicroFont = FontFamily(
    Font(
        resId = R.font.pixel_header,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(650),
            FontVariation.Setting("ROND", 100f)
        )
    )
)

private fun stationMeta(station: RadioStation): String = buildList {
    if (station.bitrate > 0) add("${station.bitrate} kbps")
    if (station.isHls) add("HLS")
    stationTags(station).firstOrNull()?.let { add(it) }
}.joinToString(" · ")

private fun stationTags(station: RadioStation): List<String> =
    station.tags.split(',', '/', '|').map { it.trim() }.filter { it.isNotBlank() }

@Composable
fun RadioModeCard(
    stations: List<RadioStation>,
    isLoading: Boolean,
    error: String?,
    activeStation: RadioStation?,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val live = activeStation != null
    val tint = if (live) RadioLiveAccent else accentColor
    val status = when {
        live -> stationMeta(activeStation).ifBlank { "Live stream" }
        isLoading && stations.isEmpty() -> "Tuning in to Myanmar FM…"
        error != null && stations.isEmpty() -> error
        else -> "Myanmar FM · ${stations.size} stations"
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RadioShape)
            .background(Brush.linearGradient(listOf(RadioObsidianTop, RadioObsidianBottom)))
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(tint.copy(alpha = 0.24f), tint.copy(alpha = 0.06f), Color.Transparent),
                        center = Offset(size.width * 0.94f, size.height * 0.02f),
                        radius = size.maxDimension * 0.95f
                    )
                )
            }
            .border(1.dp, Color.White.copy(alpha = 0.09f), RadioShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "RADIO MODE",
                style = TextStyle(
                    fontFamily = RadioMicroFont,
                    fontSize = 12.sp,
                    letterSpacing = 1.8.sp
                ),
                color = if (live) RadioLiveAccent else Color.White.copy(alpha = 0.68f),
                maxLines = 1
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (live) "ON AIR" else "FM · MYANMAR",
                color = if (live) Color.White.copy(alpha = 0.82f) else tint.copy(alpha = 0.85f),
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.2.sp,
                maxLines = 1
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            if (live) {
                Box(
                    Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(RadioLiveAccent)
                )
            }
            Text(
                text = if (live) "LIVE · ${activeStation.name}" else "Radio Mode",
                modifier = Modifier.weight(1f),
                color = RadioInk,
                fontSize = 23.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.4).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(5.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = status,
                modifier = Modifier.weight(1f),
                color = RadioSubInk,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.07f)),
                contentAlignment = Alignment.Center
            ) {
                Canvas(Modifier.size(6.dp)) {
                    val path = Path().apply {
                        moveTo(0f, 0f)
                        lineTo(size.width, size.height * 0.5f)
                        lineTo(0f, size.height)
                        close()
                    }
                    drawPath(path, Color.White.copy(alpha = 0.8f))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadioModeSheet(
    stations: List<RadioStation>,
    isLoading: Boolean,
    error: String?,
    activeStationId: String?,
    onRefresh: () -> Unit,
    onPlayStation: (RadioStation) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = RadioSheetInk,
        contentColor = RadioInk,
        scrimColor = Color.Black.copy(alpha = 0.62f),
        tonalElevation = 0.dp,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.22f)) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "MYANMAR FM",
                        style = TextStyle(
                            fontFamily = RadioMicroFont,
                            fontSize = 12.sp,
                            letterSpacing = 1.8.sp
                        ),
                        color = RadioLiveAccent,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Radio Mode",
                        color = RadioInk,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.5).sp,
                        maxLines = 1
                    )
                }
                RadioRefreshButton(isLoading = isLoading, onClick = onRefresh)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (stations.isEmpty()) "Live stations across Myanmar" else "Myanmar FM · ${stations.size} stations",
                color = RadioSubInk,
                fontSize = 12.sp,
                maxLines = 1
            )
            Spacer(Modifier.height(16.dp))
            when {
                isLoading && stations.isEmpty() -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RadioRowShape)
                            .background(Color.White.copy(alpha = 0.04f))
                            .padding(horizontal = 16.dp, vertical = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = RadioInk,
                            strokeWidth = 1.8.dp
                        )
                        Text(
                            text = "Tuning in to Myanmar FM…",
                            color = RadioSubInk,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                error != null && stations.isEmpty() -> {
                    RadioErrorState(text = error, onRetry = onRefresh)
                }
                stations.isEmpty() -> {
                    Text(
                        text = "No Myanmar radio stations found.",
                        color = RadioSubInk,
                        fontSize = 13.sp
                    )
                }
                else -> {
                    if (error != null) {
                        RadioErrorBanner(text = error, onRetry = onRefresh)
                        Spacer(Modifier.height(10.dp))
                    }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 480.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 8.dp)
                    ) {
                        items(stations, key = { it.id }, contentType = { "radio_station_row" }) { station ->
                            RadioStationRow(
                                station = station,
                                isActive = station.id == activeStationId,
                                onClick = { onPlayStation(station) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RadioStationRow(
    station: RadioStation,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RadioRowShape)
            .background(if (isActive) RadioLiveAccent.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.04f))
            .border(
                width = 1.dp,
                color = if (isActive) RadioLiveAccent.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.07f),
                shape = RadioRowShape
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = station.name,
                color = RadioInk,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (station.bitrate > 0) RadioMetaPill("${station.bitrate} kbps")
                if (station.isHls) RadioMetaPill("HLS")
                stationTags(station).firstOrNull()?.let { tag ->
                    Text(
                        text = tag,
                        color = RadioSubInk,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (isActive) {
            Row(
                modifier = Modifier
                    .clip(RadioPillShape)
                    .background(RadioLiveAccent.copy(alpha = 0.16f))
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(RadioLiveAccent)
                )
                Text(
                    text = "LIVE",
                    color = RadioLiveAccent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    maxLines = 1
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.06f)),
                contentAlignment = Alignment.Center
            ) {
                Canvas(Modifier.size(8.dp)) {
                    val path = Path().apply {
                        moveTo(size.width * 0.15f, 0f)
                        lineTo(size.width, size.height * 0.5f)
                        lineTo(size.width * 0.15f, size.height)
                        close()
                    }
                    drawPath(path, Color.White.copy(alpha = 0.75f))
                }
            }
        }
    }
}

@Composable
private fun RadioMetaPill(text: String) {
    Text(
        text = text,
        modifier = Modifier
            .clip(RadioPillShape)
            .background(Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        color = Color.White.copy(alpha = 0.78f),
        fontSize = 10.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1
    )
}

@Composable
private fun RadioRefreshButton(
    isLoading: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RadioPillShape)
            .background(Color.White.copy(alpha = 0.07f))
            .border(1.dp, Color.White.copy(alpha = 0.09f), RadioPillShape)
            .clickable(enabled = !isLoading, role = Role.Button, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(11.dp),
                color = RadioInk,
                strokeWidth = 1.5.dp
            )
        }
        Text(
            text = "Refresh",
            color = RadioInk,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun RadioErrorState(
    text: String,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RadioRowShape)
            .background(Color.White.copy(alpha = 0.04f))
            .border(1.dp, RadioLiveAccent.copy(alpha = 0.28f), RadioRowShape)
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = text,
            color = Color(0xFFFFA0A0),
            fontSize = 13.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "Retry",
            modifier = Modifier
                .clip(RadioPillShape)
                .background(Color.White.copy(alpha = 0.09f))
                .clickable(role = Role.Button, onClick = onRetry)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            color = RadioInk,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun RadioErrorBanner(
    text: String,
    onRetry: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RadioRowShape)
            .background(RadioLiveAccent.copy(alpha = 0.08f))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            color = Color(0xFFFFB4B4),
            fontSize = 11.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "Retry",
            modifier = Modifier
                .clip(RadioPillShape)
                .background(Color.White.copy(alpha = 0.09f))
                .clickable(role = Role.Button, onClick = onRetry)
                .padding(horizontal = 11.dp, vertical = 5.dp),
            color = RadioInk,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}
