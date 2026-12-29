package com.zerowaste.music.ui.components

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import com.zerowaste.music.MusicViewModel
import com.zerowaste.music.offlineFileUri
import com.zerowaste.music.syntheticOfflineTrackId
import com.zerowaste.music.core.db.DownloadedTrackEntity
import com.zerowaste.music.core.db.PlaylistEntity
import com.zerowaste.music.core.db.PlaylistItemEntity
import com.zerowaste.music.core.db.TrackEntity
import com.zerowaste.music.core.db.TrackKeys
import com.zerowaste.music.core.db.TrackRowUi
import com.zerowaste.music.core.db.UnifiedFavoriteEntity
import com.zerowaste.music.data.online.OnlineTrack
import com.zerowaste.music.ui.AlbumArtTile
import com.zerowaste.music.ui.LiquidGlassIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private val SheetInk = Color(0xFF1C1C1E)
private val SheetSurface = Color(0xFF2C2C2E)
private val SheetInkText = Color(0xFFFFFFFF)
private val SheetSubText = Color(0xFF9A9AA2)
private val SheetAccent = Color(0xFFFA2D48)
private val SheetDivider = Color.White.copy(alpha = 0.12f)
private val SheetBorder = Color.White.copy(alpha = 0.10f)
private val SheetShape = RoundedCornerShape(24.dp)
private val SheetRowShape = RoundedCornerShape(12.dp)
private val BadgeDownloaded = Color(0xFF34D399)

private val VideoIdPatterns = listOf(
    Regex("""[?&]v=([A-Za-z0-9_-]{6,})"""),
    Regex("""youtu.be/([A-Za-z0-9_-]{6,})"""),
    Regex("""/(?:shorts|embed|live)/([A-Za-z0-9_-]{6,})""")
)

fun onlineVideoId(track: OnlineTrack): String {
    val url = track.url.ifBlank { track.id }
    for (pattern in VideoIdPatterns) {
        pattern.find(url)?.let { return it.groupValues[1] }
    }
    return track.id.ifBlank { url }
}

fun onlineVideoIdFromKey(trackKey: String): String = trackKey.substringAfter(':', missingDelimiterValue = "")

fun onlineTrackKey(track: OnlineTrack): String = TrackKeys.youtube(onlineVideoId(track))

val PlaylistAddIcon: ImageVector by lazy {
    sheetIcon("PlaylistAdd", "M3 6h12 M3 11h12 M3 16h7 M18 8v8 M14 12h8")
}
val TrashIcon: ImageVector by lazy {
    sheetIcon("Trash", "M4 7h16 M9 7V4h6v3 M6 7l1 13h10l1-13 M10 11v6 M14 11v6")
}
val DownloadIcon: ImageVector by lazy {
    sheetIcon("Download", "M12 4v11 M7 11l5 5 5-5 M5 20h14")
}
val CheckIcon: ImageVector by lazy {
    sheetIcon("Check", "M5 13l4 4L19 7")
}
val PlusIcon: ImageVector by lazy {
    sheetIcon("Plus", "M12 5v14 M5 12h14")
}
private val OverflowIcon: ImageVector by lazy {
    ImageVector.Builder("More", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            pathData = PathParser().parsePathString(
                "M7 12a2 2 0 1 1-4 0 2 2 0 1 1 4 0z M14 12a2 2 0 1 1-4 0 2 2 0 1 1 4 0z M21 12a2 2 0 1 1-4 0 2 2 0 1 1 4 0z"
            ).toNodes(),
            pathFillType = androidx.compose.ui.graphics.PathFillType.NonZero,
            fill = SolidColor(Color.White)
        ).build()
}

private fun sheetIcon(name: String, data: String): ImageVector {
    val path = PathParser().parsePathString(data).toNodes()
    return ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(
            pathData = path,
            pathFillType = androidx.compose.ui.graphics.PathFillType.NonZero,
            fill = null,
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
}

@Composable
fun rememberMusicViewModel(): MusicViewModel? {
    val context = LocalContext.current
    val activity = remember(context) { context.findMusicHostActivity() }
    return remember(activity) { activity?.let { ViewModelProvider(it)[MusicViewModel::class.java] } }
}

private tailrec fun android.content.Context.findMusicHostActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is android.content.ContextWrapper -> baseContext.findMusicHostActivity()
    else -> null
}

