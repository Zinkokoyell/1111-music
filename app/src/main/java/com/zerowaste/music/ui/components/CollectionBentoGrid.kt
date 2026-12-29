package com.zerowaste.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowCircleDown
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerowaste.music.ui.theme.LocalLiquidGlassColors
import com.zerowaste.music.ui.theme.pressScale

@Composable
fun CollectionBentoGrid(
    playlistCount: Int,
    offlineCount: Int,
    onPlaylistsClick: () -> Unit,
    onDownloadsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        BentoCollectionCard(
            count = playlistCount,
            title = "Playlists",
            subtitle = "Local & online",
            onClick = onPlaylistsClick,
            icon = { PlaylistsBentoIcon() },
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 124.dp)
                .fillMaxHeight()
        )
        BentoCollectionCard(
            count = offlineCount,
            title = "Downloads",
            subtitle = "Ready offline",
            onClick = onDownloadsClick,
            icon = { DownloadsBentoIcon() },
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 124.dp)
                .fillMaxHeight()
        )
    }
}

@Composable
private fun BentoCollectionCard(
    count: Int,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLiquidGlassColors.current
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(22.dp)
    val fill = if (colors.isLight) {
        Color.White.copy(alpha = 0.94f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f)
    }
    val rim = if (colors.isLight) {
        Color.Black.copy(alpha = 0.07f)
    } else {
        Color.White.copy(alpha = 0.10f)
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(fill)
            .border(0.5.dp, rim, shape)
            .pressScale(interactionSource, pressedScale = 0.97f)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClick()
                }
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            icon()
            Text(
                text = count.toString(),
                color = colors.textPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                style = LocalTextStyle.current.copy(
                    fontFeatureSettings = "tnum",
                    lineHeight = 28.sp
                ),
                maxLines = 1
            )
        }
        Column {
            Text(
                text = title,
                color = colors.textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = colors.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private val BentoAccent = Color(0xFFFA243C)

@Composable
private fun PlaylistsBentoIcon(modifier: Modifier = Modifier) {
    Icon(
        imageVector = Icons.Rounded.QueueMusic,
        contentDescription = null,
        tint = BentoAccent,
        modifier = modifier.size(26.dp)
    )
}

@Composable
private fun DownloadsBentoIcon(modifier: Modifier = Modifier) {
    Icon(
        imageVector = Icons.Rounded.ArrowCircleDown,
        contentDescription = null,
        tint = BentoAccent,
        modifier = modifier.size(26.dp)
    )
}
