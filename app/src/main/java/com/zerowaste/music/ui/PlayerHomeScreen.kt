package com.zerowaste.music.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelProvider
import androidx.compose.ui.graphics.rememberGraphicsLayer
import com.zerowaste.music.MusicViewModel
import com.zerowaste.music.data.online.OnlineSearchCache
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.zerowaste.music.core.db.DownloadedTrackEntity
import com.zerowaste.music.core.db.PlaylistEntity
import com.zerowaste.music.core.db.TrackRowUi
import com.zerowaste.music.data.online.OnlineQueryParser
import com.zerowaste.music.data.online.OnlineTrack
import com.zerowaste.music.data.radio.RadioStation
import com.zerowaste.music.player.PlaybackUiState
import com.zerowaste.music.ui.theme.BackdropRecordings
import com.zerowaste.music.ui.components.AddToPlaylistDialog
import com.zerowaste.music.ui.components.CollectionBentoGrid
import com.zerowaste.music.ui.components.PlaylistTrackPayload
import com.zerowaste.music.ui.components.DownloadedTracksSheet
import com.zerowaste.music.ui.components.PlaylistsSheet
import com.zerowaste.music.ui.components.PlaylistDetailSheet
import com.zerowaste.music.ui.components.UnifiedFavoritesSheet
import com.zerowaste.music.ui.components.onlineTrackKey
import com.zerowaste.music.ui.components.onlineVideoId
import com.zerowaste.music.ui.components.playlistPayload
import com.zerowaste.music.ui.components.rememberMusicViewModel
import com.zerowaste.music.ui.components.PixelVibeHeader
import com.zerowaste.music.ui.theme.LocalLiquidGlassColors
import com.zerowaste.music.ui.theme.LiquidGlassVariant
import com.zerowaste.music.ui.theme.frostedGlass
import com.zerowaste.music.ui.theme.pressScale
import com.zerowaste.music.ui.theme.specularRim
import com.zerowaste.music.voice.VoiceUiState
import kotlinx.coroutines.flow.MutableStateFlow

enum class HomeTab { Library, Queue, Online }

private enum class CollectionDestination { Root, Favorites, Downloads, Playlists, PlaylistDetail }

