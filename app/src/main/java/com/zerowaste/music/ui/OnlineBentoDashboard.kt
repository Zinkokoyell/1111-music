package com.zerowaste.music.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.zerowaste.music.core.db.MusicDatabase
import com.zerowaste.music.data.charts.AppleMusicChartsClient
import com.zerowaste.music.data.charts.ChartTrack
import com.zerowaste.music.data.charts.Storefront
import com.zerowaste.music.data.online.OfflineTrackDownloader
import com.zerowaste.music.data.online.OnlineMusicRepository
import com.zerowaste.music.data.online.OnlineTrack
import com.zerowaste.music.data.radio.RadioStation
import com.zerowaste.music.data.stats.ListeningHistorySnapshot
import com.zerowaste.music.data.stats.ListeningHistoryStore
import com.zerowaste.music.data.stats.ListeningStatsSnapshot
import com.zerowaste.music.data.stats.RecentPlay
import com.zerowaste.music.ui.components.CollectionBentoGrid
import com.zerowaste.music.ui.components.OnlineTrackActions
import com.zerowaste.music.ui.components.RadioModeCard
import com.zerowaste.music.ui.components.RadioModeSheet
import com.zerowaste.music.ui.components.onlineTrackKey
import com.zerowaste.music.ui.components.onlineVideoId
import com.zerowaste.music.offlineFileUri
import com.zerowaste.music.ui.theme.LocalLiquidGlassColors
import com.zerowaste.music.ui.theme.specularRim
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

val LocalListeningStats = staticCompositionLocalOf<StateFlow<ListeningStatsSnapshot>?> { null }
val LocalNowPlayingArtwork = staticCompositionLocalOf<NowPlayingArtworkInfo?> { null }
val LocalBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

data class NowPlayingArtworkInfo(
    val trackKey: String?,
    val artworkUri: String?,
    val title: String? = null,
    val artist: String? = null,
)

private val GlassShape = RoundedCornerShape(20.dp)
private val BentoCardShape = RoundedCornerShape(18.dp)
private val PillShape = RoundedCornerShape(20.dp)
private val GlassFill = Color.White.copy(alpha = 0.05f)
private val BentoGlassFill = Color.White.copy(alpha = 0.05f)
private val IdleAccentColor = Color(0xFFE5E7EB)
private val HairlineColor = Color.White.copy(alpha = 0.07f)
private val TabularNumerals = TextStyle(fontFeatureSettings = "tnum")
private val ScrimInk = Color(0xFF07070B)
private val LightInk = Color(0xFF111114)
private const val BentoArtworkPx = AlbumArtLoader.HERO_SIZE_PX