data class PlaylistTrackPayload(
    val trackKey: String,
    val sourceType: String,
    val title: String,
    val artist: String,
    val album: String,
    val artworkUrl: String?,
    val uriOrVideoId: String,
    val durationMs: Long
)

fun playlistPayload(track: OnlineTrack): PlaylistTrackPayload {
    val videoId = onlineVideoId(track)
    return PlaylistTrackPayload(
        trackKey = TrackKeys.youtube(videoId),
        sourceType = TrackKeys.SOURCE_YOUTUBE,
        title = track.title,
        artist = track.artist,
        album = "",
        artworkUrl = track.thumbnailUrl,
        uriOrVideoId = videoId,
        durationMs = track.durationMs
    )
}

fun playlistPayload(track: TrackRowUi): PlaylistTrackPayload = PlaylistTrackPayload(
    trackKey = TrackKeys.local(track.id),
    sourceType = TrackKeys.SOURCE_LOCAL,
    title = track.title,
    artist = track.artist,
    album = "",
    artworkUrl = null,
    uriOrVideoId = track.contentUri,
    durationMs = track.durationMs
)

fun playlistPayload(favorite: UnifiedFavoriteEntity): PlaylistTrackPayload = PlaylistTrackPayload(
    trackKey = favorite.trackKey,
    sourceType = favorite.sourceType,
    title = favorite.title,
    artist = favorite.artist,
    album = favorite.album,
    artworkUrl = favorite.artworkUrl,
    uriOrVideoId = favorite.uriOrVideoId,
    durationMs = favorite.durationMs
)

fun playlistPayload(track: DownloadedTrackEntity): PlaylistTrackPayload = PlaylistTrackPayload(
    trackKey = TrackKeys.youtube(track.videoId),
    sourceType = TrackKeys.SOURCE_YOUTUBE,
    title = track.title,
    artist = track.artist,
    album = track.album,
    artworkUrl = track.localCoverPath
        ?.let(::File)
        ?.takeIf { it.isFile && it.length() > 0L }
        ?.let { Uri.fromFile(it).toString() },
    uriOrVideoId = track.videoId,
    durationMs = track.durationMs
)

private fun UnifiedFavoriteEntity.toLocalTrack(): TrackEntity = TrackEntity(
    id = onlineVideoIdFromKey(trackKey).toLongOrNull() ?: -1L,
    mediaStoreId = 0L,
    title = title,
    artist = artist,
    album = album,
    durationMs = durationMs,
    contentUri = uriOrVideoId,
    normalizedTitle = "",
    normalizedArtist = "",
    updatedAt = 0L
)

private fun UnifiedFavoriteEntity.toOnlineTrack(): OnlineTrack {
    val videoId = onlineVideoIdFromKey(trackKey).ifBlank { uriOrVideoId }
    return OnlineTrack(
        id = videoId,
        url = "https://www.youtube.com/watch?v=$videoId",
        title = title,
        artist = artist,
        durationMs = durationMs,
        thumbnailUrl = artworkUrl
    )
}

private fun artUriFor(artworkUrl: String?, uriOrVideoId: String?): String? {
    val art = artworkUrl?.trim().orEmpty()
    if (art.isNotEmpty()) return art
    val fallback = uriOrVideoId?.trim().orEmpty()
    return fallback.takeIf {
        it.startsWith("content://", ignoreCase = true) || it.startsWith("file://", ignoreCase = true)
    }
}

private fun playlistItemArtworkUri(
    item: PlaylistItemEntity,
    downloadedByVideoId: Map<String, DownloadedTrackEntity>
): String? {
    if (item.sourceType == TrackKeys.SOURCE_YOUTUBE) {
        val videoId = onlineVideoIdFromKey(item.trackKey).ifBlank { item.uriOrVideoId }
        val localCover = downloadedByVideoId[videoId]?.localCoverPath
            ?.let(::File)
            ?.takeIf { it.isFile && it.length() > 0L }
            ?.let { Uri.fromFile(it).toString() }
        if (localCover != null) return localCover
    }
    return artUriFor(item.artworkUrl, item.uriOrVideoId)
}