@Composable
fun PlayerHomeScreen(
    tracks: List<TrackRowUi>,
    queueTracks: List<TrackRowUi>,
    playbackState: PlaybackUiState,
    voiceState: VoiceUiState,
    query: String,
    onQueryChange: (String) -> Unit,
    statusMessage: String? = null,
    onSubmit: () -> Unit,
    onToggleVoice: () -> Unit,
    isRouting: Boolean,
    onSettings: () -> Unit,
    onTrackClick: (TrackRowUi) -> Unit,
    onQueueTrackClick: (TrackRowUi) -> Unit = onTrackClick,
    onFavoriteTrackClick: (TrackRowUi, List<TrackRowUi>) -> Unit = { track, _ -> onTrackClick(track) },
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onCycleRepeatMode: () -> Unit = {},
    onToggleShuffle: () -> Unit = {},
    sleepTimerRemainingMs: Long? = null,
    onSetSleepTimer: (Int?) -> Unit = {},
    onRestoreLibrary: () -> Unit,
    favoriteTrackIds: Set<Long> = emptySet(),
    onToggleFavorite: (Long?) -> Unit = {},
    onSeekTo: (Long) -> Unit = {},
    blurEnabled: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
    modifier: Modifier = Modifier,
    selectedTab: HomeTab = HomeTab.Library,
    onSelectedTabChange: (HomeTab) -> Unit = {},
    onlineTracks: List<OnlineTrack> = emptyList(),
    isSearchingOnline: Boolean = false,
    resolvingOnlineTrackId: String? = null,
    onlineErrorMessage: String? = null,
    onlineQueue: List<OnlineTrack> = emptyList(),
    autoplayEnabled: Boolean = true,
    onAutoplayEnabledChange: (Boolean) -> Unit = {},
    onOnlineQueueItemClick: (Int) -> Unit = {},
    onOnlineTrackClick: (OnlineTrack) -> Unit = {}
) {
    val useBlur = blurEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val backdrop = rememberAmbientBackdrop(useBlur)
    var tab by remember { mutableStateOf(selectedTab) }
    LaunchedEffect(selectedTab) { tab = selectedTab }
    var showFavorites by remember { mutableStateOf(false) }
    var collectionDestination by remember { mutableStateOf(CollectionDestination.Root) }
    var selectedPlaylist by remember { mutableStateOf<PlaylistEntity?>(null) }
    val closeCollection = { collectionDestination = CollectionDestination.Root }
    val popCollection = {
        collectionDestination = if (collectionDestination == CollectionDestination.PlaylistDetail) {
            CollectionDestination.Playlists
        } else CollectionDestination.Root
    }
    var addToPlaylistPayload by remember { mutableStateOf<PlaylistTrackPayload?>(null) }
    val musicViewModel = rememberMusicViewModel()
    val activeQueueSource by (musicViewModel?.activeQueueSource ?: remember { MutableStateFlow("Library") }).collectAsState()
    val favoriteKeys by (musicViewModel?.favoriteTrackKeys ?: remember { MutableStateFlow(emptySet<String>()) }).collectAsState()
    val downloadedTracks by (musicViewModel?.downloadedTracks ?: remember { MutableStateFlow(emptyList<DownloadedTrackEntity>()) }).collectAsState()
    val downloadProgressMap by (musicViewModel?.downloadProgress ?: remember { MutableStateFlow(emptyMap<String, Float>()) }).collectAsState()
    val playlistCount by (musicViewModel?.playlists ?: remember { MutableStateFlow(emptyList<PlaylistEntity>()) }).collectAsState()
    val downloadedIds = remember(downloadedTracks) { downloadedTracks.mapTo(HashSet()) { it.videoId } }
    val currentOnlineTrack = remember(
        playbackState.currentMediaId,
        playbackState.title,
        playbackState.artist,
        playbackState.artworkUri,
        playbackState.durationMs,
        onlineQueue
    ) {
        val mediaId = playbackState.currentMediaId
        if (mediaId != null && mediaId.startsWith("yt:")) {
            val videoId = mediaId.removePrefix("yt:")
            onlineQueue.firstOrNull { "yt:${it.id}" == mediaId }
                ?: onlineQueue.firstOrNull { onlineTrackKey(it) == mediaId }
                ?: OnlineTrack(
                    id = videoId,
                    url = "https://www.youtube.com/watch?v=$videoId",
                    title = playbackState.title,
                    artist = playbackState.artist,
                    durationMs = playbackState.durationMs,
                    thumbnailUrl = playbackState.artworkUri
                )
        } else null
    }
    var onlineSubViewActive by remember { mutableStateOf(false) }
    var isPlayerExpanded by remember { mutableStateOf(false) }
    val favoriteTracks = remember(tracks, favoriteTrackIds) {
        tracks.filter { it.id in favoriteTrackIds }
    }
    val activeTrack = remember(tracks, queueTracks, playbackState.currentTrackId) {
        val id = playbackState.currentTrackId ?: return@remember null
        tracks.firstOrNull { it.id == id } ?: queueTracks.firstOrNull { it.id == id }
    }
    if (playbackState.currentTrackId == null && playbackState.currentMediaId == null && playbackState.title.isBlank() && isPlayerExpanded) {
        isPlayerExpanded = false
    }
    val showOnlineResults = tab == HomeTab.Online && onlineTracks.isNotEmpty()
    LaunchedEffect(tab) { if (tab != HomeTab.Online) onlineSubViewActive = false }
    val clearOnlineSearch = rememberOnlineSearchClearer()
    val radioUi = rememberRadioUiState()
    val vibeLines = rememberVibeLines()
    BackHandler(enabled = showOnlineResults && !isPlayerExpanded) {
        clearOnlineSearch()
        onQueryChange("")
    }
    BackHandler(enabled = showFavorites && !isPlayerExpanded) { showFavorites = false }
    BackHandler(enabled = isPlayerExpanded) { isPlayerExpanded = false }
    BackHandler(enabled = collectionDestination != CollectionDestination.Root) { popCollection() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val dismissKeyboard = {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        Unit
    }
    val listState = rememberLazyListState()
    LaunchedEffect(tab, showFavorites, isPlayerExpanded) {
        dismissKeyboard()
    }
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) dismissKeyboard()
    }

    val currentTrackId = playbackState.currentTrackId
    val newYear2027Active = rememberNewYear2027Enabled()
    var newYearInteractionTick by remember { mutableStateOf(0) }
    val frostAlpha = rememberIdleFrostAlpha(
        active = newYear2027Active && !isPlayerExpanded,
        interactionTick = newYearInteractionTick
    )
    Box(
        modifier
            .fillMaxSize()
            .background(LocalLiquidGlassColors.current.background)
            .then(
                if (newYear2027Active) {
                    Modifier.observeIdleInteraction { newYearInteractionTick++ }
                } else Modifier
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = dismissKeyboard
            )
    ) {
        Box(Modifier.fillMaxSize()) {
            AmbientOrbs(playbackState)
            Box(
                Modifier.fillMaxSize().then(
                    if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier
                )
            ) {
                when {
                    tab == HomeTab.Online -> OnlineTabSection(
                        onlineTracks = onlineTracks,
                        isSearchingOnline = isSearchingOnline,
                        resolvingOnlineTrackId = resolvingOnlineTrackId,
                        onlineErrorMessage = onlineErrorMessage,
                        playbackState = playbackState,
                        listState = listState,
                        backdrop = backdrop,
                        useBlur = useBlur,
                        dismissKeyboard = dismissKeyboard,
                        onQueryChange = onQueryChange,
                        onSubmit = onSubmit,
                        onTrackClick = onTrackClick,
                        onOnlineTrackClick = onOnlineTrackClick,
                        onSubViewChange = { onlineSubViewActive = it },
                        radioStations = radioUi.stations,
                        isLoadingRadio = radioUi.isLoading,
                        radioError = radioUi.error,
                        isLiveStream = radioUi.isLiveStream,
                        onLoadRadio = radioUi.onLoad,
                        onPlayRadio = radioUi.onPlay,
                        favoriteTrackKeys = favoriteKeys,
                        downloadedVideoIds = downloadedIds,
                        downloadProgress = downloadProgressMap,
                        playlistCount = playlistCount.size,
                        onOpenPlaylists = {
                            dismissKeyboard()
                            collectionDestination = CollectionDestination.Playlists
                        },
                        onOpenDownloads = {
                            dismissKeyboard()
                            collectionDestination = CollectionDestination.Downloads
                        },
                        onToggleFavoriteOnline = { musicViewModel?.toggleFavoriteOnline(it) },
                        onAddToPlaylistOnline = { addToPlaylistPayload = playlistPayload(it) },
                        onDownloadOnline = { musicViewModel?.downloadOnlineTrack(it) },
                        onDeleteDownload = { musicViewModel?.deleteDownloadedTrack(it) }
                    )
                    tab == HomeTab.Library && showFavorites -> FavoritesTabSection(
                        favoriteTracks = favoriteTracks,
                        currentTrackId = currentTrackId,
                        dismissKeyboard = dismissKeyboard,
                        onBack = { showFavorites = false },
                        onFavoriteTrackClick = onFavoriteTrackClick
                    )
                    tab == HomeTab.Queue -> QueueTabSection(
                        onlineQueue = onlineQueue,
                        queueTracks = queueTracks,
                        playbackState = playbackState,
                        currentTrackId = currentTrackId,
                        autoplayEnabled = autoplayEnabled,
                        listState = listState,
                        dismissKeyboard = dismissKeyboard,
                        onAutoplayEnabledChange = onAutoplayEnabledChange,
                        onOnlineQueueItemClick = onOnlineQueueItemClick,
                        onTrackClick = onQueueTrackClick
                    )
                    else -> LibraryTabSection(
                        tracks = tracks,
                        currentTrackId = currentTrackId,
                        listState = listState,
                        dismissKeyboard = dismissKeyboard,
                        onTrackClick = onTrackClick,
                        playlistCount = playlistCount.size,
                        downloadedCount = downloadedTracks.size,
                        onOpenPlaylists = {
                            dismissKeyboard()
                            collectionDestination = CollectionDestination.Playlists
                        },
                        onOpenDownloads = {
                            dismissKeyboard()
                            collectionDestination = CollectionDestination.Downloads
                        },
                        onAddToPlaylist = { addToPlaylistPayload = playlistPayload(it) }
                    )
                }
            }
        }

        TopFadeOverlay()

        if (!useBlur) BottomFadeOverlay()

        if (tab == HomeTab.Online && onlineTracks.isNotEmpty()) {
            OnlineResultsHeader(
                queryLabel = OnlineSearchCache.query,
                backdrop = backdrop,
                useBlur = useBlur,
                onBack = {
                    clearOnlineSearch()
                    onQueryChange("")
                }
            )
        }

        if (!showOnlineResults && !showFavorites && !onlineSubViewActive) {
            TopSettingsBar(
                backdrop = backdrop,
                useBlur = useBlur,
                vibeLines = vibeLines,
                screenTitle = when (tab) {
                    HomeTab.Library -> "Library"
                    HomeTab.Queue -> "Queue"
                    HomeTab.Online -> "Online"
                },
                screenSubtitle = if (tab == HomeTab.Queue) "Playing from $activeQueueSource" else null,
                showFavorites = tab == HomeTab.Library,
                onFavorites = {
                    dismissKeyboard()
                    if (musicViewModel != null) collectionDestination = CollectionDestination.Favorites
                },
                onSettings = {
                    dismissKeyboard()
                    onSettings()
                }
            )
        }

        if (newYear2027Active && !isPlayerExpanded && frostAlpha > 0.005f) {
            NewYear2027IdleScrim(
                progress = frostAlpha,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(340.dp)
            )
        }

        BottomDockColumn(
            playbackState = playbackState,
            statusMessage = statusMessage,
            activeTrack = activeTrack,
            backdrop = backdrop,
            useBlur = useBlur,
            tab = tab,
            onTabSelected = { item ->
                dismissKeyboard()
                tab = item
                onSelectedTabChange(item)
                if (item == HomeTab.Queue) showFavorites = false
            },
            query = query,
            onQueryChange = onQueryChange,
            voiceState = voiceState,
            isRouting = isRouting,
            onSubmit = onSubmit,
            onToggleVoice = onToggleVoice,
            dismissKeyboard = dismissKeyboard,
            onPrevious = onPrevious,
            onPlayPause = onPlayPause,
            onNext = onNext,
            onRestoreLibrary = onRestoreLibrary,
            onExpandPlayer = {
                dismissKeyboard()
                isPlayerExpanded = true
            },
            newYear2027Active = newYear2027Active && !isPlayerExpanded,
            frostAlpha = frostAlpha
        )

        ExpandedPlayerSection(
            visible = isPlayerExpanded && (playbackState.currentTrackId != null || playbackState.currentMediaId != null || playbackState.title.isNotBlank()),
            playbackState = playbackState,
            activeTrack = activeTrack,
            favoriteTrackIds = favoriteTrackIds,
            favoriteTrackKeys = favoriteKeys,
            onlineFavoriteKey = currentOnlineTrack?.let { onlineTrackKey(it) },
            onToggleFavorite = onToggleFavorite,
            onToggleFavoriteOnline = { currentOnlineTrack?.let { musicViewModel?.toggleFavoriteOnline(it) } },
            onSeekTo = onSeekTo,
            onPrevious = onPrevious,
            onPlayPause = onPlayPause,
            onNext = onNext,
            onCycleRepeatMode = onCycleRepeatMode,
            onToggleShuffle = onToggleShuffle,
            queueTracks = queueTracks,
            onSelectQueueTrack = onQueueTrackClick,
            sleepTimerRemainingMs = sleepTimerRemainingMs,
            onSetSleepTimer = onSetSleepTimer,
            isLiveStream = radioUi.isLiveStream,
            isOnlineTrack = currentOnlineTrack != null,
            isDownloaded = currentOnlineTrack?.let { onlineVideoId(it) in downloadedIds } == true,
            downloadProgress = currentOnlineTrack?.let { downloadProgressMap[onlineVideoId(it)] },
            onAddToPlaylist = { currentOnlineTrack?.let { addToPlaylistPayload = playlistPayload(it) } },
            onDownload = { currentOnlineTrack?.let { musicViewModel?.downloadOnlineTrack(it) } },
            onDeleteDownload = { currentOnlineTrack?.let { musicViewModel?.deleteDownloadedTrack(onlineVideoId(it)) } },
            onDismiss = { isPlayerExpanded = false }
        )

        musicViewModel?.let { vm ->
            AnimatedContent(
                targetState = collectionDestination,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    val forward = targetState != CollectionDestination.Root &&
                        (initialState == CollectionDestination.Root || targetState == CollectionDestination.PlaylistDetail)
                    val direction = if (forward) 1 else -1
                    ((slideInHorizontally(tween(280)) { direction * it } + fadeIn(tween(280))) togetherWith
                        (slideOutHorizontally(tween(280)) { -direction * it } + fadeOut(tween(280)))).apply {
                        targetContentZIndex = if (forward) 1f else -1f
                    }
                },
                label = "collection navigation"
            ) { destination ->
                when (destination) {
                    CollectionDestination.Root -> Box(Modifier.fillMaxSize())
                    CollectionDestination.Favorites -> UnifiedFavoritesSheet(vm, closeCollection)
                    CollectionDestination.Downloads -> DownloadedTracksSheet(vm, closeCollection)
                    CollectionDestination.Playlists -> PlaylistsSheet(vm, closeCollection) {
                        selectedPlaylist = it
                        collectionDestination = CollectionDestination.PlaylistDetail
                    }
                    CollectionDestination.PlaylistDetail -> selectedPlaylist?.let {
                        PlaylistDetailSheet(vm, it, { collectionDestination = CollectionDestination.Playlists }, closeCollection)
                    }
                }
            }
            addToPlaylistPayload?.let { payload ->
                AddToPlaylistDialog(
                    viewModel = vm,
                    track = payload,
                    onDismiss = { addToPlaylistPayload = null }
                )
            }
        }
    }
}