@Composable
fun OnlineBentoDashboard(
    stats: ListeningStatsSnapshot,
    resolvingTrackId: String?,
    errorMessage: String?,
    contentPadding: PaddingValues,
    listState: LazyListState,
    onPlayTrack: (OnlineTrack) -> Unit,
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
    onDeleteDownload: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val historyFlow = remember(context) {
        ListeningHistoryStore.getInstance(context.applicationContext).historyFlow
    }
    val history by historyFlow.collectAsState()
    val client = remember(context) { AppleMusicChartsClient.getInstance(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val resolvedChartTracks = remember { mutableStateMapOf<String, OnlineTrack>() }
    val resolveChartTrack: (ChartTrack, (OnlineTrack) -> Unit) -> Unit = { chart, onResolved ->
        val key = chart.previewSearchQuery
        val cached = resolvedChartTracks[key]
        if (cached != null) {
            onResolved(cached)
        } else {
            scope.launch {
                val found = try {
                    OnlineMusicRepository.searchFirst(key)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (found != null) {
                    resolvedChartTracks[key] = found
                    onResolved(found)
                }
            }
        }
    }
    var selectedCategoryName by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedCategory = remember(selectedCategoryName) {
        selectedCategoryName?.let { name -> Storefront.entries.firstOrNull { it.name == name } }
    }
    var refreshNonce by remember { mutableStateOf(0) }
    var regionCharts by remember { mutableStateOf<Map<Storefront, List<ChartTrack>>>(emptyMap()) }
    var tracks by remember { mutableStateOf<List<ChartTrack>>(emptyList()) }
    var fetchedAtMs by remember { mutableStateOf<Long?>(null) }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var isLoading by remember { mutableStateOf(false) }
    var chartError by remember { mutableStateOf<String?>(null) }
    var resolvingQuery by remember { mutableStateOf<String?>(null) }
    var playError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (radioStations.isEmpty()) onLoadRadio(false)
    }
    LaunchedEffect(Unit) {
        coroutineScope {
            Storefront.entries.forEach { region ->
                launch {
                    client.fetchTopSongs(region).onSuccess { result ->
                        regionCharts = regionCharts + (region to result.tracks)
                    }
                }
            }
        }
    }
    LaunchedEffect(selectedCategory, refreshNonce) {
        val category = selectedCategory
        if (category == null) {
            isLoading = false
            return@LaunchedEffect
        }
        isLoading = true
        chartError = null
        client.fetchTopSongs(category, forceRefresh = refreshNonce > 0)
            .onSuccess {
                tracks = it.tracks
                regionCharts = regionCharts + (category to it.tracks)
                fetchedAtMs = it.fetchedAtMs
                nowMs = System.currentTimeMillis()
            }
            .onFailure { chartError = it.localizedMessage ?: "Unable to load trending charts." }
        isLoading = false
    }
    LaunchedEffect(resolvingTrackId) { if (resolvingTrackId == null) resolvingQuery = null }

    val nowPlaying = LocalNowPlayingArtwork.current
    val activeRadioId = remember(isLiveStream, radioStations, nowPlaying?.title) {
        if (isLiveStream) radioStations.firstOrNull { it.name.equals(nowPlaying?.title, ignoreCase = true) }?.id else null
    }
    val artworkUri = nowPlaying?.artworkUri?.takeIf { it.isNotBlank() }
    var targetAccentColor by remember { mutableStateOf(IdleAccentColor) }
    LaunchedEffect(nowPlaying?.trackKey, artworkUri) {
        if (artworkUri == null) {
            targetAccentColor = IdleAccentColor
            return@LaunchedEffect
        }
        val cachedColor = AlbumArtLoader.getCachedDominantColor(artworkUri)
        if (cachedColor != null) {
            targetAccentColor = liftAccentForDarkGlass(cachedColor)
            return@LaunchedEffect
        }
        val cachedBitmap = AlbumArtLoader.getCached(
            contentUri = artworkUri,
            targetSizePx = AlbumArtLoader.HERO_SIZE_PX,
            title = nowPlaying.title,
            artist = nowPlaying.artist
        ) ?: AlbumArtLoader.getCachedThumbnail(
            contentUri = artworkUri,
            targetSizePx = AlbumArtLoader.THUMB_SIZE_PX,
            title = nowPlaying.title,
            artist = nowPlaying.artist
        )
        val bitmap = cachedBitmap ?: if (AlbumArtLoader.isKnownMissing(artworkUri)) {
            null
        } else {
            AlbumArtLoader.loadThumbnail(
                context = context,
                contentUri = artworkUri,
                targetSizePx = AlbumArtLoader.THUMB_SIZE_PX,
                title = nowPlaying.title,
                artist = nowPlaying.artist
            )
        }
        val extracted = AlbumArtLoader.extractDominantColor(artworkUri, bitmap, IdleAccentColor)
        targetAccentColor = if (extracted == IdleAccentColor) IdleAccentColor else liftAccentForDarkGlass(extracted)
    }
    val accentColor by animateColorAsState(
        targetValue = targetAccentColor,
        animationSpec = tween(durationMillis = 500),
        label = "bento-accent-color"
    )
    val message = playError ?: errorMessage
    val layoutDirection = LocalLayoutDirection.current
    val topPadding = contentPadding.calculateTopPadding()
    val listContentPadding = PaddingValues(
        start = contentPadding.calculateStartPadding(layoutDirection),
        end = contentPadding.calculateEndPadding(layoutDirection),
        bottom = contentPadding.calculateBottomPadding()
    )
    val updatedLabel = formatUpdatedCaption(fetchedAtMs, nowMs)

    val selectCategory: (Storefront) -> Unit = { category ->
        selectedCategoryName = category.name
        refreshNonce = 0
        tracks = emptyList()
        fetchedAtMs = null
        chartError = null
        isLoading = true
        playError = null
    }
    val closeCategory: () -> Unit = { selectedCategoryName = null }

    BackHandler(enabled = selectedCategory != null) { closeCategory() }
    LaunchedEffect(selectedCategory != null) { onSubViewChange(selectedCategory != null) }
    DisposableEffect(Unit) { onDispose { onSubViewChange(false) } }

    AnimatedContent(
        targetState = selectedCategory,
        transitionSpec = {
            val forward = targetState != null
            (fadeIn(tween(180)) + slideInHorizontally(tween(220)) { width -> if (forward) width / 6 else -width / 6 }) togetherWith
                (fadeOut(tween(140)) + slideOutHorizontally(tween(180)) { width -> if (forward) -width / 6 else width / 6 })
        },
        label = "bento_category_navigation",
        modifier = Modifier.fillMaxSize()
    ) { category ->
        if (category == null) {
            OverviewScreen(
                stats = stats,
                accentColor = accentColor,
                message = message,
                topPadding = topPadding,
                contentPadding = listContentPadding,
                listState = listState,
                regionCharts = regionCharts,
                history = history,
                onSelectCategory = selectCategory,
                onPlayRecent = onPlayRecent,
                onMoodQuery = onMoodQuery,
                radioStations = radioStations,
                isLoadingRadio = isLoadingRadio,
                radioError = radioError,
                activeRadioId = activeRadioId,
                onRefreshRadio = { if (!isLoadingRadio) onLoadRadio(true) },
                onPlayRadio = onPlayRadio,
                playlistCount = playlistCount,
                onOpenPlaylists = onOpenPlaylists,
                onOpenDownloads = onOpenDownloads,
                downloadedCount = downloadedVideoIds.size,
                activeDownloadProgress = downloadProgress
            )
        } else {
            CategoryDetailScreen(
                category = category,
                tracks = tracks,
                isLoading = isLoading,
                chartError = chartError,
                message = message,
                updatedLabel = updatedLabel,
                resolvingTrackId = resolvingTrackId,
                resolvingQuery = resolvingQuery,
                topPadding = topPadding,
                contentPadding = listContentPadding,
                onBack = closeCategory,
                onRefresh = { if (!isLoading) refreshNonce++ },
                resolvedChartTracks = resolvedChartTracks,
                favoriteTrackKeys = favoriteTrackKeys,
                downloadedVideoIds = downloadedVideoIds,
                downloadProgress = downloadProgress,
                onToggleFavoriteChart = { chart -> resolveChartTrack(chart) { onToggleFavoriteOnline(it) } },
                onAddToPlaylistChart = { chart -> resolveChartTrack(chart) { onAddToPlaylistOnline(it) } },
                onDownloadChart = { chart -> resolveChartTrack(chart) { onDownloadOnline(it) } },
                onDeleteDownloadChart = { chart -> resolvedChartTracks[chart.previewSearchQuery]?.let { onDeleteDownload(onlineVideoId(it)) } },
                onTrackClick = { track ->
                    if (resolvingQuery == null && resolvingTrackId == null) {
                        resolvingQuery = track.previewSearchQuery
                        playError = null
                        scope.launch {
                            try {
                                val results = OnlineMusicRepository.search(track.previewSearchQuery)
                                val best = results.firstOrNull()
                                    ?: throw IllegalStateException("No playable match found.")
                                onPlayTrack(
                                    OnlineTrack(
                                        id = best.id,
                                        url = best.url,
                                        title = track.title,
                                        artist = track.artist,
                                        durationMs = best.durationMs,
                                        thumbnailUrl = AppleMusicChartsClient.playbackArtworkUrl(track.artworkUrl)
                                    )
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                playError = e.localizedMessage ?: "Unable to play this track."
                                resolvingQuery = null
                            }
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun OverviewScreen(
    stats: ListeningStatsSnapshot,
    accentColor: Color,
    message: String?,
    topPadding: Dp,
    contentPadding: PaddingValues,
    listState: LazyListState,
    regionCharts: Map<Storefront, List<ChartTrack>>,
    history: ListeningHistorySnapshot,
    onSelectCategory: (Storefront) -> Unit,
    onPlayRecent: (RecentPlay) -> Unit,
    onMoodQuery: (String) -> Unit,
    radioStations: List<RadioStation>,
    isLoadingRadio: Boolean,
    radioError: String?,
    activeRadioId: String?,
    onRefreshRadio: () -> Unit,
    onPlayRadio: (RadioStation) -> Unit,
    playlistCount: Int = 0,
    onOpenPlaylists: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    downloadedCount: Int = 0,
    activeDownloadProgress: Map<String, Float> = emptyMap(),
) {
    val colors = LocalLiquidGlassColors.current
    var showRadioSheet by rememberSaveable { mutableStateOf(false) }
    val featured = Storefront.entries.first()
    val gridRegions = remember(regionCharts) {
        Storefront.entries.drop(1).filter { region ->
            region != Storefront.GLOBAL_VIRAL || !regionCharts[region].isNullOrEmpty()
        }
    }
    val gridRows = gridRegions.chunked(2)
    val recentPlays = remember(stats.recentPlays, history.recent) {
        (stats.recentPlays + history.recent)
            .filter { it.title.isNotBlank() }
            .distinctBy { it.trackKey }
            .sortedByDescending { it.playedAtMs }
            .take(10)
    }
    val context = LocalContext.current
    val trackRows by remember(context) {
        MusicDatabase.getInstance(context.applicationContext).trackDao().observeTrackRows()
    }.collectAsState(initial = emptyList())
    val offlineCoverDir = remember(context) {
        File(context.applicationContext.filesDir, OfflineTrackDownloader.DIR_NAME)
    }
    val artIndex = remember(trackRows, offlineCoverDir) {
        LocalArtworkIndex(
            byId = trackRows.associate { it.id to it.contentUri },
            byTitleArtist = trackRows.associateBy({ artworkLookupKey(it.title, it.artist) }, { it.contentUri }),
            offlineCoverDir = offlineCoverDir
        )
    }
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .padding(top = topPadding)
            .clipToBounds()
            .bentoScrollFade(topFade = 22.dp, bottomFade = 140.dp),
        contentPadding = contentPadding
    ) {
        if (message != null) {
            item(key = "online_dashboard_error") {
                ErrorBanner(text = message)
            }
        }

        item(key = "bento_stats") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 6.dp)
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MusicTimeTile(
                    stats = stats,
                    accentColor = accentColor,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                )
                DailyStreakTile(
                    stats = stats,
                    accentColor = accentColor,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                )
            }
        }

        item(key = "bento_weekly_replay") {
            WeeklyReplayCard(
                history = history,
                artworkUri = remember(history, artIndex) { resolveReplayArtwork(history, artIndex) },
                accentColor = accentColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 10.dp)
            )
        }

        if (recentPlays.isNotEmpty()) {
            item(key = "bento_jump_back_in") {
                JumpBackInSection(
                    recent = recentPlays,
                    artIndex = artIndex,
                    onPlayRecent = onPlayRecent
                )
            }
        }

        item(key = "bento_moods") {
            MoodsSection(
                accentColor = accentColor,
                onMoodQuery = onMoodQuery
            )
        }

        item(key = "bento_myanmar_radio") {
            RadioModeCard(
                stations = radioStations,
                isLoading = isLoadingRadio,
                error = radioError,
                activeStation = radioStations.firstOrNull { it.id == activeRadioId },
                accentColor = accentColor,
                onClick = { showRadioSheet = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 14.dp)
            )
        }

        item(key = "bento_collections") {
            CollectionBentoGrid(
                playlistCount = playlistCount,
                offlineCount = downloadedCount,
                onPlaylistsClick = onOpenPlaylists,
                onDownloadsClick = onOpenDownloads,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 14.dp)
            )
        }

        item(key = "browse_header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 14.dp, bottom = 10.dp)
            ) {
                Text(
                    text = "Browse Charts",
                    color = colors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Top 25 by region",
                    color = colors.textMuted,
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }
        }

        item(key = "bento_featured_${featured.name}") {
            FeaturedCategoryCard(
                category = featured,
                topTrack = regionCharts.topTrack(featured),
                accentColor = categoryAccent(featured),
                onClick = { onSelectCategory(featured) }
            )
        }

        gridRows.forEachIndexed { rowIndex, rowItems ->
            item(key = "bento_grid_row_$rowIndex") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems.forEach { category ->
                        BentoCategoryCard(
                            category = category,
                            topTrack = regionCharts.topTrack(category),
                            accentColor = categoryAccent(category),
                            modifier = Modifier.weight(1f),
                            onClick = { onSelectCategory(category) }
                        )
                    }
                    if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }

        item(key = "bento_bottom_spacer") {
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showRadioSheet) {
        RadioModeSheet(
            stations = radioStations,
            isLoading = isLoadingRadio,
            error = radioError,
            activeStationId = activeRadioId,
            onRefresh = onRefreshRadio,
            onPlayStation = { station ->
                onPlayRadio(station)
                showRadioSheet = false
            },
            onDismiss = { showRadioSheet = false }
        )
    }
}

@Composable
private fun FeaturedCategoryCard(
    category: Storefront,
    topTrack: ChartTrack?,
    accentColor: Color,
    onClick: () -> Unit,
) {
    val artwork = rememberChartArtwork(
        contentUri = topTrack?.artworkUrl?.takeIf { it.isNotBlank() },
        title = topTrack?.title,
        artist = topTrack?.artist,
        targetSizePx = BentoArtworkPx
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(128.dp)
            .glassBleedCard(GlassShape)
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        HeroArtworkBackdrop(artwork = artwork, accentColor = accentColor)
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "FEATURED",
                    color = lerp(accentColor, Color.White, 0.18f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.3.sp,
                    maxLines = 1
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = storefrontLabel(category),
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = chartTrackLine(topTrack),
                    color = Color.White.copy(alpha = 0.84f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(12.dp))
            ChartArtworkThumbnail(
                track = topTrack,
                artwork = artwork,
                size = 64.dp,
                cornerRadius = 14.dp
            )
        }
    }
}

@Composable
private fun BentoCategoryCard(
    category: Storefront,
    topTrack: ChartTrack?,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val artwork = rememberChartArtwork(
        contentUri = topTrack?.artworkUrl?.takeIf { it.isNotBlank() },
        title = topTrack?.title,
        artist = topTrack?.artist,
        targetSizePx = BentoArtworkPx
    )
    Box(
        modifier = modifier
            .height(108.dp)
            .glassBleedCard(BentoCardShape)
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        ChartArtworkBackdrop(artwork = artwork, accentColor = accentColor)
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 11.dp)
        ) {
            Text(
                text = storefrontLabel(category),
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = chartTrackLine(topTrack),
                color = Color.White.copy(alpha = 0.84f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun Map<Storefront, List<ChartTrack>>.topTrack(storefront: Storefront): ChartTrack? {
    val tracks = this[storefront] ?: return null
    return tracks.firstOrNull { it.rank == 1 } ?: tracks.firstOrNull()
}

private fun chartTrackLine(track: ChartTrack?): String {
    val title = track?.title?.takeIf { it.isNotBlank() } ?: return "Daily Top 25"
    return "#1 \u00b7 $title"
}

@Composable
private fun rememberChartArtwork(
    contentUri: String?,
    title: String?,
    artist: String?,
    targetSizePx: Int = AlbumArtLoader.THUMB_SIZE_PX,
): ImageBitmap? {
    val context = LocalContext.current
    val bitmap by produceState(
        initialValue = AlbumArtLoader.getCachedThumbnail(contentUri, targetSizePx, title, artist),
        key1 = contentUri,
        key2 = targetSizePx,
        key3 = "$title|$artist"
    ) {
        if (contentUri.isNullOrBlank()) {
            value = null
            return@produceState
        }
        val cached = AlbumArtLoader.getCachedThumbnail(contentUri, targetSizePx, title, artist)
        if (cached != null) {
            value = cached
            return@produceState
        }
        if (AlbumArtLoader.isKnownMissing(contentUri, targetSizePx, title, artist)) {
            value = null
            return@produceState
        }
        value = AlbumArtLoader.loadArtwork(context, contentUri, targetSizePx, title, artist)
    }
    return bitmap
}

@Composable
private fun HeroArtworkBackdrop(
    artwork: ImageBitmap?,
    accentColor: Color,
) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .matchParentSize()
                .background(Brush.linearGradient(listOf(accentColor, Color(0xFF17171D))))
        )
        if (artwork != null) {
            Image(
                bitmap = artwork,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        scaleX = 1.2f
                        scaleY = 1.2f
                    }
                    .blur(16.dp, BlurredEdgeTreatment.Rectangle)
            )
        }
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        0f to ScrimInk.copy(alpha = 0.92f),
                        0.40f to ScrimInk.copy(alpha = 0.76f),
                        0.70f to ScrimInk.copy(alpha = 0.40f),
                        1f to ScrimInk.copy(alpha = 0.18f)
                    )
                )
        )
    }
}

@Composable
private fun ChartArtworkBackdrop(
    artwork: ImageBitmap?,
    accentColor: Color,
) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .matchParentSize()
                .background(Brush.linearGradient(listOf(accentColor, Color(0xFF15151B))))
        )
        if (artwork != null) {
            Image(
                bitmap = artwork,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
        }
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.36f to ScrimInk.copy(alpha = 0.12f),
                        0.68f to ScrimInk.copy(alpha = 0.62f),
                        1f to ScrimInk.copy(alpha = 0.93f)
                    )
                )
        )
    }
}

