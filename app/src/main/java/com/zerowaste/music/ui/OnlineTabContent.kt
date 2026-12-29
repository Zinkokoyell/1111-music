package com.zerowaste.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerowaste.music.data.online.OnlineQueryParser
import com.zerowaste.music.data.online.OnlineTrack
import com.zerowaste.music.data.radio.RadioStation
import com.zerowaste.music.data.stats.ListeningStatsSnapshot
import com.zerowaste.music.data.stats.RecentPlay
import com.zerowaste.music.data.stats.ListeningStatsStore
import com.zerowaste.music.ui.components.OnlineTrackActions
import com.zerowaste.music.ui.components.onlineTrackKey
import com.zerowaste.music.ui.components.onlineVideoId
import com.zerowaste.music.ui.theme.LocalLiquidGlassColors

@Composable
fun OnlineTabContent(
    tracks: List<OnlineTrack>,
    isSearching: Boolean,
    resolvingTrackId: String?,
    errorMessage: String?,
    activeMediaId: String?,
    contentPadding: PaddingValues,
    listState: LazyListState,
    onTrackClick: (OnlineTrack) -> Unit,
    onMoodQuery: (String) -> Unit = {},
    onPlayRecent: (RecentPlay) -> Unit = {},
    onSubViewChange: (Boolean) -> Unit = {},
    radioStations: List<RadioStation> = emptyList(),
    isLoadingRadio: Boolean = false,
    radioError: String? = null,
    isLiveStream: Boolean = false,
    onLoadRadio: (Boolean) -> Unit = {},
    onPlayRadio: (RadioStation) -> Unit = {},
    favoriteTrackKeys: Set<String> = emptySet(),
    downloadedVideoIds: Set<String> = emptySet(),
    downloadProgress: Map<String, Float> = emptyMap(),
    playlistCount: Int = 0,
    onOpenPlaylists: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onToggleFavoriteOnline: (OnlineTrack) -> Unit = {},
    onAddToPlaylistOnline: (OnlineTrack) -> Unit = {},
    onDownloadOnline: (OnlineTrack) -> Unit = {},
    onDeleteDownload: (String) -> Unit = {}
) {
    val colors = LocalLiquidGlassColors.current
    if (isSearching && tracks.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = if (colors.isLight) colors.textPrimary else Color(0xFFD9F3FF))
        }
        return
    }

    if (tracks.isEmpty() && !isSearching) {
        val context = LocalContext.current
        val providedStats = LocalListeningStats.current
        val statsFlow = remember(providedStats) {
            providedStats ?: ListeningStatsStore.getInstance(context).statsFlow
        }
        val stats by statsFlow.collectAsState(initial = ListeningStatsSnapshot())
        OnlineBentoDashboard(
            stats = stats,
            resolvingTrackId = resolvingTrackId,
            errorMessage = errorMessage,
            contentPadding = contentPadding,
            listState = listState,
            onPlayTrack = onTrackClick,
            onMoodQuery = onMoodQuery,
            onPlayRecent = onPlayRecent,
            onSubViewChange = onSubViewChange,
            radioStations = radioStations,
            isLoadingRadio = isLoadingRadio,
            radioError = radioError,
            isLiveStream = isLiveStream,
            onLoadRadio = onLoadRadio,
            onPlayRadio = onPlayRadio,
            favoriteTrackKeys = favoriteTrackKeys,
            downloadedVideoIds = downloadedVideoIds,
            downloadProgress = downloadProgress,
            playlistCount = playlistCount,
            onOpenPlaylists = onOpenPlaylists,
            onOpenDownloads = onOpenDownloads,
            onToggleFavoriteOnline = onToggleFavoriteOnline,
            onAddToPlaylistOnline = onAddToPlaylistOnline,
            onDownloadOnline = onDownloadOnline,
            onDeleteDownload = onDeleteDownload
        )
        return
    }

    LazyColumn(state = listState, contentPadding = contentPadding) {
        if (errorMessage != null) {
            item(key = "online_error") {
                Text(
                    text = errorMessage,
                    color = if (colors.isLight) colors.textPrimary else Color(0xFFFFA0A0),
                    fontSize = 13.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (colors.isLight) Color(0xFFD93025).copy(alpha = 0.12f) else Color(0x22FF6B6B))
                        .padding(horizontal = 14.dp, vertical = 11.dp)
                )
            }
        }
        items(tracks, key = { it.id }, contentType = { "online_row" }) { track ->
            val isActive = activeMediaId == "yt:${track.id}"
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (isActive) { if (colors.isLight) colors.surfaceElevated else Color(0xFF1A2930) } else Color.Transparent)
                    .clickable { onTrackClick(track) }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AlbumArtTile(contentUri = track.thumbnailUrl, size = 48.dp, cornerRadius = 10.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    Text(
                        text = OnlineQueryParser.cleanDisplayTitle(track.title, track.artist),
                        color = colors.textPrimary,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(6.dp))
                val videoId = onlineVideoId(track)
                val progress = downloadProgress[videoId]
                val downloaded = videoId in downloadedVideoIds
                when {
                    downloaded -> Text(
                        text = "\u2713",
                        color = Color(0xFF34D399),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                    progress != null -> Text(
                        text = "${(progress * 100).toInt().coerceAtLeast(1)}%",
                        color = Color(0xFF34D399),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                }
                if (resolvingTrackId == track.id) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = if (colors.isLight) colors.textPrimary else Color(0xFFD9F3FF), strokeWidth = 2.dp)
                } else {
                    OnlineTrackActions(
                        favorite = onlineTrackKey(track) in favoriteTrackKeys,
                        downloaded = downloaded,
                        progress = progress,
                        onToggleFavorite = { onToggleFavoriteOnline(track) },
                        onAddToPlaylist = { onAddToPlaylistOnline(track) },
                        onDownload = { onDownloadOnline(track) },
                        onDeleteDownload = { onDeleteDownload(videoId) },
                        iconTint = colors.textSecondary
                    )
                }
            }
        }
    }
}

private fun formatOnlineDuration(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0L) / 1000L).toInt()
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