@Composable
private fun rememberAmbientBackdrop(useBlur: Boolean): LayerBackdrop? {
    val captureLayer = if (useBlur) rememberGraphicsLayer() else null
    return captureLayer?.let { layer ->
        val colors = LocalLiquidGlassColors.current
        rememberLayerBackdrop(layer) {
            drawRect(colors.background)
            drawContent()
            BackdropRecordings.recorded()
        }
    }
}

@Composable
private fun AmbientOrbs(playbackState: PlaybackUiState) {
    val colors = LocalLiquidGlassColors.current
    val nowPlayingArtwork = LocalNowPlayingArtwork.current
    val ambientArtUri = nowPlayingArtwork?.artworkUri?.takeIf { it.isNotBlank() }
    val ambientSeed = if (playbackState.isPlaying && ambientArtUri != null) {
        AlbumArtLoader.getCachedDominantColor(ambientArtUri)
    } else null
    val orbAlphaScale = if (colors.isLight) colors.orbAlpha / 0.85f else 1f
    val topOrbColor = animateColorAsState(
        targetValue = when {
            ambientSeed != null -> (if (colors.isLight) ambientSeed.pastelOrbTint() else ambientSeed)
                .copy(alpha = AmbientOrbActiveTopAlpha * orbAlphaScale)
            colors.isLight -> AmbientOrbPastelTop.copy(alpha = colors.orbAlpha)
            else -> AmbientOrbSilver
        },
        animationSpec = tween(durationMillis = 550),
        label = "ambient-orb-top"
    )
    val bottomOrbColor = animateColorAsState(
        targetValue = when {
            ambientSeed != null -> (if (colors.isLight) ambientSeed.pastelOrbTint() else ambientSeed)
                .copy(alpha = AmbientOrbActiveBottomAlpha * orbAlphaScale)
            colors.isLight -> AmbientOrbPastelBottom.copy(alpha = colors.orbAlpha)
            else -> AmbientOrbSlate
        },
        animationSpec = tween(durationMillis = 550),
        label = "ambient-orb-bottom"
    )
    Canvas(Modifier.fillMaxSize()) {
        val radius = size.maxDimension * 0.62f
        val topCenter = Offset(size.width * 0.1f, size.height * 0.1f)
        val bottomCenter = Offset(size.width * 0.92f, size.height * 0.9f)
        val top = topOrbColor.value
        val bottom = bottomOrbColor.value
        drawCircle(
            Brush.radialGradient(
                0f to top,
                0.42f to top.copy(alpha = top.alpha * 0.35f),
                1f to Color.Transparent,
                center = topCenter,
                radius = radius
            ),
            radius,
            topCenter
        )
        drawCircle(
            Brush.radialGradient(
                0f to bottom,
                0.42f to bottom.copy(alpha = bottom.alpha * 0.35f),
                1f to Color.Transparent,
                center = bottomCenter,
                radius = radius
            ),
            radius,
            bottomCenter
        )
    }
}