@Composable
private fun ChartArtworkThumbnail(
    track: ChartTrack?,
    artwork: ImageBitmap?,
    size: Dp,
    cornerRadius: Dp,
) {
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(Color(0xFF141419))
            .border(1.dp, Color.White.copy(alpha = 0.30f), shape),
        contentAlignment = Alignment.Center
    ) {
        if (artwork != null) {
            Image(
                bitmap = artwork,
                contentDescription = track?.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = "25",
                color = Color.White.copy(alpha = 0.92f),
                fontSize = if (size >= 64.dp) 20.sp else 16.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CategoryDetailScreen(
    category: Storefront,
    tracks: List<ChartTrack>,
    isLoading: Boolean,
    chartError: String?,
    message: String?,
    updatedLabel: String,
    resolvingTrackId: String?,
    resolvingQuery: String?,
    topPadding: Dp,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    resolvedChartTracks: Map<String, OnlineTrack> = emptyMap(),
    favoriteTrackKeys: Set<String> = emptySet(),
    downloadedVideoIds: Set<String> = emptySet(),
    downloadProgress: Map<String, Float> = emptyMap(),
    onToggleFavoriteChart: (ChartTrack) -> Unit = {},
    onAddToPlaylistChart: (ChartTrack) -> Unit = {},
    onDownloadChart: (ChartTrack) -> Unit = {},
    onDeleteDownloadChart: (ChartTrack) -> Unit = {},
    onTrackClick: (ChartTrack) -> Unit,
) {
    val colors = LocalLiquidGlassColors.current
    val accentColor = categoryAccent(category)
    val detailListState = rememberLazyListState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = topPadding)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BackButton(onClick = onBack)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = storefrontLabel(category),
                    color = colors.textPrimary,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (updatedLabel.isNotEmpty()) {
                    Text(
                        text = updatedLabel,
                        color = colors.textMuted,
                        fontSize = 11.sp,
                        style = TabularNumerals,
                        maxLines = 1
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(PillShape)
                    .background(if (colors.isLight) colors.surfaceElevated else accentColor.copy(alpha = 0.18f))
                    .then(if (colors.isLight) Modifier.border(0.75.dp, colors.rimColor, PillShape) else Modifier.specularRim(PillShape))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = "Top 25",
                    color = colors.textPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
            Spacer(Modifier.width(6.dp))
            RefreshIconButton(isLoading = isLoading, onClick = onRefresh)
        }
        if (message != null) {
            ErrorBanner(
                text = message,
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }
        LazyColumn(
            state = detailListState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipToBounds()
                .bentoScrollFade(topFade = 14.dp, bottomFade = 140.dp),
            contentPadding = contentPadding
        ) {
            if (isLoading && tracks.isEmpty()) {
                item(key = "charts_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = colors.textPrimary,
                            strokeWidth = 2.dp
                        )
                    }
                }
            } else if (chartError != null && tracks.isEmpty()) {
                item(key = "charts_error") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .clip(GlassShape)
                            .background(if (colors.isLight) colors.surfaceElevated else GlassFill)
                            .then(if (colors.isLight) Modifier.border(0.9.dp, colors.rimColor, GlassShape) else Modifier.specularRim(GlassShape))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = chartError,
                            color = colors.textSecondary,
                            fontSize = 13.sp
                        )
                        Text(
                            text = "Retry",
                            color = if (colors.isLight) colors.pillActiveText else Color.Black,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(PillShape)
                                .background(if (colors.isLight) colors.pillActiveBg else Color.White)
                                .clickable { onRefresh() }
                                .padding(horizontal = 16.dp, vertical = 7.dp)
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = tracks,
                    key = { _, track -> "${category.name}:${track.rank}:${track.previewSearchQuery}" },
                    contentType = { _, _ -> "chart_row" }
                ) { index, track ->
                    val isResolving = resolvingQuery == track.previewSearchQuery
                    val resolved = resolvedChartTracks[track.previewSearchQuery]
                    val videoId = resolved?.let { onlineVideoId(it) }
                    TrendingRow(
                        track = track,
                        isResolving = isResolving,
                        favorite = resolved != null && onlineTrackKey(resolved) in favoriteTrackKeys,
                        downloaded = videoId != null && videoId in downloadedVideoIds,
                        progress = videoId?.let { downloadProgress[it] },
                        onToggleFavorite = { onToggleFavoriteChart(track) },
                        onAddToPlaylist = { onAddToPlaylistChart(track) },
                        onDownload = { onDownloadChart(track) },
                        onDeleteDownload = { onDeleteDownloadChart(track) },
                        onClick = { onTrackClick(track) }
                    )
                    if (index != tracks.lastIndex) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 112.dp, end = 16.dp)
                                .height(0.5.dp)
                                .background(if (colors.isLight) colors.rimColor else HairlineColor)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BackButton(onClick: () -> Unit) {
    val colors = LocalLiquidGlassColors.current
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (colors.isLight) colors.surfaceElevated else Color.White.copy(alpha = 0.06f))
            .then(if (colors.isLight) Modifier.border(0.9.dp, colors.rimColor, CircleShape) else Modifier.specularRim(CircleShape))
            .semantics { contentDescription = "Back to categories" }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(14.dp)) {
            val stroke = 1.8.dp.toPx()
            val w = size.width
            val h = size.height
            val glyphColor = colors.textPrimary.copy(alpha = 0.92f)
            drawLine(
                color = glyphColor,
                start = Offset(w * 0.68f, h * 0.12f),
                end = Offset(w * 0.30f, h * 0.5f),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
            drawLine(
                color = glyphColor,
                start = Offset(w * 0.30f, h * 0.5f),
                end = Offset(w * 0.68f, h * 0.88f),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun ErrorBanner(
    text: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalLiquidGlassColors.current
    Text(
        text = text,
        color = if (colors.isLight) colors.textPrimary else Color(0xFFFFA0A0),
        fontSize = 13.sp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (colors.isLight) Color(0xFFD93025).copy(alpha = 0.12f) else Color(0x22FF6B6B))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    )
}

private fun storefrontLabel(storefront: Storefront): String = when (storefront) {
    Storefront.MYANMAR -> "Myanmar"
    Storefront.GLOBAL_US -> "US"
    Storefront.KPOP -> "K-Pop"
    Storefront.UK -> "UK"
    Storefront.JAPAN -> "Japan"
    Storefront.GLOBAL_VIRAL -> "Global Viral"
}

private fun categoryAccent(category: Storefront): Color = when (category) {
    Storefront.MYANMAR -> Color(0xFFF0B95A)
    Storefront.GLOBAL_US -> Color(0xFF5A9CF5)
    Storefront.KPOP -> Color(0xFFF06AA8)
    Storefront.UK -> Color(0xFF8C7BF2)
    Storefront.JAPAN -> Color(0xFFF07A6A)
    Storefront.GLOBAL_VIRAL -> Color(0xFF2ED3B7)
}

private fun formatUpdatedCaption(fetchedAtMs: Long?, nowMs: Long): String {
    if (fetchedAtMs == null || fetchedAtMs <= 0L) return ""
    val minutes = ((nowMs - fetchedAtMs).coerceAtLeast(0L)) / 60_000L
    return when {
        minutes < 1L -> "Updated \u00b7 just now"
        minutes < 60L -> "Updated \u00b7 ${minutes}m ago"
        else -> "Updated \u00b7 ${minutes / 60L}h ago"
    }
}

private fun formatListeningDuration(seconds: Long): String {
    val totalMinutes = seconds.coerceAtLeast(0L) / 60L
    if (totalMinutes <= 0L) return "0m"
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return if (hours > 0L) "${hours}h ${minutes}m" else "${minutes}m"
}

@Composable
private fun RefreshIconButton(
    isLoading: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalLiquidGlassColors.current
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (colors.isLight) colors.surfaceElevated else Color.White.copy(alpha = 0.06f))
            .then(if (colors.isLight) Modifier.border(0.9.dp, colors.rimColor, CircleShape) else Modifier.specularRim(CircleShape))
            .semantics { contentDescription = "Refresh charts" }
            .clickable(enabled = !isLoading, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                color = colors.textPrimary,
                strokeWidth = 1.5.dp
            )
        } else {
            val glyphColor = if (colors.isLight) colors.textPrimary else Color.White.copy(alpha = 0.85f)
            Canvas(Modifier.size(15.dp)) {
                val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                val arcSize = size.minDimension * 0.82f
                val inset = (size.minDimension - arcSize) / 2f
                drawArc(
                    color = glyphColor,
                    startAngle = -55f,
                    sweepAngle = 285f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(arcSize, arcSize),
                    style = stroke
                )
                val angle = (-55.0 * PI) / 180.0
                val radius = arcSize / 2f
                val center = Offset(size.width / 2f, size.height / 2f)
                val tip = Offset(
                    center.x + (radius * cos(angle)).toFloat(),
                    center.y + (radius * sin(angle)).toFloat()
                )
                val headLen = 3.6.dp.toPx()
                drawLine(
                    color = glyphColor,
                    start = tip,
                    end = Offset(tip.x - headLen * 0.25f, tip.y - headLen),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = glyphColor,
                    start = tip,
                    end = Offset(tip.x - headLen, tip.y + headLen * 0.1f),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

private fun liftAccentForDarkGlass(color: Color): Color {
    val maxChannel = maxOf(color.red, color.green, color.blue)
    if (maxChannel <= 0.01f) return IdleAccentColor
    val targetMax = 0.88f
    val factor = if (maxChannel < targetMax) targetMax / maxChannel else 1f
    return Color(
        red = (color.red * factor).coerceIn(0f, 1f),
        green = (color.green * factor).coerceIn(0f, 1f),
        blue = (color.blue * factor).coerceIn(0f, 1f),
        alpha = 1f
    )
}

@Composable
private fun Modifier.glassBleedCard(
    shape: Shape,
): Modifier {
    val colors = LocalLiquidGlassColors.current
    return this
        .clip(shape)
        .background(ScrimInk)
        .then(
            if (colors.isLight) Modifier.border(1.dp, Color.White.copy(alpha = 0.42f), shape)
            else Modifier.specularRim(shape)
        )
}

@Composable
private fun Modifier.bentoGlassCard(
    accentColor: Color,
    glowAlignment: Offset,
): Modifier {
    val colors = LocalLiquidGlassColors.current
    return this
        .clip(GlassShape)
        .background(if (colors.isLight) Color.White.copy(alpha = 0.86f) else BentoGlassFill)
        .drawBehind {
            val radius = size.maxDimension * 0.95f
            val center = Offset(size.width * glowAlignment.x, size.height * glowAlignment.y)
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = if (colors.isLight) 0.20f else 0.14f),
                        accentColor.copy(alpha = if (colors.isLight) 0.06f else 0.05f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = radius
                )
            )
        }
        .then(
            if (colors.isLight) Modifier.border(1.dp, LightInk.copy(alpha = 0.10f), GlassShape)
            else Modifier.specularRim(GlassShape)
        )
}

private fun Modifier.bentoScrollFade(
    topFade: Dp,
    bottomFade: Dp,
): Modifier = graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithCache {
    val top = topFade.toPx().coerceAtMost(size.height / 2f)
    val bottom = bottomFade.toPx().coerceAtMost(size.height / 2f)
    val topBrush = Brush.verticalGradient(
        0f to Color.Transparent,
        1f to Color.Black,
        startY = 0f,
        endY = top
    )
    val bottomBrush = Brush.verticalGradient(
        0f to Color.Black,
        1f to Color.Transparent,
        startY = size.height - bottom,
        endY = size.height
    )
    onDrawWithContent {
        drawContent()
        if (top > 0f) drawRect(brush = topBrush, blendMode = BlendMode.DstIn)
        if (bottom > 0f) drawRect(brush = bottomBrush, blendMode = BlendMode.DstIn)
    }
}

@Composable
private fun ClockGlyph(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(14.dp)) {
        val stroke = 1.25.dp.toPx()
        val radius = (size.minDimension - stroke) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(color = color, radius = radius, center = center, style = Stroke(width = stroke))
        drawLine(
            color = color,
            start = center,
            end = Offset(center.x, center.y - radius * 0.56f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = color,
            start = center,
            end = Offset(center.x + radius * 0.44f, center.y + radius * 0.2f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun FlameGlyph(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.size(14.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        color.copy(alpha = 0.34f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.5f, h * 0.56f),
                    radius = w * 0.92f
                ),
                radius = w * 0.92f,
                center = Offset(w * 0.5f, h * 0.56f)
            )
            val path = Path().apply {
                moveTo(w * 0.52f, h * 0.10f)
                cubicTo(w * 0.80f, h * 0.32f, w * 0.88f, h * 0.58f, w * 0.74f, h * 0.78f)
                cubicTo(w * 0.65f, h * 0.90f, w * 0.40f, h * 0.92f, w * 0.28f, h * 0.78f)
                cubicTo(w * 0.14f, h * 0.62f, w * 0.20f, h * 0.40f, w * 0.34f, h * 0.28f)
                cubicTo(w * 0.33f, h * 0.38f, w * 0.40f, h * 0.42f, w * 0.44f, h * 0.36f)
                cubicTo(w * 0.46f, h * 0.26f, w * 0.48f, h * 0.18f, w * 0.52f, h * 0.10f)
                close()
            }
            drawPath(path = path, color = color)
        }
    }
}

@Composable
private fun MusicTimeTile(
    stats: ListeningStatsSnapshot,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val colors = LocalLiquidGlassColors.current
    val maxSeconds = remember(stats.last7Days) {
        stats.last7Days.maxOfOrNull { it.seconds }?.coerceAtLeast(1L) ?: 1L
    }
    Column(
        modifier = modifier
            .bentoGlassCard(accentColor = accentColor, glowAlignment = Offset(0.92f, 0.08f))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            ClockGlyph(color = colors.textMuted)
            Text(
                text = "Music Time",
                color = colors.textSecondary,
                fontSize = 11.sp,
                maxLines = 1
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = formatListeningDuration(stats.todaySeconds),
            color = colors.textPrimary,
            fontSize = 24.sp,
            fontWeight = FontWeight.SemiBold,
            style = TabularNumerals,
            maxLines = 1
        )
        Text(
            text = "Week \u00b7 ${formatListeningDuration(stats.weekSeconds)}",
            color = colors.textMuted,
            fontSize = 10.sp,
            style = TabularNumerals,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            val days = if (stats.last7Days.size == 7) stats.last7Days else emptyList()
            if (days.isEmpty()) {
                repeat(7) { idx ->
                    val isToday = idx == 6
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(
                                if (isToday) {
                                    if (colors.isLight) colors.pillActiveBg.copy(alpha = 0.85f) else accentColor.copy(alpha = 0.85f)
                                } else {
                                    if (colors.isLight) LightInk.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.12f)
                                }
                            )
                    )
                }
            } else {
                days.forEach { day ->
                    val barHeight = if (day.seconds <= 0L) {
                        3.dp
                    } else {
                        val fraction = (day.seconds.toFloat() / maxSeconds.toFloat()).coerceIn(0.18f, 1f)
                        (3f + 19f * fraction).dp
                    }
                    val barColor = when {
                        day.isToday && day.seconds > 0L -> if (colors.isLight) colors.pillActiveBg else accentColor
                        day.isToday -> if (colors.isLight) colors.pillActiveBg.copy(alpha = 0.45f) else accentColor.copy(alpha = 0.45f)
                        day.seconds > 0L -> if (colors.isLight) LightInk.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.24f)
                        else -> if (colors.isLight) LightInk.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.10f)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(barHeight)
                            .clip(RoundedCornerShape(3.dp))
                            .background(barColor)
                    )
                }
            }
        }
    }
}

@Composable
private fun DailyStreakTile(
    stats: ListeningStatsSnapshot,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val colors = LocalLiquidGlassColors.current
    val activeFill = if (colors.isLight) colors.pillActiveBg else accentColor
    Column(
        modifier = modifier
            .bentoGlassCard(accentColor = accentColor, glowAlignment = Offset(0.90f, 0.10f))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            FlameGlyph(color = activeFill)
            Text(
                text = "Daily Streak",
                color = colors.textSecondary,
                fontSize = 11.sp,
                maxLines = 1
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${stats.currentStreakDays}d",
            color = colors.textPrimary,
            fontSize = 24.sp,
            fontWeight = FontWeight.SemiBold,
            style = TabularNumerals,
            maxLines = 1
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            stats.last7Days.forEach { day ->
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = day.dayLabel,
                        color = if (day.isToday) colors.textPrimary else colors.textMuted,
                        fontSize = 8.sp,
                        maxLines = 1
                    )
                    Box(
                        modifier = Modifier.size(14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (day.isActive) {
                            Canvas(Modifier.fillMaxSize()) {
                                val glowColor = if (colors.isLight) {
                                    accentColor.copy(alpha = if (day.isToday) 0.30f else 0.22f)
                                } else {
                                    accentColor.copy(alpha = if (day.isToday) 0.35f else 0.28f)
                                }
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            glowColor,
                                            Color.Transparent
                                        ),
                                        radius = size.minDimension * 0.55f
                                    ),
                                    radius = size.minDimension * 0.55f
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    if (day.isActive) activeFill else if (colors.isLight) LightInk.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.16f)
                                )
                                .then(
                                    if (day.isToday) Modifier.border(0.8.dp, if (colors.isLight) LightInk.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.55f), CircleShape)
                                    else Modifier
                                )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrendingRow(
    track: ChartTrack,
    isResolving: Boolean,
    favorite: Boolean = false,
    downloaded: Boolean = false,
    progress: Float? = null,
    onToggleFavorite: () -> Unit = {},
    onAddToPlaylist: () -> Unit = {},
    onDownload: () -> Unit = {},
    onDeleteDownload: () -> Unit = {},
    onClick: () -> Unit,
) {
    val colors = LocalLiquidGlassColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val isTopThree = track.rank in 1..3
        val subtitle = if (!track.genre.isNullOrBlank() && !track.genre.equals("Music", ignoreCase = true)) {
            "${track.artist} \u00b7 ${track.genre}"
        } else {
            track.artist
        }
        Text(
            text = "${track.rank}",
            color = if (isTopThree) colors.textPrimary else colors.textMuted,
            fontSize = 13.sp,
            fontWeight = if (isTopThree) FontWeight.SemiBold else FontWeight.Medium,
            style = TabularNumerals,
            modifier = Modifier.width(24.dp),
            maxLines = 1
        )
        Spacer(Modifier.width(8.dp))
        AlbumArtTile(
            contentUri = track.artworkUrl.takeIf { it.isNotBlank() },
            size = 52.dp,
            cornerRadius = 10.dp,
            title = track.title,
            artist = track.artist
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = track.title,
                color = colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = colors.textMuted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (isResolving) {
            Spacer(Modifier.width(6.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = colors.textPrimary,
                strokeWidth = 1.5.dp
            )
        } else {
            OnlineTrackActions(
                favorite = favorite,
                downloaded = downloaded,
                progress = progress,
                onToggleFavorite = onToggleFavorite,
                onAddToPlaylist = onAddToPlaylist,
                onDownload = onDownload,
                onDeleteDownload = onDeleteDownload,
                iconTint = colors.textSecondary,
                heartTint = Color(0xFFFF375F)
            )
        }
    }
}

private data class MoodTile(
    val label: String,
    val query: String,
    val start: Color,
    val end: Color,
    val glyph: Int
)

private val MoodTiles = listOf(
    MoodTile("Chill", "chill relaxing songs", Color(0xFF0F766E), Color(0xFF1E3A5F), 0),
    MoodTile("Focus", "focus instrumental study music", Color(0xFF312E81), Color(0xFF1E293B), 1),
    MoodTile("Workout", "workout energetic music", Color(0xFFBE123C), Color(0xFF9A3412), 2),
    MoodTile("Late Night", "late night mellow songs", Color(0xFF3B0764), Color(0xFF0F172A), 3),
    MoodTile("Acoustic", "acoustic songs", Color(0xFF78350F), Color(0xFF451A03), 4),
    MoodTile("Upbeat", "upbeat happy songs", Color(0xFF047857), Color(0xFF0369A1), 5)
)

private data class LocalArtworkIndex(
    val byId: Map<Long, String>,
    val byTitleArtist: Map<String, String>,
    val offlineCoverDir: File? = null
) {
    fun resolve(play: RecentPlay): String? {
        if (play.isOnline) {
            val videoId = recentOnlineVideoId(play)
            if (videoId.isNotBlank()) {
                offlineCoverDir?.let { dir ->
                    val cover = File(dir, OfflineTrackDownloader.sanitizeVideoId(videoId) + "_cover.jpg")
                    if (cover.isFile && cover.length() > 0L) return offlineFileUri(cover)
                }
            }
            play.artworkUri?.takeIf { it.isNotBlank() }?.let { return it }
            if (videoId.isNotBlank()) return "https://i.ytimg.com/vi/" + videoId + "/hqdefault.jpg"
            return null
        }
        play.artworkUri?.takeIf { it.isNotBlank() }?.let { return it }
        play.localTrackId?.let { byId[it] }?.let { return it }
        return byTitleArtist[artworkLookupKey(play.title, play.artist)]
    }

    fun resolve(title: String, artist: String): String? =
        byTitleArtist[artworkLookupKey(title, artist)]
}

private val RecentVideoIdPatterns = listOf(
    Regex("""[?&]v=([A-Za-z0-9_-]{6,})"""),
    Regex("""youtu\.be/([A-Za-z0-9_-]{6,})"""),
    Regex("""/(?:shorts|embed|live)/([A-Za-z0-9_-]{6,})""")
)

private fun recentOnlineVideoId(play: RecentPlay): String {
    val source = play.onlineUrl?.takeIf { it.isNotBlank() } ?: play.onlineTrackId.orEmpty()
    for (pattern in RecentVideoIdPatterns) {
        pattern.find(source)?.let { return it.groupValues[1] }
    }
    return play.onlineTrackId?.takeIf { it.isNotBlank() && !it.startsWith("http", true) }.orEmpty()
}

private fun artworkLookupKey(title: String, artist: String): String =
    "${title.trim().lowercase()}|${artist.trim().lowercase()}"

private fun resolveReplayArtwork(history: ListeningHistorySnapshot, index: LocalArtworkIndex): String? {
    val top = history.weeklyTopSong ?: return null
    val key = artworkLookupKey(top.title, top.artist)
    return history.recent.firstOrNull { artworkLookupKey(it.title, it.artist) == key }
        ?.let(index::resolve)
        ?: index.resolve(top.title, top.artist)
}

private fun playCountLabel(count: Int): String = if (count == 1) "1 play" else "$count plays"

@Composable
private fun Modifier.bentoHairline(shape: Shape): Modifier {
    val colors = LocalLiquidGlassColors.current
    return this
        .clip(shape)
        .background(if (colors.isLight) Color.White.copy(alpha = 0.86f) else BentoGlassFill)
        .then(
            if (colors.isLight) Modifier.border(0.5.dp, LightInk.copy(alpha = 0.10f), shape)
            else Modifier.specularRim(shape, width = 0.5.dp)
        )
}

@Composable
private fun SectionHeader(
    title: String,
    subtitle: String,
) {
    val colors = LocalLiquidGlassColors.current
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text(
            text = title,
            color = colors.textPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = subtitle,
            color = colors.textMuted,
            fontSize = 12.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun JumpBackInSection(
    recent: List<RecentPlay>,
    artIndex: LocalArtworkIndex,
    onPlayRecent: (RecentPlay) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp)
    ) {
        SectionHeader(title = "Jump Back In", subtitle = "Recently played")
        Spacer(Modifier.height(8.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(recent, key = { it.trackKey }, contentType = { "recent_play_card" }) { play ->
                RecentPlayCard(
                    play = play,
                    artworkUri = artIndex.resolve(play),
                    onClick = { onPlayRecent(play) }
                )
            }
        }
    }
}

@Composable
private fun RecentPlayCard(
    play: RecentPlay,
    artworkUri: String?,
    onClick: () -> Unit,
) {
    val colors = LocalLiquidGlassColors.current
    Column(
        modifier = Modifier
            .width(128.dp)
            .clickable(role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        AlbumArtTile(
            contentUri = artworkUri,
            size = 128.dp,
            cornerRadius = 14.dp,
            title = play.title,
            artist = play.artist
        )
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = play.title,
                color = colors.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = play.artist.ifBlank { if (play.isOnline) "Online" else "Unknown Artist" },
                color = colors.textMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MoodsSection(
    accentColor: Color,
    onMoodQuery: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp)
    ) {
        SectionHeader(title = "Moods & Activities", subtitle = "Tap a vibe to queue a mix")
        Spacer(Modifier.height(8.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(MoodTiles, key = { it.label }, contentType = { "mood_tile" }) { mood ->
                MoodGradientTile(mood = mood, onClick = { onMoodQuery(mood.query) })
            }
        }
    }
}

@Composable
private fun MoodGradientTile(
    mood: MoodTile,
    onClick: () -> Unit,
) {
    val shape = remember { RoundedCornerShape(16.dp) }
    Box(
        modifier = Modifier
            .size(width = 132.dp, height = 58.dp)
            .clip(shape)
            .background(Brush.linearGradient(listOf(mood.start, mood.end)))
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        MoodGlyph(
            kind = mood.glyph,
            color = Color.White.copy(alpha = 0.28f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, end = 8.dp)
                .size(20.dp)
        )
        Text(
            text = mood.label,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 12.dp, end = 12.dp, bottom = 9.dp)
        )
    }
}

@Composable
private fun MoodGlyph(
    kind: Int,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (kind) {
            0 -> {
                drawLine(color, Offset(w * 0.08f, h * 0.40f), Offset(w * 0.66f, h * 0.40f), stroke.width, StrokeCap.Round)
                drawLine(color, Offset(w * 0.18f, h * 0.64f), Offset(w * 0.78f, h * 0.64f), stroke.width, StrokeCap.Round)
                drawArc(color, 200f, 260f, false, Offset(w * 0.58f, h * 0.18f), Size(w * 0.36f, h * 0.36f), style = stroke)
                drawArc(color, 220f, 240f, false, Offset(w * 0.72f, h * 0.46f), Size(w * 0.26f, h * 0.26f), style = stroke)
            }
            1 -> {
                drawCircle(color, w * 0.38f, Offset(w * 0.5f, h * 0.5f), style = stroke)
                drawCircle(color, w * 0.18f, Offset(w * 0.5f, h * 0.5f), style = stroke)
                drawCircle(color, w * 0.07f, Offset(w * 0.5f, h * 0.5f))
            }
            2 -> {
                val path = Path().apply {
                    moveTo(w * 0.58f, h * 0.06f)
                    lineTo(w * 0.22f, h * 0.56f)
                    lineTo(w * 0.48f, h * 0.56f)
                    lineTo(w * 0.42f, h * 0.94f)
                    lineTo(w * 0.78f, h * 0.42f)
                    lineTo(w * 0.52f, h * 0.42f)
                    close()
                }
                drawPath(path, color)
            }
            3 -> {
                drawArc(color, 60f, 240f, false, Offset(w * 0.12f, h * 0.10f), Size(w * 0.72f, h * 0.80f), style = stroke)
                drawArc(color, 300f, 120f, false, Offset(w * 0.34f, h * 0.24f), Size(w * 0.44f, h * 0.52f), style = stroke)
            }
            4 -> {
                drawCircle(color, w * 0.13f, Offset(w * 0.28f, h * 0.78f))
                drawCircle(color, w * 0.13f, Offset(w * 0.66f, h * 0.70f))
                drawLine(color, Offset(w * 0.40f, h * 0.78f), Offset(w * 0.40f, h * 0.26f), stroke.width, StrokeCap.Round)
                drawLine(color, Offset(w * 0.78f, h * 0.70f), Offset(w * 0.78f, h * 0.18f), stroke.width, StrokeCap.Round)
                drawLine(color, Offset(w * 0.40f, h * 0.26f), Offset(w * 0.78f, h * 0.18f), stroke.width, StrokeCap.Round)
            }
            else -> {
                val path = Path().apply {
                    moveTo(w * 0.5f, h * 0.04f)
                    lineTo(w * 0.60f, h * 0.40f)
                    lineTo(w * 0.96f, h * 0.5f)
                    lineTo(w * 0.60f, h * 0.60f)
                    lineTo(w * 0.5f, h * 0.96f)
                    lineTo(w * 0.40f, h * 0.60f)
                    lineTo(w * 0.04f, h * 0.5f)
                    lineTo(w * 0.40f, h * 0.40f)
                    close()
                }
                drawPath(path, color)
            }
        }
    }
}

@Composable
private fun ReplayGlyph(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(14.dp)) {
        val stroke = 1.25.dp.toPx()
        val radius = (size.minDimension - stroke) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        drawArc(
            color = color,
            startAngle = -50f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        val tipAngle = -50.0 * PI / 180.0
        val tip = Offset(
            center.x + radius * cos(tipAngle).toFloat(),
            center.y + radius * sin(tipAngle).toFloat()
        )
        drawLine(
            color = color,
            start = tip,
            end = Offset(tip.x - stroke * 2.1f, tip.y - stroke * 0.2f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = color,
            start = tip,
            end = Offset(tip.x - stroke * 0.4f, tip.y - stroke * 2.1f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun WeeklyReplayCard(
    history: ListeningHistorySnapshot,
    artworkUri: String?,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val topSong = history.weeklyTopSong
    val topArtist = history.weeklyTopArtist
    val artwork = rememberChartArtwork(
        contentUri = artworkUri,
        title = topSong?.title,
        artist = topSong?.artist,
        targetSizePx = BentoArtworkPx
    )
    val coverShape = remember { RoundedCornerShape(14.dp) }
    Box(
        modifier = modifier
            .height(128.dp)
            .glassBleedCard(GlassShape)
    ) {
        HeroArtworkBackdrop(artwork = artwork, accentColor = accentColor)
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    ReplayGlyph(color = Color.White.copy(alpha = 0.86f))
                    Text(
                        text = "REPLAY · 7 DAYS",
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.3.sp,
                        maxLines = 1
                    )
                }
                Spacer(Modifier.height(4.dp))
                if (topSong == null && topArtist == null) {
                    Text(
                        text = "Play something this week to start your replay.",
                        color = Color.White.copy(alpha = 0.84f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        text = topSong?.title ?: topArtist?.title.orEmpty(),
                        color = Color.White,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = topSong?.artist?.takeIf { it.isNotBlank() } ?: "Top song this week",
                        color = Color.White.copy(alpha = 0.84f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(coverShape)
                        .background(Color(0xFF141419))
                        .border(0.5.dp, Color.White.copy(alpha = 0.22f), coverShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (artwork != null) {
                        Image(
                            bitmap = artwork,
                            contentDescription = topSong?.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = LiquidGlassIcons.MusicNote,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.5f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                if (topArtist != null || history.weeklyPlayCount > 0) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .clip(PillShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .border(0.5.dp, Color.White.copy(alpha = 0.18f), PillShape)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = listOfNotNull(
                                topArtist?.title?.takeIf { it.isNotBlank() },
                                playCountLabel(topArtist?.playCount ?: history.weeklyPlayCount)
                            ).joinToString(" · "),
                            color = Color.White,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = TabularNumerals,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 112.dp)
                        )
                    }
                }
            }
        }
    }
}