@Composable
private fun HairlineDivider(startIndent: Dp = 0.dp) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = startIndent)
            .height(0.5.dp)
            .background(SheetDivider)
    )
}

@Composable
private fun SheetHeader(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    action: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (onBack != null) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .semantics { contentDescription = "Back" }
                    .clickable(role = Role.Button, onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(LiquidGlassIcons.ArrowBack, contentDescription = null, tint = SheetInkText, modifier = Modifier.size(20.dp))
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = SheetInkText,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(text = subtitle, color = SheetSubText, fontSize = 13.sp, maxLines = 1)
            }
        }
        action?.invoke()
    }
}

@Composable
private fun PillAction(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        color = SheetAccent,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(SheetAccent.copy(alpha = 0.16f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    )
}

@Composable
private fun CreatePill(enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (enabled) SheetAccent else Color.White.copy(alpha = 0.08f))
            .clickable(role = Role.Button, enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "Create",
            color = if (enabled) Color.White else SheetSubText.copy(alpha = 0.55f),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun CapsulePlayButton(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .height(38.dp)
            .clip(CircleShape)
            .background(SheetAccent.copy(alpha = 0.16f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = SheetAccent, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(text = label, color = SheetAccent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun PlayShuffleButtons(onPlay: () -> Unit, onShuffle: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CapsulePlayButton("Play", LiquidGlassIcons.Play, onPlay, Modifier.weight(1f))
        CapsulePlayButton("Shuffle", LiquidGlassIcons.Shuffle, onShuffle, Modifier.weight(1f))
    }
}

@Composable
private fun ArtworkPlaceholder(size: Dp, cornerRadius: Dp) {
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(Color.White.copy(alpha = 0.08f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = LiquidGlassIcons.MusicNote,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.55f),
            modifier = Modifier.size(size * 0.4f)
        )
    }
}

private data class OverflowAction(
    val label: String,
    val icon: ImageVector? = null,
    val tint: Color = SheetAccent,
    val onClick: () -> Unit
)

@Composable
private fun OverflowMenu(
    itemLabel: String,
    actions: List<OverflowAction>
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .semantics { contentDescription = "More options for $itemLabel" }
                .clickable(role = Role.Button) { open = true },
            contentAlignment = Alignment.Center
        ) {
            Icon(OverflowIcon, contentDescription = null, tint = SheetSubText, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = SheetSurface
        ) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = { Text(action.label, color = action.tint, fontSize = 15.sp) },
                    leadingIcon = action.icon?.let { icon ->
                        {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = action.tint,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    },
                    onClick = {
                        open = false
                        action.onClick()
                    }
                )
            }
        }
    }
}

@Composable
private fun CollectionRow(
    title: String,
    artist: String,
    artworkUrl: String?,
    uriOrVideoId: String? = null,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val artUri = artUriFor(artworkUrl, uriOrVideoId)
        if (artUri != null) {
            AlbumArtTile(contentUri = artUri, size = 48.dp, cornerRadius = 6.dp, title = title, artist = artist)
        } else {
            ArtworkPlaceholder(size = 48.dp, cornerRadius = 6.dp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = SheetInkText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = artist.ifBlank { "Unknown Artist" },
                color = SheetSubText,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        trailing()
    }
    HairlineDivider(startIndent = 60.dp)
}

@Composable
private fun HeartToggle(active: Boolean, onToggle: () -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .semantics { contentDescription = if (active) "Remove favorite" else "Add favorite" }
            .clickable(role = Role.Button, onClick = onToggle),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (active) LiquidGlassIcons.HeartFilled else LiquidGlassIcons.HeartOutline,
            contentDescription = null,
            tint = if (active) SheetAccent else SheetSubText,
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun SheetEmptyState(title: String, subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 44.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = LiquidGlassIcons.HeartOutline,
            contentDescription = null,
            tint = SheetAccent.copy(alpha = 0.7f),
            modifier = Modifier.size(36.dp)
        )
        Text(text = title, color = SheetInkText, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text(text = subtitle, color = SheetSubText, fontSize = 12.sp)
    }
}

@Composable
private fun SheetTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(color = SheetInkText, fontSize = 14.sp),
        cursorBrush = SolidColor(SheetAccent),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        modifier = modifier,
        decorationBox = { inner ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                if (value.isEmpty()) {
                    Text(placeholder, color = SheetSubText, fontSize = 14.sp, maxLines = 1)
                }
                inner()
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnifiedFavoritesSheet(
    viewModel: MusicViewModel,
    onDismiss: () -> Unit
) {
    val favorites by viewModel.unifiedFavorites.collectAsState()
    Box(Modifier.fillMaxSize().background(SheetInk).statusBarsPadding().navigationBarsPadding()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp)
                .padding(bottom = 100.dp)
        ) {
            SheetHeader(
                title = "Favorites",
                onBack = onDismiss,
                subtitle = if (favorites.size == 1) "1 song" else "${favorites.size} songs",
                action = if (favorites.isNotEmpty()) {
                    {
                        PillAction("Play All") {
                            viewModel.playUnifiedFavorites(0)
                            onDismiss()
                        }
                    }
                } else null
            )
            Spacer(Modifier.height(8.dp))
            if (favorites.isEmpty()) {
                SheetEmptyState("No favorites yet", "Tap the heart on any song to save it here")
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f)
                ) {
                    itemsIndexed(favorites, key = { _, favorite -> favorite.trackKey }) { index, favorite ->
                        CollectionRow(
                            title = favorite.title,
                            artist = favorite.artist,
                            artworkUrl = favorite.artworkUrl,
                            uriOrVideoId = favorite.uriOrVideoId,
                            onClick = {
                                viewModel.playUnifiedFavorites(index)
                                onDismiss()
                            },
                            trailing = {
                                HeartToggle(active = true) {
                                    if (favorite.sourceType == TrackKeys.SOURCE_YOUTUBE) {
                                        viewModel.toggleFavoriteOnline(favorite.toOnlineTrack())
                                    } else {
                                        viewModel.toggleFavoriteLocal(favorite.toLocalTrack())
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistsSheet(
    viewModel: MusicViewModel,
    onDismiss: () -> Unit,
    onOpenPlaylist: (PlaylistEntity) -> Unit
) {
    val playlists by viewModel.playlists.collectAsState()
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    if (showNewPlaylistDialog) {
        val trimmed = newName.trim()
        AlertDialog(
            onDismissRequest = {
                showNewPlaylistDialog = false
                newName = ""
            },
            containerColor = SheetSurface,
            titleContentColor = SheetInkText,
            textContentColor = SheetSubText,
            title = { Text("New Playlist", fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                SheetTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = "Playlist name"
                )
            },
            confirmButton = {
                TextButton(
                    enabled = trimmed.isNotEmpty(),
                    onClick = {
                        if (trimmed.isNotEmpty()) {
                            viewModel.createPlaylist(trimmed)
                            newName = ""
                            showNewPlaylistDialog = false
                        }
                    }
                ) {
                    Text(
                        text = "Create",
                        color = if (trimmed.isNotEmpty()) SheetAccent else SheetSubText,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showNewPlaylistDialog = false
                        newName = ""
                    }
                ) {
                    Text("Cancel", color = SheetSubText)
                }
            }
        )
    }
    Box(Modifier.fillMaxSize().background(SheetInk).statusBarsPadding().navigationBarsPadding()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp)
                .padding(bottom = 100.dp)
        ) {
            SheetHeader(
                title = "Playlists",
                onBack = onDismiss,
                action = {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .semantics { contentDescription = "New playlist" }
                            .clickable(role = Role.Button) { showNewPlaylistDialog = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(PlusIcon, contentDescription = null, tint = SheetAccent, modifier = Modifier.size(22.dp))
                    }
                }
            )
            Spacer(Modifier.height(8.dp))
            if (playlists.isEmpty()) {
                SheetEmptyState("No playlists yet", "Create a playlist and mix local + online tracks")
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f)
                ) {
                    items(playlists, key = { it.id }) { playlist ->
                        PlaylistRow(
                            viewModel = viewModel,
                            playlist = playlist,
                            onOpen = { onOpenPlaylist(playlist) },
                            onDelete = { viewModel.deletePlaylist(playlist.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistRow(
    viewModel: MusicViewModel,
    playlist: PlaylistEntity,
    onOpen: () -> Unit,
    onDelete: () -> Unit
) {
    val items by remember(playlist.id) { viewModel.getPlaylistItems(playlist.id) }.collectAsState(initial = emptyList())
    val first = items.firstOrNull()
    val artUri = first?.let { artUriFor(it.artworkUrl, it.uriOrVideoId) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (artUri != null && first != null) {
            AlbumArtTile(
                contentUri = artUri,
                size = 52.dp,
                cornerRadius = 8.dp,
                title = first.title,
                artist = first.artist
            )
        } else {
            ArtworkPlaceholder(size = 52.dp, cornerRadius = 8.dp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = playlist.name,
                color = SheetInkText,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (items.isNotEmpty()) {
                Text(
                    text = if (items.size == 1) "1 song" else "${items.size} songs",
                    color = SheetSubText,
                    fontSize = 13.sp,
                    maxLines = 1
                )
            }
        }
        OverflowMenu(
            itemLabel = playlist.name,
            actions = listOf(OverflowAction("Delete Playlist", onClick = onDelete))
        )
    }
    HairlineDivider(startIndent = 64.dp)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadedTracksSheet(
    viewModel: MusicViewModel,
    onDismiss: () -> Unit
) {
    val downloaded by viewModel.downloadedTracks.collectAsState()
    val activeDownloads by viewModel.downloadProgress.collectAsState()
    var addToPlaylistPayload by remember { mutableStateOf<PlaylistTrackPayload?>(null) }
    val playTrack: (DownloadedTrackEntity) -> Unit = { track ->
        viewModel.playCandidate(track.toOfflinePlaybackTrack())
        onDismiss()
    }
    Box(Modifier.fillMaxSize().background(SheetInk).statusBarsPadding().navigationBarsPadding()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp)
                .padding(bottom = 100.dp)
        ) {
            SheetHeader(
                title = "Downloaded",
                onBack = onDismiss,
                subtitle = if (downloaded.size == 1) "1 song" else "${downloaded.size} songs"
            )
            Spacer(Modifier.height(8.dp))
            if (downloaded.isNotEmpty()) {
                PlayShuffleButtons(
                    onPlay = { playTrack(downloaded.first()) },
                    onShuffle = { downloaded.randomOrNull()?.let(playTrack) }
                )
                Spacer(Modifier.height(10.dp))
            }
            if (activeDownloads.isNotEmpty()) {
                activeDownloads.entries.forEach { (_, rawProgress) ->
                    val progress = rawProgress.coerceIn(0f, 1f)
                    val percent = (progress * 100).toInt().coerceAtLeast(1)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Downloading",
                                color = SheetInkText,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "$percent%",
                                color = SheetAccent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape),
                            color = SheetAccent,
                            trackColor = Color.White.copy(alpha = 0.12f)
                        )
                    }
                    HairlineDivider()
                }
                Spacer(Modifier.height(4.dp))
            }
            if (downloaded.isEmpty()) {
                if (activeDownloads.isEmpty()) {
                    SheetEmptyState("No downloads yet", "Download songs from Online or Now Playing to listen offline")
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f)
                ) {
                    items(downloaded, key = { it.videoId }) { track ->
                        val coverFile = remember(track.localCoverPath) {
                            track.localCoverPath?.let(::File)?.takeIf { it.isFile && it.length() > 0L }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) { playTrack(track) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (coverFile != null) {
                                LocalCoverArt(file = coverFile, size = 48.dp, cornerRadius = 6.dp)
                            } else {
                                ArtworkPlaceholder(size = 48.dp, cornerRadius = 6.dp)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = track.title,
                                    color = SheetInkText,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${track.artist.ifBlank { "Unknown Artist" }} · ${formatFileSize(track.fileSizeBytes)}",
                                    color = SheetSubText,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OverflowMenu(
                                itemLabel = track.title,
                                actions = listOf(
                                    OverflowAction(
                                        label = "Add to Playlist",
                                        icon = PlaylistAddIcon,
                                        tint = SheetInkText,
                                        onClick = { addToPlaylistPayload = playlistPayload(track) }
                                    ),
                                    OverflowAction(
                                        label = "Remove Download",
                                        onClick = { viewModel.deleteDownloadedTrack(track.videoId) }
                                    )
                                )
                            )
                        }
                        HairlineDivider(startIndent = 60.dp)
                    }
                }
            }
        }
    }
    addToPlaylistPayload?.let { payload ->
        AddToPlaylistDialog(
            viewModel = viewModel,
            track = payload,
            onDismiss = { addToPlaylistPayload = null }
        )
    }
}

internal fun DownloadedTrackEntity.toOfflinePlaybackTrack(): TrackEntity {
    val id = syntheticOfflineTrackId(videoId)
    return TrackEntity(
        id = id,
        mediaStoreId = 0L,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        contentUri = offlineFileUri(File(localAudioPath)),
        normalizedTitle = "",
        normalizedArtist = "",
        updatedAt = 0L
    )
}

@Composable
private fun LocalCoverArt(file: File, size: Dp, cornerRadius: Dp) {
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val bitmap by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = file.absolutePath,
        key2 = file.lastModified(),
        key3 = file.length()
    ) {
        value = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }.getOrNull()
        }
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(Color(0xFF1D222E))
            .border(0.5.dp, Color.White.copy(alpha = 0.08f), shape),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = LiquidGlassIcons.MusicNote,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.42f),
                modifier = Modifier.size(size * 0.46f)
            )
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    val mb = bytes.coerceAtLeast(0L) / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailSheet(
    viewModel: MusicViewModel,
    playlist: PlaylistEntity,
    onBack: () -> Unit,
    onDismiss: () -> Unit
) {
    val items by remember(playlist.id) { viewModel.getPlaylistItems(playlist.id) }.collectAsState(initial = emptyList())
    val downloaded by viewModel.downloadedTracks.collectAsState()
    val downloadedByVideoId = remember(downloaded) { downloaded.associateBy { it.videoId } }
    Box(Modifier.fillMaxSize().background(SheetInk).statusBarsPadding().navigationBarsPadding()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp)
                .padding(bottom = 100.dp)
        ) {
            SheetHeader(
                title = playlist.name,
                subtitle = if (items.size == 1) "1 song" else "${items.size} songs",
                onBack = onBack
            )
            Spacer(Modifier.height(8.dp))
            if (items.isEmpty()) {
                SheetEmptyState("This playlist is empty", "Open a track menu and choose Add to Playlist")
            } else {
                PlayShuffleButtons(
                    onPlay = {
                        viewModel.playPlaylist(playlist.id, 0)
                        onDismiss()
                    },
                    onShuffle = {
                        viewModel.playPlaylist(playlist.id, items.indices.random())
                        onDismiss()
                    }
                )
                Spacer(Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f)
                ) {
                    itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                        val artUri = playlistItemArtworkUri(item, downloadedByVideoId)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) {
                                    viewModel.playPlaylist(playlist.id, index)
                                    onDismiss()
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (artUri != null) {
                                AlbumArtTile(
                                    contentUri = artUri,
                                    size = 48.dp,
                                    cornerRadius = 6.dp,
                                    title = item.title,
                                    artist = item.artist
                                )
                            } else {
                                ArtworkPlaceholder(size = 48.dp, cornerRadius = 6.dp)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = item.title,
                                    color = SheetInkText,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.artist.ifBlank { "Unknown Artist" },
                                    color = SheetSubText,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OverflowMenu(
                                itemLabel = item.title,
                                actions = listOf(
                                    OverflowAction(
                                        label = "Remove from Playlist",
                                        onClick = { viewModel.removeTrackFromPlaylist(item.id) }
                                    )
                                )
                            )
                        }
                        HairlineDivider(startIndent = 60.dp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistDialog(
    viewModel: MusicViewModel,
    track: PlaylistTrackPayload,
    onDismiss: () -> Unit
) {
    val playlists by viewModel.playlists.collectAsState()
    val haptic = LocalHapticFeedback.current
    val onPlaylistResult: (String) -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    var newName by remember { mutableStateOf("") }
    var pendingCreate by remember { mutableStateOf<Pair<String, Set<Long>>?>(null) }
    var showInput by remember { mutableStateOf(playlists.isEmpty()) }
    LaunchedEffect(playlists.isEmpty()) { if (playlists.isEmpty()) showInput = true }
    LaunchedEffect(playlists, pendingCreate) {
        val pending = pendingCreate ?: return@LaunchedEffect
        val created = playlists.firstOrNull { it.name == pending.first && it.id !in pending.second }
        if (created != null) {
            viewModel.addTrackToPlaylist(
                playlistId = created.id,
                trackKey = track.trackKey,
                sourceType = track.sourceType,
                title = track.title,
                artist = track.artist,
                album = track.album,
                artworkUrl = track.artworkUrl,
                uriOrVideoId = track.uriOrVideoId,
                durationMs = track.durationMs,
                onResult = onPlaylistResult
            )
            pendingCreate = null
            onDismiss()
        }
    }
    val addTo: (Long) -> Unit = { playlistId ->
        viewModel.addTrackToPlaylist(
            playlistId = playlistId,
            trackKey = track.trackKey,
            sourceType = track.sourceType,
            title = track.title,
            artist = track.artist,
            album = track.album,
            artworkUrl = track.artworkUrl,
            uriOrVideoId = track.uriOrVideoId,
            durationMs = track.durationMs,
            onResult = onPlaylistResult
        )
        onDismiss()
    }
    val keyboardController = LocalSoftwareKeyboardController.current
    val trackArtUri = artUriFor(track.artworkUrl, track.uriOrVideoId)
    val trimmed = newName.trim()
    val canCreate = trimmed.isNotEmpty()
    val createNewPlaylist = {
        if (canCreate) {
            pendingCreate = trimmed to playlists.mapTo(HashSet()) { it.id }
            viewModel.createPlaylist(trimmed)
            newName = ""
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetInk.copy(alpha = 0.88f),
        contentColor = SheetInkText,
        shape = SheetShape,
        scrimColor = Color.Black.copy(alpha = 0.55f),
        tonalElevation = 0.dp,
        sheetMaxWidth = 560.dp,
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 10.dp, bottom = 8.dp)
                    .size(width = 38.dp, height = 5.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.26f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, SheetBorder, SheetShape)
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 20.dp)
                .imePadding()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (trackArtUri != null) {
                    AlbumArtTile(
                        contentUri = trackArtUri,
                        size = 40.dp,
                        cornerRadius = 8.dp,
                        title = track.title,
                        artist = track.artist
                    )
                } else {
                    ArtworkPlaceholder(size = 40.dp, cornerRadius = 8.dp)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = track.title,
                        color = SheetInkText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist.ifBlank { "Unknown Artist" },
                        color = SheetSubText,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f))
                        .semantics { contentDescription = "Close" }
                        .clickable(role = Role.Button, onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = LiquidGlassIcons.Clear,
                        contentDescription = null,
                        tint = SheetInkText.copy(alpha = 0.8f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SheetRowShape)
                    .clickable(role = Role.Button) {
                        showInput = true
                        keyboardController?.show()
                    }
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(PlusIcon, contentDescription = null, tint = SheetAccent, modifier = Modifier.size(18.dp))
                Text(
                    text = "+ New Playlist",
                    color = SheetAccent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
            if (showInput) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SheetTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = "New playlist name",
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { createNewPlaylist() })
                    )
                    CreatePill(enabled = canCreate, onClick = createNewPlaylist)
                }
            }
            Spacer(Modifier.height(12.dp))
            if (playlists.isEmpty()) {
                SheetEmptyState("No playlists yet", "Create a playlist above.")
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(playlists, key = { it.id }) { playlist ->
                        val items by remember(playlist.id) { viewModel.getPlaylistItems(playlist.id) }.collectAsState(initial = emptyList())
                        val artUri = items.firstOrNull()?.let { playlistItemArtworkUri(it, emptyMap()) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(SheetRowShape)
                                .clickable(role = Role.Button) { addTo(playlist.id) }
                                .padding(horizontal = 10.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (artUri != null) {
                                AlbumArtTile(
                                    contentUri = artUri,
                                    size = 40.dp,
                                    cornerRadius = 8.dp,
                                    title = playlist.name
                                )
                            } else {
                                ArtworkPlaceholder(size = 40.dp, cornerRadius = 8.dp)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = playlist.name,
                                    color = SheetInkText,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (items.size == 1) "1 song" else "${items.size} songs",
                                    color = SheetSubText,
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            }
                            Icon(PlaylistAddIcon, null, tint = SheetAccent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactAction(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .size(30.dp)
            .clip(CircleShape)
            .semantics { this.contentDescription = contentDescription }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
fun OnlineTrackActions(
    favorite: Boolean,
    downloaded: Boolean,
    progress: Float?,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownload: () -> Unit,
    onDeleteDownload: () -> Unit,
    modifier: Modifier = Modifier,
    iconTint: Color = Color.White.copy(alpha = 0.78f),
    heartTint: Color = Color(0xFFFF375F),
    downloadedTint: Color = BadgeDownloaded
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        CompactAction(
            contentDescription = if (favorite) "Remove favorite" else "Add favorite",
            onClick = onToggleFavorite
        ) {
            Icon(
                imageVector = if (favorite) LiquidGlassIcons.HeartFilled else LiquidGlassIcons.HeartOutline,
                contentDescription = null,
                tint = if (favorite) heartTint else iconTint,
                modifier = Modifier.size(18.dp)
            )
        }
        CompactAction(
            contentDescription = "Add to playlist",
            onClick = onAddToPlaylist
        ) {
            Icon(
                imageVector = PlaylistAddIcon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp)
            )
        }
        when {
            downloaded -> CompactAction(
                contentDescription = "Delete download",
                onClick = onDeleteDownload
            ) {
                Icon(
                    imageVector = CheckIcon,
                    contentDescription = null,
                    tint = downloadedTint,
                    modifier = Modifier.size(18.dp)
                )
            }
            progress != null -> Box(
                modifier = Modifier.size(30.dp).semantics { contentDescription = "Downloading" },
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.size(17.dp),
                    color = downloadedTint,
                    strokeWidth = 2.dp,
                    trackColor = Color.White.copy(alpha = 0.14f)
                )
            }
            else -> CompactAction(
                contentDescription = "Download",
                onClick = onDownload
            ) {
                Icon(
                    imageVector = DownloadIcon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun TrackCollectionActions(
    favorite: Boolean,
    downloaded: Boolean,
    progress: Float?,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownload: () -> Unit,
    onDeleteDownload: () -> Unit,
    modifier: Modifier = Modifier,
    iconTint: Color = SheetSubText,
    heartTint: Color = SheetAccent
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        CompactAction(if (favorite) "Remove favorite" else "Add favorite", onToggleFavorite) {
            Icon(
                imageVector = if (favorite) LiquidGlassIcons.HeartFilled else LiquidGlassIcons.HeartOutline,
                contentDescription = null,
                tint = if (favorite) heartTint else iconTint,
                modifier = Modifier.size(17.dp)
            )
        }
        CompactAction("Add to playlist", onAddToPlaylist) {
            Icon(PlaylistAddIcon, null, tint = iconTint, modifier = Modifier.size(17.dp))
        }
        when {
            downloaded -> CompactAction("Delete download", onDeleteDownload) {
                Icon(CheckIcon, null, tint = BadgeDownloaded, modifier = Modifier.size(17.dp))
            }
            progress != null -> Box(
                modifier = Modifier.size(30.dp).semantics { contentDescription = "Downloading" },
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.size(16.dp),
                    color = BadgeDownloaded,
                    strokeWidth = 2.dp,
                    trackColor = Color.White.copy(alpha = 0.14f)
                )
            }
            else -> CompactAction("Download", onDownload) {
                Icon(DownloadIcon, null, tint = iconTint, modifier = Modifier.size(17.dp))
            }
        }
    }
}