@Composable
private fun OnlineTabSection(
    onlineTracks: List<OnlineTrack>,
    isSearchingOnline: Boolean,
    resolvingOnlineTrackId: String?,
    onlineErrorMessage: String?,
    playbackState: PlaybackUiState,
    listState: LazyListState,
    backdrop: LayerBackdrop?,
    useBlur: Boolean,
    dismissKeyboard: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onTrackClick: (TrackRowUi) -> Unit,
    onOnlineTrackClick: (OnlineTrack) -> Unit,
    onSubViewChange: (Boolean) -> Unit,
    radioStations: List<RadioStation>,
    isLoadingRadio: Boolean,
    radioError: String?,
    isLiveStream: Boolean,
    onLoadRadio: (Boolean) -> Unit,
    onPlayRadio: (RadioStation) -> Unit,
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
    CompositionLocalProvider(LocalBackdrop provides if (useBlur) backdrop else null) {
        Box(Modifier.fillMaxSize()) {
        OnlineTabContent(
            tracks = onlineTracks,
            isSearching = isSearchingOnline,
            resolvingTrackId = resolvingOnlineTrackId,
            errorMessage = onlineErrorMessage,
            activeMediaId = playbackState.currentMediaId
                ?: playbackState.currentTrackId?.let { "yt:$it" },
            contentPadding = PaddingValues(
                top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 72.dp,
                bottom = 192.dp
            ),
            listState = listState,
            onTrackClick = { track -> dismissKeyboard(); onOnlineTrackClick(track) },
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
            onDeleteDownload = onDeleteDownload,
            onMoodQuery = { moodQuery ->
                dismissKeyboard()
                onQueryChange(moodQuery)
                onSubmit()
            },
            onPlayRecent = { recent ->
                dismissKeyboard()
                val onlineId = recent.onlineTrackId
                val onlineUrl = recent.onlineUrl
                if (onlineId != null && onlineUrl != null) {
                    onOnlineTrackClick(
                        OnlineTrack(
                            id = onlineId,
                            url = onlineUrl,
                            title = recent.title,
                            artist = recent.artist,
                            durationMs = recent.durationMs,
                            thumbnailUrl = recent.artworkUri
                        )
                    )
                } else {
                    recent.localTrackId?.let { id ->
                        onTrackClick(
                            TrackRowUi(
                                id = id,
                                title = recent.title,
                                artist = recent.artist,
                                durationMs = recent.durationMs,
                                contentUri = recent.artworkUri.orEmpty()
                            )
                        )
                    }
                }
            }
        )
        }
    }
}

private data class RadioUiState(
    val stations: List<RadioStation>,
    val isLoading: Boolean,
    val error: String?,
    val isLiveStream: Boolean,
    val onLoad: (Boolean) -> Unit,
    val onPlay: (RadioStation) -> Unit,
)

@Composable
private fun rememberRadioUiState(): RadioUiState {
    val context = LocalContext.current
    val activity = remember(context) { context.findHostActivity() }
    val viewModel = remember(activity) { activity?.let { ViewModelProvider(it)[MusicViewModel::class.java] } }
    val fallbackStations = remember { MutableStateFlow(emptyList<RadioStation>()) }
    val fallbackLoading = remember { MutableStateFlow(false) }
    val fallbackError = remember { MutableStateFlow<String?>(null) }
    val fallbackLive = remember { MutableStateFlow(false) }
    val stations by (viewModel?.radioStations ?: fallbackStations).collectAsState()
    val isLoading by (viewModel?.isLoadingRadio ?: fallbackLoading).collectAsState()
    val error by (viewModel?.radioError ?: fallbackError).collectAsState()
    val isLive by (viewModel?.isLiveStream ?: fallbackLive).collectAsState()
    return RadioUiState(
        stations = stations,
        isLoading = isLoading,
        error = error,
        isLiveStream = isLive,
        onLoad = { force -> viewModel?.loadRadioStations(force) },
        onPlay = { station -> viewModel?.playRadioStation(station) }
    )
}

@Composable
private fun rememberOnlineSearchClearer(): () -> Unit {
    val context = LocalContext.current
    val activity = remember(context) { context.findHostActivity() }
    val viewModel = remember(activity) { activity?.let { ViewModelProvider(it)[MusicViewModel::class.java] } }
    return remember(viewModel) { { viewModel?.clearOnlineSearch() } }
}

private tailrec fun Context.findHostActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

