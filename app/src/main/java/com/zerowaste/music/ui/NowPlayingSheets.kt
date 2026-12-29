package com.zerowaste.music.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import com.zerowaste.music.MusicViewModel
import com.zerowaste.music.core.db.TrackRowUi
import com.zerowaste.music.ui.theme.withTabularNumerals
import java.util.Locale

private val SheetBg = Color(0xFF1C1C1E)
private val SheetSurface = Color(0xFF2C2C2E)
private val SheetSecondary = Color(0xFF9A9AA2)
private val SheetAccent = Color(0xFFFA2D48)
private val SheetHairline = Color.White.copy(alpha = 0.12f)

private val SleepTimerOptions = listOf<Pair<Int?, String>>(
    null to "Off",
    15 to "15 min",
    30 to "30 min",
    45 to "45 min",
    60 to "60 min"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DarkSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetBg,
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .size(width = 38.dp, height = 5.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.28f))
            )
        }
    ) {
        content()
    }
}

@Composable
private fun SheetHeader(title: String, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 14.dp, top = 4.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(SheetSurface)
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = LiquidGlassIcons.Clear,
                contentDescription = "Close",
                tint = SheetSecondary,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

@Composable
private fun TogglePill(icon: ImageVector? = null, label: String, active: Boolean, onClick: () -> Unit) {
    val shape = CircleShape
    val tint = if (active) SheetAccent else Color.White
    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (active) SheetAccent.copy(alpha = 0.20f) else SheetSurface)
            .then(if (active) Modifier.border(1.dp, SheetAccent.copy(alpha = 0.55f), shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(17.dp))
        }
        Text(label, color = tint, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun rememberAutoplayControl(): Pair<Boolean, () -> Unit> {
    val context = LocalContext.current
    val activity = remember(context) { context.findComponentActivity() }
    val viewModel = remember(activity) { activity?.let { ViewModelProvider(it)[MusicViewModel::class.java] } }
    val autoplayFlow = viewModel?.autoplayEnabled
    val enabled = if (autoplayFlow != null) autoplayFlow.collectAsState().value else true
    return enabled to { viewModel?.setAutoplayEnabled(!enabled) }
}

private tailrec fun Context.findComponentActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findComponentActivity()
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NowPlayingQueueSheet(
    tracks: List<TrackRowUi>,
    currentTrackId: Long?,
    shuffleEnabled: Boolean,
    repeatMode: Int,
    onToggleShuffle: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    onSelectTrack: (TrackRowUi) -> Unit,
    onDismiss: () -> Unit
) {
    val repeatLabel = when (repeatMode) {
        Player.REPEAT_MODE_ONE -> "Repeat One"
        Player.REPEAT_MODE_ALL -> "Repeat All"
        else -> "Repeat Off"
    }
    val (autoplayEnabled, toggleAutoplay) = rememberAutoplayControl()
    DarkSheet(onDismiss = onDismiss) {
        SheetHeader(title = "Playing Next", onDismiss = onDismiss)
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TogglePill(
                icon = LiquidGlassIcons.Shuffle,
                label = if (shuffleEnabled) "Shuffle On" else "Shuffle Off",
                active = shuffleEnabled,
                onClick = onToggleShuffle
            )
            TogglePill(
                icon = if (repeatMode == Player.REPEAT_MODE_ONE) LiquidGlassIcons.RepeatOne else LiquidGlassIcons.Repeat,
                label = repeatLabel,
                active = repeatMode != Player.REPEAT_MODE_OFF,
                onClick = onCycleRepeatMode
            )
            TogglePill(
                label = "Autoplay \u221E",
                active = autoplayEnabled,
                onClick = toggleAutoplay
            )
        }
        if (tracks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 56.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Nothing up next", color = SheetSecondary, fontSize = 15.sp)
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
                    val isCurrent = track.id == currentTrackId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isCurrent) Color.White.copy(alpha = 0.07f) else Color.Transparent)
                            .clickable(enabled = !isCurrent) {
                                onSelectTrack(track)
                                onDismiss()
                            }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(modifier = Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                            if (isCurrent) {
                                Icon(
                                    imageVector = EqualizerIcon,
                                    contentDescription = "Now playing",
                                    tint = SheetAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Text(
                                    text = "${index + 1}",
                                    color = SheetSecondary,
                                    fontSize = 14.sp,
                                    style = MaterialTheme.typography.labelMedium.withTabularNumerals()
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                color = if (isCurrent) SheetAccent else Color.White,
                                fontSize = 15.sp,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track.artist,
                                color = SheetSecondary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = formatSheetDuration(track.durationMs),
                            color = SheetSecondary,
                            fontSize = 13.sp,
                            style = MaterialTheme.typography.labelMedium.withTabularNumerals()
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NowPlayingMoreSheet(
    title: String,
    artist: String,
    artworkUri: String? = null,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onOpenEqualizer: () -> Unit,
    sleepTimerRemainingMs: Long?,
    onSetSleepTimer: (Int?) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedMinutes by remember { mutableIntStateOf(-1) }
    var sleepTimerExpanded by remember { mutableStateOf(false) }
    val selectedLabel = SleepTimerOptions.firstOrNull { (it.first ?: -1) == selectedMinutes }?.second ?: "Off"
    val sleepTimerValue = if (sleepTimerRemainingMs != null) formatCountdown(sleepTimerRemainingMs) else selectedLabel
    DarkSheet(onDismiss = onDismiss) {
        SheetHeader(title = "More", onDismiss = onDismiss)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AlbumArtTile(
                    contentUri = artworkUri,
                    size = 44.dp,
                    cornerRadius = 8.dp,
                    title = title,
                    artist = artist
                )
                MoreActionRow(
                    icon = EqualizerIcon,
                    label = "Equalizer",
                    iconTint = Color.White,
                    labelTint = Color.White,
                    onClick = {
                        onDismiss()
                        onOpenEqualizer()
                    }
                )
            }
            MoreActionRow(
                icon = EqualizerIcon,
                label = "Equalizer",
                onClick = {
                    onDismiss()
                    onOpenEqualizer()
                }
            )
            MoreDivider(startIndent = 36.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { sleepTimerExpanded = !sleepTimerExpanded }
                    .padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Sleep Timer",
                    color = Color.White,
                    fontSize = 16.sp,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "$sleepTimerValue ›",
                    color = SheetSecondary,
                    fontSize = 15.sp,
                    maxLines = 1
                )
            }
            if (sleepTimerExpanded) {
                MoreDivider(startIndent = 36.dp)
                SleepTimerOptions.forEachIndexed { index, (minutes, label) ->
                    val active = selectedMinutes == (minutes ?: -1)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) {
                                selectedMinutes = minutes ?: -1
                                onSetSleepTimer(minutes)
                                sleepTimerExpanded = false
                            }
                            .padding(start = 36.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = label,
                            color = if (active) SheetAccent else Color.White,
                            fontSize = 15.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f)
                        )
                        if (active) {
                            Icon(CheckIcon, contentDescription = null, tint = SheetAccent, modifier = Modifier.size(18.dp))
                        }
                    }
                    if (index != SleepTimerOptions.lastIndex) {
                        MoreDivider(startIndent = 36.dp)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun MoreDivider(startIndent: Dp = 0.dp) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = startIndent)
            .height(0.5.dp)
            .background(SheetHairline)
    )
}

@Composable
private fun MoreActionRow(
    icon: ImageVector,
    label: String,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

private fun formatSheetDuration(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0L) / 1000L)
    return String.format(Locale.US, "%d:%02d", totalSeconds / 60, totalSeconds % 60)
}

private fun formatCountdown(remainingMs: Long): String {
    val totalSeconds = (remainingMs.coerceAtLeast(0L) + 999L) / 1000L
    return String.format(Locale.US, "%02d:%02d", totalSeconds / 60, totalSeconds % 60)
}