@Composable
private fun BoxScope.OnlineResultsHeader(
    queryLabel: String,
    backdrop: LayerBackdrop?,
    useBlur: Boolean,
    onBack: () -> Unit
) {
    val colors = LocalLiquidGlassColors.current
    val backInteraction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .align(Alignment.TopStart)
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .padding(end = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        IconButton(
            onClick = onBack,
            interactionSource = backInteraction,
            modifier = Modifier
                .size(40.dp)
                .pressScale(backInteraction)
                .frostedGlass(
                    backdrop = backdrop,
                    blurEnabled = useBlur,
                    cornerRadius = 20.dp,
                    variant = LiquidGlassVariant.Clear,
                    interactionSource = backInteraction
                )
                .specularRim(CircleShape)
        ) {
            Icon(LiquidGlassIcons.ArrowBack, "Back", tint = colors.textPrimary, modifier = Modifier.size(20.dp))
        }
        Text(
            text = queryLabel,
            color = colors.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun FavoritesTabSection(
    favoriteTracks: List<TrackRowUi>,
    currentTrackId: Long?,
    dismissKeyboard: () -> Unit,
    onBack: () -> Unit,
    onFavoriteTrackClick: (TrackRowUi, List<TrackRowUi>) -> Unit
) {
    FavoritesPlaylistView(
        favoriteTracks = favoriteTracks,
        currentTrackId = currentTrackId,
        onBack = onBack,
        onScrollStarted = dismissKeyboard,
        onPlayAll = {
            dismissKeyboard()
            favoriteTracks.firstOrNull()?.let { first ->
                onFavoriteTrackClick(first, favoriteTracks)
            }
        },
        onTrackClick = { track ->
            dismissKeyboard()
            onFavoriteTrackClick(track, favoriteTracks)
        }
    )
}

@Composable
private fun QueueTabSection(
    onlineQueue: List<OnlineTrack>,
    queueTracks: List<TrackRowUi>,
    playbackState: PlaybackUiState,
    currentTrackId: Long?,
    autoplayEnabled: Boolean,
    listState: LazyListState,
    dismissKeyboard: () -> Unit,
    onAutoplayEnabledChange: (Boolean) -> Unit,
    onOnlineQueueItemClick: (Int) -> Unit,
    onTrackClick: (TrackRowUi) -> Unit
) {
    val colors = LocalLiquidGlassColors.current
    val showOnlineQueue = onlineQueue.isNotEmpty()
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(
            top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 72.dp,
            bottom = 192.dp
        )
    ) {
        if (showOnlineQueue) {
            item(key = "queue-up-next-label") {
                UpNextHeaderRow(enabled = autoplayEnabled, onToggle = { enabled -> dismissKeyboard(); onAutoplayEnabledChange(enabled) })
            }
            itemsIndexed(
                onlineQueue,
                key = { index, track -> "oq_${index}_${track.id}" },
                contentType = { _, _ -> "online_queue_row" }
            ) { index, track ->
                val isActive = playbackState.currentMediaId == "yt:${track.id}"
                OnlineQueueTrackRow(
                    track = track,
                    active = isActive,
                    onClick = {
                        dismissKeyboard()
                        onOnlineQueueItemClick(index)
                    }
                )
            }
        } else if (queueTracks.isEmpty()) {
            item(key = "queue-up-next-local") { UpNextHeaderRow(enabled = autoplayEnabled, onToggle = { enabled -> dismissKeyboard(); onAutoplayEnabledChange(enabled) }) }
            item(key = "queue-empty") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 80.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Nothing in the queue", color = colors.textSecondary)
                }
            }
        } else {
            item(key = "queue-up-next-local") { UpNextHeaderRow(enabled = autoplayEnabled, onToggle = { enabled -> dismissKeyboard(); onAutoplayEnabledChange(enabled) }) }
            items(
                queueTracks,
                key = { it.id },
                contentType = { "track_row" }
            ) { track ->
                TrackListRow(
                    track = track,
                    active = currentTrackId == track.id,
                    onClick = {
                        dismissKeyboard()
                        onTrackClick(track)
                    }
                )
            }
        }
    }
}

@Composable
private fun LibraryTabSection(
    tracks: List<TrackRowUi>,
    currentTrackId: Long?,
    listState: LazyListState,
    dismissKeyboard: () -> Unit,
    onTrackClick: (TrackRowUi) -> Unit,
    playlistCount: Int = 0,
    downloadedCount: Int = 0,
    onOpenPlaylists: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onAddToPlaylist: ((TrackRowUi) -> Unit)? = null
) {
    val colors = LocalLiquidGlassColors.current
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(
            top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 72.dp,
            bottom = 192.dp
        )
    ) {
        item(key = "library-collections-bento") {
            CollectionBentoGrid(
                playlistCount = playlistCount,
                offlineCount = downloadedCount,
                onPlaylistsClick = {
                    dismissKeyboard()
                    onOpenPlaylists()
                },
                onDownloadsClick = {
                    dismissKeyboard()
                    onOpenDownloads()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 6.dp)
            )
        }
        if (tracks.isNotEmpty()) {
            item(key = "library-tracks-label") {
                Text(
                    text = "Local Songs",
                    color = colors.textMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = 4.dp)
                )
            }
        }
        if (tracks.isEmpty()) {
            item(key = "library-empty") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 80.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Your library is empty", color = colors.textSecondary)
                }
            }
        } else {
            items(
                tracks,
                key = { it.id },
                contentType = { "track_row" }
            ) { track ->
                TrackListRow(
                    track = track,
                    active = currentTrackId == track.id,
                    onClick = {
                        dismissKeyboard()
                        onTrackClick(track)
                    },
                    onAddToPlaylist = onAddToPlaylist
                )
            }
        }
    }
}

@Composable
private fun BoxScope.TopFadeOverlay() {
    val colors = LocalLiquidGlassColors.current
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val solidHeight = topInset + 60.dp
    val totalHeight = solidHeight + 28.dp
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to colors.background,
                    (solidHeight / totalHeight) to colors.background,
                    1f to Color.Transparent
                )
            )
            .height(totalHeight)
    )
}

@Composable
private fun BoxScope.BottomFadeOverlay() {
    val colors = LocalLiquidGlassColors.current
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.28f to colors.background.copy(alpha = .55f),
                    0.62f to colors.background.copy(alpha = 1f),
                    1f to colors.background.copy(alpha = 1f)
                )
            )
            .height(280.dp)
    )
}

@Composable
private fun rememberVibeLines(): List<String> {
    val context = LocalContext.current
    val activity = remember(context) { context.findHostActivity() }
    val viewModel = remember(activity) { activity?.let { ViewModelProvider(it)[MusicViewModel::class.java] } }
    val fallback = remember { MutableStateFlow(emptyList<String>()) }
    return (viewModel?.vibeLines ?: fallback).collectAsState().value
}

@Composable
private fun BoxScope.TopSettingsBar(
    backdrop: LayerBackdrop?,
    useBlur: Boolean,
    vibeLines: List<String>,
    screenTitle: String?,
    screenSubtitle: String? = null,
    showFavorites: Boolean,
    onFavorites: () -> Unit,
    onSettings: () -> Unit
) {
    val colors = LocalLiquidGlassColors.current
    val settingsInteraction = remember { MutableInteractionSource() }
    val favoritesInteraction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
    ) {
        if (screenTitle != null) {
            if (screenSubtitle != null) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = screenTitle,
                        color = colors.textPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = screenSubtitle,
                        color = colors.textSecondary.copy(alpha = 0.68f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                PixelVibeHeader(
                    screenTitle = screenTitle,
                    vibeLines = vibeLines,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        if (showFavorites) {
            IconButton(
                onClick = onFavorites,
                interactionSource = favoritesInteraction,
                modifier = Modifier
                    .size(40.dp)
                    .pressScale(favoritesInteraction)
                    .frostedGlass(
                        backdrop = backdrop,
                        blurEnabled = useBlur,
                        cornerRadius = 20.dp,
                        variant = LiquidGlassVariant.Clear,
                        interactionSource = favoritesInteraction
                    )
                    .border(0.5.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                    .specularRim(CircleShape)
            ) {
                Icon(
                    imageVector = LiquidGlassIcons.HeartFilled,
                    contentDescription = "Favorites",
                    tint = Color(0xFFFF375F),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        IconButton(
            onClick = onSettings,
            interactionSource = settingsInteraction,
            modifier = Modifier
                .size(40.dp)
                .pressScale(settingsInteraction)
                .frostedGlass(
                    backdrop = backdrop,
                    blurEnabled = useBlur,
                    cornerRadius = 20.dp,
                    variant = LiquidGlassVariant.Clear,
                    interactionSource = settingsInteraction
                )
                .specularRim(CircleShape)
        ) {
            Icon(LiquidGlassIcons.Settings, "Settings", tint = colors.textPrimary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun BottomNavPill(
    tab: HomeTab,
    backdrop: LayerBackdrop?,
    useBlur: Boolean,
    onTabSelected: (HomeTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLiquidGlassColors.current
    val pillShape = remember { RoundedCornerShape(28.dp) }
    val activePillBg = if (colors.isLight) Color.White else Color.White.copy(alpha = .22f)
    val activePillBorder = if (colors.isLight) Color(0x1A000000) else Color.White.copy(alpha = 0.12f)
    val activeTabText = if (colors.isLight) Color(0xFF111114) else colors.pillActiveText
    val inactiveTabText = if (colors.isLight) Color(0xFF5A5A62) else colors.pillInactiveText
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .clearLiquidGlass(
                backdrop = backdrop,
                useBlur = useBlur,
                shape = pillShape
            )
            .padding(5.dp)
    ) {
        val tabWidth = maxWidth / HomeTab.entries.size
        val puckOffset by animateDpAsState(
            targetValue = tabWidth * HomeTab.entries.indexOf(tab),
            animationSpec = spring(
                dampingRatio = 0.68f,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "tab-puck"
        )
        Box(
            Modifier
                .offset(x = puckOffset)
                .size(width = tabWidth, height = 46.dp)
                .clip(pillShape)
                .background(activePillBg)
                .border(0.5.dp, activePillBorder, pillShape)
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            HomeTab.entries.forEach { item ->
                val selected = tab == item
                Box(
                    Modifier
                        .size(width = tabWidth, height = 46.dp)
                        .clip(pillShape)
                        .clickable { onTabSelected(item) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = item.name,
                        color = if (selected) activeTabText else inactiveTabText,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusBanner(statusMessage: String?) {
    val colors = LocalLiquidGlassColors.current
    var visibleStatusMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(statusMessage) {
        visibleStatusMessage = statusMessage
        val message = statusMessage ?: return@LaunchedEffect
        kotlinx.coroutines.delay(4_000L)
        if (visibleStatusMessage == message) visibleStatusMessage = null
    }
    visibleStatusMessage?.let { message ->
        Text(
            text = message,
            modifier = Modifier
                .fillMaxWidth()
                .frostedGlass(cornerRadius = 16.dp, variant = LiquidGlassVariant.Smoked)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            color = colors.textPrimary,
            fontSize = 13.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun BoxScope.BottomDockColumn(
    playbackState: PlaybackUiState,
    statusMessage: String?,
    activeTrack: TrackRowUi?,
    backdrop: LayerBackdrop?,
    useBlur: Boolean,
    tab: HomeTab,
    onTabSelected: (HomeTab) -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    voiceState: VoiceUiState,
    isRouting: Boolean,
    onSubmit: () -> Unit,
    onToggleVoice: () -> Unit,
    dismissKeyboard: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onRestoreLibrary: () -> Unit,
    onExpandPlayer: () -> Unit,
    newYear2027Active: Boolean = false,
    frostAlpha: Float = 0f
) {
    val bottomDockInsets = WindowInsets.ime.union(WindowInsets.navigationBars)
    val dockPillShape = remember { RoundedCornerShape(28.dp) }
    var isAiExpanded by remember { mutableStateOf(false) }
    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .windowInsetsPadding(bottomDockInsets)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
            StatusBanner(statusMessage)
        }
        if (playbackState.currentTrackId != null || playbackState.currentMediaId != null || playbackState.title.isNotBlank()) {
            Box(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                if (newYear2027Active && frostAlpha > 0.005f) {
                    Box(
                        Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(0.dp)
                    ) {
                        NewYear2027FireworksBackdrop(
                            active = frostAlpha > 0.005f,
                            alpha = frostAlpha,
                            modifier = Modifier
                                .fillMaxWidth()
                                .requiredHeight(140.dp)
                                .offset(y = (-116).dp)
                        )
                    }
                    NewYear2027WelcomeLabel(
                        alpha = frostAlpha,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(y = (-22).dp)
                            .padding(end = 10.dp)
                    )
                }
                Box(Modifier.fillMaxWidth().newYear2027FrostRim(frostAlpha, dockPillShape)) {
                    NowPlayingBar(
                        playbackState, onPrevious, onPlayPause, onNext, onRestoreLibrary,
                        onClick = onExpandPlayer,
                        contentUri = activeTrack?.contentUri,
                        backdrop = backdrop,
                        blurEnabled = useBlur
                    )
                }
            }
        }
        Box(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
            val hasMiniPlayer = playbackState.currentTrackId != null || playbackState.currentMediaId != null || playbackState.title.isNotBlank()
            if (newYear2027Active && !hasMiniPlayer && frostAlpha > 0.005f) {
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(0.dp)
                ) {
                    NewYear2027FireworksBackdrop(
                        active = frostAlpha > 0.005f,
                        alpha = frostAlpha,
                        modifier = Modifier
                            .fillMaxWidth()
                            .requiredHeight(112.dp)
                            .offset(y = (-96).dp)
                    )
                }
                NewYear2027WelcomeLabel(
                    alpha = frostAlpha,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(y = (-22).dp)
                        .padding(end = 10.dp)
                )
            }
            if (!isAiExpanded) {
                BottomNavPill(
                    tab = tab,
                    backdrop = backdrop,
                    useBlur = useBlur,
                    onTabSelected = onTabSelected,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(end = 66.dp)
                        .newYear2027FrostRim(frostAlpha, dockPillShape)
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .then(
                        if (isAiExpanded) Modifier.fillMaxWidth()
                        else Modifier.size(56.dp)
                    )
                    .newYear2027FrostRim(frostAlpha, if (isAiExpanded) dockPillShape else CircleShape)
            ) {
                MorphingAiSearchButton(
                    query = query,
                    onQueryChange = onQueryChange,
                    voiceState = voiceState,
                    isRouting = isRouting,
                    onSubmit = onSubmit,
                    onToggleVoice = onToggleVoice,
                    dismissKeyboard = dismissKeyboard,
                    backdrop = backdrop,
                    useBlur = useBlur,
                    modifier = Modifier.fillMaxWidth(),
                    onExpandedChange = { isAiExpanded = it }
                )
            }
        }
    }
}

@Composable
private fun ExpandedPlayerSection(
    visible: Boolean,
    playbackState: PlaybackUiState,
    activeTrack: TrackRowUi?,
    favoriteTrackIds: Set<Long>,
    onToggleFavorite: (Long?) -> Unit,
    onSeekTo: (Long) -> Unit,
    favoriteTrackKeys: Set<String> = emptySet(),
    onlineFavoriteKey: String? = null,
    onToggleFavoriteOnline: () -> Unit = {},
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    onToggleShuffle: () -> Unit,
    queueTracks: List<TrackRowUi>,
    onSelectQueueTrack: (TrackRowUi) -> Unit,
    sleepTimerRemainingMs: Long?,
    onSetSleepTimer: (Int?) -> Unit,
    isLiveStream: Boolean,
    isOnlineTrack: Boolean = false,
    isDownloaded: Boolean = false,
    downloadProgress: Float? = null,
    onAddToPlaylist: () -> Unit = {},
    onDownload: () -> Unit = {},
    onDeleteDownload: () -> Unit = {},
    onDismiss: () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(
            animationSpec = tween(durationMillis = 320),
            initialOffsetY = { it / 3 }
        ) + fadeIn(animationSpec = tween(durationMillis = 240)),
        exit = slideOutVertically(
            animationSpec = tween(durationMillis = 260),
            targetOffsetY = { it / 3 }
        ) + fadeOut(animationSpec = tween(durationMillis = 200))
    ) {
        val currentTrackId = playbackState.currentTrackId
        ExpandedPlayerOverlay(
            state = playbackState,
            contentUri = activeTrack?.contentUri,
            isFavorite = if (isOnlineTrack) {
                onlineFavoriteKey != null && favoriteTrackKeys.contains(onlineFavoriteKey)
            } else {
                currentTrackId != null && favoriteTrackIds.contains(currentTrackId)
            },
            onToggleFavorite = {
                if (isOnlineTrack) onToggleFavoriteOnline() else onToggleFavorite(currentTrackId)
            },
            onSeekTo = onSeekTo,
            onPrevious = onPrevious,
            onPlayPause = onPlayPause,
            onNext = onNext,
            onCycleRepeatMode = onCycleRepeatMode,
            onToggleShuffle = onToggleShuffle,
            queueTracks = queueTracks,
            onSelectQueueTrack = onSelectQueueTrack,
            sleepTimerRemainingMs = sleepTimerRemainingMs,
            onSetSleepTimer = onSetSleepTimer,
            isLiveStream = isLiveStream,
            isOnlineTrack = isOnlineTrack,
            isDownloaded = isDownloaded,
            downloadProgress = downloadProgress,
            onAddToPlaylist = onAddToPlaylist,
            onDownload = onDownload,
            onDeleteDownload = onDeleteDownload,
            onDismiss = onDismiss
        )
    }
}

private val AmbientOrbSilver = Color(0xFF27272A).copy(alpha = 0.85f)
private val AmbientOrbSlate = Color(0xFF1E293B).copy(alpha = 0.85f)
private val AmbientOrbPastelTop = Color(0xFFC7D7FF)
private val AmbientOrbPastelBottom = Color(0xFFFFD5C7)
private const val AmbientOrbActiveTopAlpha = 0.16f
private const val AmbientOrbActiveBottomAlpha = 0.12f
private fun Color.pastelOrbTint(): Color = Color(
    red = red + (1f - red) * 0.35f,
    green = green + (1f - green) * 0.35f,
    blue = blue + (1f - blue) * 0.35f,
    alpha = 1f
)
private val FavoritesCoral = Color(0xFFFF4D67)
private val TrackActiveBackground = Color.White.copy(alpha = .075f)
private val TrackInactiveTitle = Color.White.copy(alpha = .92f)
private val TrackActiveIndicator = Color.White.copy(alpha = .85f)
private val TrackDivider = Color.White.copy(alpha = .08f)

private val AutoplayInfinityIcon: androidx.compose.ui.graphics.vector.ImageVector by lazy {
    androidx.compose.ui.graphics.vector.ImageVector.Builder("AutoplayInfinity", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            pathData = androidx.compose.ui.graphics.vector.PathParser().parsePathString("M18.6 6.6a3.6 3.6 0 1 1 0 10.8c-3.6 0-6.6-5.4-6.6-5.4s-3 5.4-6.6 5.4A3.6 3.6 0 1 1 5.4 6.6c3.6 0 6.6 5.4 6.6 5.4s3-5.4 6.6-5.4z").toNodes(),
            fill = null,
            stroke = androidx.compose.ui.graphics.SolidColor(Color.White),
            strokeLineWidth = 1.9f,
            strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round,
            strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round
        ).build()
}

@Composable
private fun UpNextHeaderRow(enabled: Boolean, onToggle: (Boolean) -> Unit) {
    val colors = LocalLiquidGlassColors.current
    val fill by androidx.compose.animation.animateColorAsState(
        if (colors.isLight) {
            if (enabled) colors.pillActiveBg else colors.surfaceGlass
        } else {
            if (enabled) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.04f)
        },
        label = "autoplay-fill"
    )
    val rim by androidx.compose.animation.animateColorAsState(
        if (colors.isLight) colors.rimColor else if (enabled) Color.White.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.10f),
        label = "autoplay-rim"
    )
    val content by androidx.compose.animation.animateColorAsState(
        if (colors.isLight) {
            if (enabled) colors.pillActiveText else colors.textMuted
        } else {
            if (enabled) Color.White else Color.White.copy(alpha = 0.45f)
        },
        label = "autoplay-content"
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 22.dp).height(40.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = "Up Next", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Row(
            Modifier.clip(CircleShape).background(fill, CircleShape).border(0.7.dp, rim, CircleShape).toggleable(value = enabled, role = Role.Switch, onValueChange = onToggle).height(30.dp).padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(AutoplayInfinityIcon, contentDescription = null, tint = content, modifier = Modifier.size(14.dp))
            Text(text = "Autoplay", color = content, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

@Composable
private fun OnlineQueueTrackRow(
    track: OnlineTrack,
    active: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalLiquidGlassColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(
                if (active) {
                    if (colors.isLight) colors.pillActiveBg.copy(alpha = 0.06f) else TrackActiveBackground
                } else Color.Transparent
            )
            .padding(horizontal = 22.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AlbumArtTile(
            contentUri = track.thumbnailUrl,
            size = 48.dp,
            cornerRadius = 10.dp
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = OnlineQueryParser.cleanDisplayTitle(track.title, track.artist),
                color = if (colors.isLight || active) colors.textPrimary else TrackInactiveTitle,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist,
                color = colors.textSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = formatQueueDuration(track.durationMs),
            color = colors.textMuted,
            fontSize = 12.sp,
            maxLines = 1
        )
        if (active) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (colors.isLight) colors.pillActiveBg else TrackActiveIndicator)
            )
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 82.dp)
            .height(.5.dp)
            .background(if (colors.isLight) colors.rimColor else TrackDivider)
    )
}

private fun formatQueueDuration(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0L) / 1000L).toInt()
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

@Composable
private fun TrackListRow(
    track: TrackRowUi,
    active: Boolean,
    onClick: () -> Unit,
    onAddToPlaylist: ((TrackRowUi) -> Unit)? = null
) {
    val colors = LocalLiquidGlassColors.current
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(
                if (active) {
                    if (colors.isLight) colors.pillActiveBg.copy(alpha = 0.06f) else TrackActiveBackground
                } else Color.Transparent
            )
            .padding(horizontal = 22.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AlbumArtTile(
            contentUri = track.contentUri,
            size = 48.dp,
            cornerRadius = 10.dp
        )
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                color = if (colors.isLight || active) colors.textPrimary else TrackInactiveTitle,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                track.artist,
                color = colors.textSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (active) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (colors.isLight) colors.pillActiveBg else TrackActiveIndicator)
            )
        }
        if (onAddToPlaylist != null) {
            Box {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { menuOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = "⋯", color = colors.textSecondary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    shape = RoundedCornerShape(14.dp),
                    containerColor = Color(0xFF17171F)
                ) {
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.PlaylistAdd,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        text = { Text("Add to Playlist", color = Color.White, fontSize = 14.sp) },
                        onClick = {
                            menuOpen = false
                            onAddToPlaylist(track)
                        }
                    )
                }
            }
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 82.dp)
            .height(.5.dp)
            .background(if (colors.isLight) colors.rimColor else TrackDivider)
    )
}

@Composable
private fun FavoritesPlaylistView(
    favoriteTracks: List<TrackRowUi>,
    currentTrackId: Long?,
    onBack: () -> Unit,
    onScrollStarted: () -> Unit,
    onPlayAll: () -> Unit,
    onTrackClick: (TrackRowUi) -> Unit
) {
    val colors = LocalLiquidGlassColors.current
    val listState = rememberLazyListState()
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) onScrollStarted()
    }
    val countLabel = if (favoriteTracks.size == 1) "1 song" else "${favoriteTracks.size} songs"
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(
            top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 72.dp,
            bottom = 192.dp
        )
    ) {
        item(key = "favorites-header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularGlassIconButton(
                    icon = LiquidGlassIcons.ArrowBack,
                    contentDescription = "Back to Library",
                    onClick = onBack,
                    size = 38.dp,
                    iconSize = 18.dp,
                    adaptive = true
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Favorites",
                        color = colors.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = countLabel,
                        color = colors.textSecondary,
                        fontSize = 13.sp
                    )
                }
                if (favoriteTracks.isNotEmpty()) {
                    val playAllBg = if (colors.isLight) colors.pillActiveBg else Color.White
                    val playAllContent = if (colors.isLight) colors.pillActiveText else Color.Black
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(playAllBg)
                            .clickable(onClick = onPlayAll)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = LiquidGlassIcons.Play,
                            contentDescription = null,
                            tint = playAllContent,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Play All",
                            color = playAllContent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
        if (favoriteTracks.isEmpty()) {
            item(key = "favorites-empty") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 88.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = LiquidGlassIcons.HeartOutline,
                        contentDescription = null,
                        tint = FavoritesCoral.copy(alpha = 0.72f),
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = "No favorites yet",
                        color = colors.textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Tap the heart in Now Playing to save songs here",
                        color = colors.textSecondary,
                        fontSize = 13.sp
                    )
                }
            }
        } else {
            items(
                favoriteTracks,
                key = { it.id },
                contentType = { "track_row" }
            ) { track ->
                TrackListRow(
                    track = track,
                    active = currentTrackId == track.id,
                    onClick = { onTrackClick(track) }
                )
            }
        }
    }
}
