package com.zerowaste.music

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zerowaste.music.core.db.DownloadedTrackEntity
import com.zerowaste.music.core.db.MusicDatabase
import com.zerowaste.music.core.db.PlaylistEntity
import com.zerowaste.music.core.db.PlaylistItemEntity
import com.zerowaste.music.core.db.TrackDao
import com.zerowaste.music.core.db.TrackEntity
import com.zerowaste.music.core.db.TrackKeys
import com.zerowaste.music.core.db.TrackRowUi
import com.zerowaste.music.core.db.UnifiedFavoriteEntity
import com.zerowaste.music.data.charts.AppleMusicChartsClient
import com.zerowaste.music.data.charts.ChartResult
import com.zerowaste.music.data.charts.ChartTrack
import com.zerowaste.music.data.charts.Storefront
import com.zerowaste.music.data.favorites.FavoriteTrackStore
import com.zerowaste.music.data.online.OfflineTrackDownloader
import com.zerowaste.music.data.online.OnlineMusicRepository
import com.zerowaste.music.data.online.OnlineQueryParser
import com.zerowaste.music.data.online.OnlineRadioCurator
import com.zerowaste.music.data.online.OnlineSearchCache
import com.zerowaste.music.data.online.OnlineTrack
import com.zerowaste.music.data.online.RoomDownloadedTrackStore
import com.zerowaste.music.data.radio.MyanmarRadioRepository
import com.zerowaste.music.data.radio.RadioStation
import com.zerowaste.music.data.scanner.LocalMediaScanner
import com.zerowaste.music.data.scanner.MediaContentObserver
import com.zerowaste.music.data.scanner.TrackSyncRepository
import com.zerowaste.music.data.stats.ListeningHistoryStore
import com.zerowaste.music.data.stats.ListeningStatsSnapshot
import com.zerowaste.music.data.stats.ListeningStatsStore
import com.zerowaste.music.data.stats.RecentPlay
import com.zerowaste.music.data.update.GitHubUpdateManager
import com.zerowaste.music.data.update.UpdateDownloadState
import com.zerowaste.music.data.update.UpdateReleaseInfo
import com.zerowaste.music.data.vibe.SharedPrefsVibeStore
import com.zerowaste.music.data.vibe.VibeBucket
import com.zerowaste.music.data.vibe.VibeCopyManager
import com.zerowaste.music.domain.enrichment.AutoEnrichmentNotifier
import com.zerowaste.music.domain.enrichment.EnrichedTrackMeta
import com.zerowaste.music.domain.enrichment.LibraryAutoEnricher
import com.zerowaste.music.domain.enrichment.OnlineArtworkEnricher
import com.zerowaste.music.domain.tier1.Tier1Router
import com.zerowaste.music.domain.tier1.VoiceOnlineRouter
import com.zerowaste.music.domain.tier1.VoiceRouteDecision
import com.zerowaste.music.domain.tier2.EmbeddingIndexManager
import com.zerowaste.music.domain.tier2.MediaPipeTextEmbeddingProvider
import com.zerowaste.music.domain.tier2.Tier2PreFilter
import com.zerowaste.music.domain.tier2.Tier2Result
import com.zerowaste.music.domain.tier3.AliasLearningCoordinator
import com.zerowaste.music.domain.tier3.ApiKeyStore
import com.zerowaste.music.domain.tier3.GeminiTier3Client
import com.zerowaste.music.domain.tier3.HybridMusicOrchestrator
import com.zerowaste.music.domain.tier3.OrchestratorOutcome
import com.zerowaste.music.player.MusicPlaybackController
import com.zerowaste.music.player.PlaybackTransitionSettings
import com.zerowaste.music.player.PlaybackUiState
import com.zerowaste.music.player.dsp.EqController
import com.zerowaste.music.player.dsp.EqMode
import com.zerowaste.music.player.dsp.EqUiState
import com.zerowaste.music.domain.tier1.PlaybackAction
import com.zerowaste.music.ui.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

@Immutable
data class UpdateUiState(
    val availableRelease: UpdateReleaseInfo? = null,
    val manualCheckStatus: String? = null,
    val isManualChecking: Boolean = false,
    val downloadState: UpdateDownloadState? = null
)

@Immutable
data class MusicUiState(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val frostedBlurEnabled: Boolean = true,
    val indexingProgressText: String? = null,
    val keyStatus: String = "Offline Only",
    val isTier3Available: Boolean = false,
    val tier1Query: String = "",
    val orchestratorOutcome: OrchestratorOutcome? = null,
    val tier2Result: Tier2Result? = null,
    val tier1Error: String? = null,
    val isRouting: Boolean = false,
    val activeQueueSource: String = "Library"
)

private const val KEY_AUTOPLAY_ENABLED = "autoplay_enabled"
private const val KEY_DISPLAY_NAME = "display_name"
private const val VIBE_REFRESH_INTERVAL_MS = 25 * 60 * 1000L
private const val RADIO_STREAM_ERROR = "Station offline or unreachable"
private const val SOURCE_LIBRARY = "Library"
private const val SOURCE_DOWNLOADED = "Downloaded"
private const val SOURCE_FAVORITES = "Favorites"
private const val SOURCE_ONLINE = "Online"
private const val RECENT_PLAY_THRESHOLD_MS = 10_000L
private const val RECENT_PLAY_TICK_CAP_MS = 2_000L

private data class OnlineEnrichmentState(
    val mediaId: String,
    val meta: EnrichedTrackMeta
)

private data class CollectionQueueItem(
    val trackKey: String,
    val sourceType: String,
    val title: String,
    val artist: String,
    val album: String,
    val artworkUrl: String?,
    val uriOrVideoId: String,
    val durationMs: Long
)

private val VIDEO_ID_PATTERNS = listOf(
    Regex("""[?&]v=([A-Za-z0-9_-]{6,})"""),
    Regex("""youtu\.be/([A-Za-z0-9_-]{6,})"""),
    Regex("""/(?:shorts|embed|live)/([A-Za-z0-9_-]{6,})""")
)

class MusicViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application
    private val appearancePreferences = app.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    private val playbackPreferences = app.getSharedPreferences("playback", Context.MODE_PRIVATE)
    private val database = MusicDatabase.getInstance(app)
    val trackDao: TrackDao = database.trackDao()
    private val userCollectionsDao = database.userCollectionsDao()
    private val apiKeyStore = ApiKeyStore(app)
    private val playbackController = MusicPlaybackController(app)
    private val eqController = EqController.getInstance(app)
    private val listeningStatsStore = ListeningStatsStore.getInstance(app)
    private val listeningHistoryStore = ListeningHistoryStore.getInstance(app)
    private val favoriteTrackStore = FavoriteTrackStore(app)
    private val onlineMusicRepository = OnlineMusicRepository
    private val myanmarRadioRepository by lazy { MyanmarRadioRepository.getInstance(app) }
    private val onlineRadioCurator by lazy { OnlineRadioCurator.create(app) }
    private val appleMusicChartsClient = AppleMusicChartsClient.getInstance(app)
    private val updateManager = GitHubUpdateManager(app)
    private val vibePreferences = app.getSharedPreferences(VibeCopyManager.PREFS_NAME, Context.MODE_PRIVATE)
    private val geminiVibeClient = GeminiTier3Client()
    private val vibeCopyManager = VibeCopyManager(
        store = SharedPrefsVibeStore(vibePreferences),
        geminiGenerate = ::generateVibeCopy
    )
    private val _displayName = MutableStateFlow(vibePreferences.getString(KEY_DISPLAY_NAME, "").orEmpty())
    val displayName: StateFlow<String> = _displayName.asStateFlow()
    private val _vibeLines = MutableStateFlow<List<String>>(emptyList())
    val vibeLines: StateFlow<List<String>> = _vibeLines.asStateFlow()
    private val _vibeText = MutableStateFlow("")
    val vibeText: StateFlow<String> = _vibeText.asStateFlow()
    private var vibeJob: Job? = null

    private val onlineArtworkEnricher = OnlineArtworkEnricher()
    private val offlineTrackDownloader = OfflineTrackDownloader(
        offlineDir = File(app.filesDir, OfflineTrackDownloader.DIR_NAME),
        store = RoomDownloadedTrackStore(userCollectionsDao),
        enricher = onlineArtworkEnricher,
        resolveStreamUrls = { pageUrl ->
            onlineMusicRepository.resolveAudioStreamCandidates(pageUrl)
        }
    )
    private val offlineArtworkByMediaId = ConcurrentHashMap<String, EnrichedTrackMeta>()
    private val onlineEnrichment = MutableStateFlow<OnlineEnrichmentState?>(null)
    private val enrichingOnlineIds = HashSet<String>()
    val playbackState: StateFlow<PlaybackUiState> = combine(
        playbackController.uiState,
        onlineEnrichment
    ) { state, enrichment ->
        if (enrichment != null && state.currentMediaId == enrichment.mediaId) {
            state.copy(
                artworkUri = enrichment.meta.coverUrl,
                artist = enrichment.meta.artist.ifBlank { state.artist }
            )
        } else {
            state
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, playbackController.uiState.value)
    val onlineQueue: StateFlow<List<OnlineTrack>> = playbackController.onlineQueue
    private val _localQueue = MutableStateFlow<List<TrackEntity>>(emptyList())
    private val _activeQueueSource = MutableStateFlow("Library")
    val activeQueueSource: StateFlow<String> = _activeQueueSource.asStateFlow()
    val queue: StateFlow<List<TrackRowUi>> = combine(
        _localQueue,
        playbackController.onlineQueue,
        _activeQueueSource
    ) { local, online, source ->
        if (source == SOURCE_ONLINE) {
            online.mapIndexed { index, track ->
                TrackRowUi(
                    id = -(index + 1).toLong(),
                    title = track.title,
                    artist = track.artist,
                    durationMs = track.durationMs,
                    contentUri = track.url
                )
            }
        } else {
            local.map { track ->
                TrackRowUi(
                    id = track.id,
                    title = track.title,
                    artist = track.artist,
                    durationMs = track.durationMs,
                    contentUri = track.contentUri
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val upNext: StateFlow<List<TrackRowUi>> get() = queue
    val autoplayEnabled: StateFlow<Boolean> = playbackController.autoplayEnabled
    val gaplessEnabled: StateFlow<Boolean> = PlaybackTransitionSettings.gaplessEnabled
    val crossfadeSeconds: StateFlow<Int> = PlaybackTransitionSettings.crossfadeSeconds
    val eqState: StateFlow<EqUiState> = eqController.uiState
    val listeningStatsFlow: StateFlow<ListeningStatsSnapshot>
        get() = listeningStatsStore.statsFlow
    val favoriteTrackIds: StateFlow<Set<Long>> = favoriteTrackStore.favoriteIds
    val unifiedFavorites: StateFlow<List<UnifiedFavoriteEntity>> =
        userCollectionsDao.observeFavorites()
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val favoriteTrackKeys: StateFlow<Set<String>> =
        unifiedFavorites
            .map { favorites -> favorites.mapTo(HashSet()) { it.trackKey } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    val playlists: StateFlow<List<PlaylistEntity>> =
        userCollectionsDao.observePlaylists()
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val downloadedTracks: StateFlow<List<DownloadedTrackEntity>> =
        userCollectionsDao.observeAllDownloaded()
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val downloadProgress: StateFlow<Map<String, Float>> = offlineTrackDownloader.downloadProgress

    fun getPlaylistItems(playlistId: Long): Flow<List<PlaylistItemEntity>> =
        userCollectionsDao.observePlaylistItems(playlistId)

    private val _onlineTracks = MutableStateFlow(OnlineSearchCache.results)
    val onlineTracks: StateFlow<List<OnlineTrack>> = _onlineTracks.asStateFlow()
    private val _isSearchingOnline = MutableStateFlow(false)
    val isSearchingOnline: StateFlow<Boolean> = _isSearchingOnline.asStateFlow()
    private val _resolvingOnlineTrackId = MutableStateFlow<String?>(null)
    val resolvingOnlineTrackId: StateFlow<String?> = _resolvingOnlineTrackId.asStateFlow()
    private val _onlineErrorMessage = MutableStateFlow<String?>(null)
    val onlineErrorMessage: StateFlow<String?> = _onlineErrorMessage.asStateFlow()

    private val _radioStations = MutableStateFlow<List<RadioStation>>(emptyList())
    val radioStations: StateFlow<List<RadioStation>> = _radioStations.asStateFlow()
    private val _isLoadingRadio = MutableStateFlow(false)
    val isLoadingRadio: StateFlow<Boolean> = _isLoadingRadio.asStateFlow()
    private val _radioError = MutableStateFlow<String?>(null)
    val radioError: StateFlow<String?> = _radioError.asStateFlow()
    private val _isLiveStream = MutableStateFlow(false)
    val isLiveStream: StateFlow<Boolean> = _isLiveStream.asStateFlow()
    private var radioJob: Job? = null

    private val _selectedStorefront = MutableStateFlow(Storefront.MYANMAR)
    val selectedStorefront: StateFlow<Storefront> = _selectedStorefront.asStateFlow()
    private val _chartTracks = MutableStateFlow<List<ChartTrack>>(emptyList())
    val chartTracks: StateFlow<List<ChartTrack>> = _chartTracks.asStateFlow()
    private val _chartFetchedAtMs = MutableStateFlow<Long?>(null)
    val chartFetchedAtMs: StateFlow<Long?> = _chartFetchedAtMs.asStateFlow()
    private val _isChartLoading = MutableStateFlow(false)
    val isChartLoading: StateFlow<Boolean> = _isChartLoading.asStateFlow()
    private val _chartError = MutableStateFlow<String?>(null)
    val chartError: StateFlow<String?> = _chartError.asStateFlow()
    private var chartJob: Job? = null
    private val _sleepTimerRemainingMs = MutableStateFlow<Long?>(null)
    val sleepTimerRemainingMs: StateFlow<Long?> = _sleepTimerRemainingMs.asStateFlow()
    private var sleepTimerJob: Job? = null

    private val _updateUiState = MutableStateFlow(UpdateUiState())
    val updateUiState: StateFlow<UpdateUiState> = _updateUiState.asStateFlow()
    private var updateDownloadJob: Job? = null
    private var downloadedApkFile: File? = null

    private val _uiState = MutableStateFlow(
        MusicUiState(
            themeMode = loadThemeMode(),
            frostedBlurEnabled = loadFrostedBlurEnabled(),
            keyStatus = apiKeyStatus(apiKeyStore),
            isTier3Available = apiKeyStore.isTier3Available()
        )
    )
    val uiState: StateFlow<MusicUiState> = _uiState.asStateFlow()

    private val syncRepository by lazy {
        TrackSyncRepository(database, LocalMediaScanner(app))
    }
    private val embeddingProviderDelegate = lazy {
        MediaPipeTextEmbeddingProvider(app)
    }
    private val embeddingProvider by embeddingProviderDelegate
    private val embeddingIndexManager by lazy {
        EmbeddingIndexManager(trackDao, embeddingProvider)
    }
    private val tier2PreFilter by lazy {
        Tier2PreFilter(trackDao, embeddingProvider)
    }
    private val orchestrator by lazy {
        HybridMusicOrchestrator(
            tier1Router = Tier1Router(
                ftsSearch = trackDao::safeSearchFts,
                allSearchRecords = trackDao::getAllSearchRecords
            ),
            tier2PreFilter = tier2PreFilter,
            tier3Client = GeminiTier3Client(),
            apiKeyStore = apiKeyStore,
            trackDao = trackDao
        )
    }
    private val autoEnrichmentNotifier by lazy { AutoEnrichmentNotifier(app) }
    private val libraryAutoEnricher by lazy {
        LibraryAutoEnricher(
            trackDao = trackDao,
            apiKeyStore = apiKeyStore,
            embeddingIndexManager = embeddingIndexManager,
            notifier = autoEnrichmentNotifier
        )
    }
    private val aliasLearningCoordinator by lazy {
        AliasLearningCoordinator.getInstance(app)
    }
    val fastSkipEvents: SharedFlow<Unit>
        get() = aliasLearningCoordinator.fastSkipEvents

    private var indexingJob: Job? = null
    private var syncJob: Job? = null
    private var startupWorkJob: Job? = null
    private var voiceResolveJob: Job? = null
    private var mediaContentObserver: MediaContentObserver? = null
    private var isObserverRegistered = false

    init {
        PlaybackTransitionSettings.bind(app)
        if (!playbackPreferences.getBoolean(KEY_AUTOPLAY_ENABLED, true)) {
            playbackController.setAutoplayEnabled(false)
        }
        viewModelScope.launch {
            var activeMediaId: String? = null
            var tickMs = 0L
            var accumulatedMs = 0L
            var wasPlaying = false
            var recordedForSession = false
            playbackController.uiState.collect { state ->
                val nowMs = SystemClock.elapsedRealtime()
                val mediaId = state.currentMediaId?.takeIf { it.isNotBlank() && state.title.isNotBlank() }
                if (mediaId != activeMediaId) {
                    activeMediaId = mediaId
                    accumulatedMs = 0L
                    wasPlaying = false
                    recordedForSession = false
                }
                if (state.isPlaying && mediaId != null) {
                    if (wasPlaying) {
                        accumulatedMs += (nowMs - tickMs).coerceIn(0L, RECENT_PLAY_TICK_CAP_MS)
                    }
                    wasPlaying = true
                    if (!recordedForSession && accumulatedMs >= RECENT_PLAY_THRESHOLD_MS) {
                        recordedForSession = true
                        recordListeningHistory(mediaId)
                    }
                } else {
                    wasPlaying = false
                }
                tickMs = nowMs
            }
        }
        viewModelScope.launch {
            playbackController.uiState
                .map { state -> state.errorMessage }
                .distinctUntilChanged()
                .collect { message ->
                    if (!message.isNullOrBlank() && _isLiveStream.value) {
                        _radioError.value = RADIO_STREAM_ERROR
                    }
                }
        }
        viewModelScope.launch {
            playbackController.uiState
                .map { state -> VibeCopyManager.inferVibeBucket(state.title, state.artist, "") }
                .distinctUntilChanged()
                .collect { bucket -> refreshVibeText(bucket) }
        }
        viewModelScope.launch {
            playbackController.uiState
                .map { state -> state.currentMediaId }
                .distinctUntilChanged()
                .collect { mediaId ->
                    if (mediaId.isNullOrBlank() || _isLiveStream.value) return@collect
                    val online = playbackController.onlineQueue.value
                        .firstOrNull { "yt:${it.id.ifBlank { it.url }}" == mediaId } ?: return@collect
                    enrichOnlineTrackArtwork(online)
                }
        }
        viewModelScope.launch {
            playbackController.uiState
                .map { state -> state.currentMediaId }
                .distinctUntilChanged()
                .collect { mediaId ->
                    if (mediaId.isNullOrBlank()) return@collect
                    val meta = offlineArtworkByMediaId[mediaId] ?: return@collect
                    onlineEnrichment.value = OnlineEnrichmentState(mediaId, meta)
                }
        }
        viewModelScope.launch {
            while (true) {
                delay(VIBE_REFRESH_INTERVAL_MS)
                refreshVibeText(currentVibeBucket())
            }
        }
        viewModelScope.launch {
            updateManager.checkForUpdate(BuildConfig.VERSION_NAME, force = false)
                .onSuccess { release ->
                    if (release != null) {
                        _updateUiState.update { it.copy(availableRelease = release) }
                    }
                }
        }
    }

    fun checkForUpdateManual() {
        if (_updateUiState.value.isManualChecking) return
        viewModelScope.launch {
            _updateUiState.update { it.copy(isManualChecking = true, manualCheckStatus = null) }
            updateManager.checkForUpdate(BuildConfig.VERSION_NAME, force = true).fold(
                onSuccess = { release ->
                    _updateUiState.update { state ->
                        if (release != null) {
                            state.copy(
                                isManualChecking = false,
                                manualCheckStatus = null,
                                availableRelease = release
                            )
                        } else {
                            state.copy(isManualChecking = false, manualCheckStatus = "Up to date")
                        }
                    }
                },
                onFailure = { error ->
                    val message = error.message?.takeIf { it.isNotBlank() } ?: "Network error"
                    _updateUiState.update {
                        it.copy(isManualChecking = false, manualCheckStatus = "Update check failed: $message")
                    }
                }
            )
        }
    }

    fun downloadAndInstallUpdate() {
        val ready = downloadedApkFile
        if (ready != null && ready.exists() && _updateUiState.value.downloadState is UpdateDownloadState.Ready) {
            launchInstaller(ready)
            return
        }
        val release = _updateUiState.value.availableRelease ?: return
        if (updateDownloadJob?.isActive == true) return
        updateDownloadJob = viewModelScope.launch {
            updateManager.downloadUpdate(release).collect { state ->
                _updateUiState.update { it.copy(downloadState = state) }
                if (state is UpdateDownloadState.Ready) {
                    downloadedApkFile = state.file
                    launchInstaller(state.file)
                }
            }
        }
    }

    fun dismissUpdateDialog() {
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        downloadedApkFile = null
        _updateUiState.update { it.copy(availableRelease = null, downloadState = null) }
    }

    private fun launchInstaller(file: File) {
        val context = app.applicationContext
        try {
            if (!GitHubUpdateManager.canInstallPackages(context)) {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                return
            }
            context.startActivity(GitHubUpdateManager.createInstallIntent(context, file))
        } catch (exception: Exception) {
            _updateUiState.update {
                it.copy(
                    downloadState = UpdateDownloadState.Error(
                        exception.message ?: "Unable to start installer"
                    )
                )
            }
        }
    }

    private fun recordListeningHistory(mediaId: String) {
        val state = playbackController.uiState.value
        if (state.currentMediaId != mediaId) return
        val localId = state.currentTrackId
        val play = if (localId != null) {
            RecentPlay(
                trackKey = "local:" + localId,
                title = state.title,
                artist = state.artist,
                artworkUri = state.artworkUri,
                localTrackId = localId,
                durationMs = state.durationMs
            )
        } else {
            val online = playbackController.onlineQueue.value.firstOrNull { queued ->
                mediaId == "yt:" + queued.id.ifBlank { queued.url } ||
                    mediaId == "yt:" + queued.url
            }
            val fallbackId = mediaId.removePrefix("yt:")
            val onlineId = online?.id?.takeIf { it.isNotBlank() } ?: fallbackId
            val onlineUrl = online?.url?.takeIf { it.isNotBlank() }
                ?: fallbackId.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                ?: ("https://www.youtube.com/watch?v=" + fallbackId)
            val videoId = VIDEO_ID_PATTERNS.firstNotNullOfOrNull { it.find(onlineUrl)?.groupValues?.get(1) }
                ?: fallbackId.takeIf { it.isNotBlank() && !it.startsWith("http", true) }
            val artwork = online?.thumbnailUrl?.takeIf { it.isNotBlank() }
                ?: onlineEnrichment.value?.takeIf { it.mediaId == mediaId }?.meta?.coverUrl?.takeIf { it.isNotBlank() }
                ?: state.artworkUri?.takeIf { it.isNotBlank() }
                ?: videoId?.let { "https://i.ytimg.com/vi/" + it + "/hqdefault.jpg" }
            RecentPlay(
                trackKey = "online:" + onlineId,
                title = online?.title?.takeIf { it.isNotBlank() } ?: state.title,
                artist = online?.artist?.takeIf { it.isNotBlank() } ?: state.artist,
                artworkUri = artwork,
                onlineTrackId = onlineId,
                onlineUrl = onlineUrl,
                durationMs = online?.durationMs?.takeIf { it > 0L } ?: state.durationMs
            )
        }
        listeningHistoryStore.recordPlay(play)
        listeningStatsStore.recordRecentPlay(play)
    }

    fun setThemeMode(mode: ThemeMode) {
        _uiState.update { it.copy(themeMode = mode) }
        appearancePreferences.edit().putString("themeMode", mode.name).apply()
    }

    fun setFrostedBlurEnabled(enabled: Boolean) {
        val effective = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && enabled
        _uiState.update { it.copy(frostedBlurEnabled = effective) }
        appearancePreferences.edit().putBoolean("blurEnabled", effective).apply()
    }

    fun saveApiKey(rawKey: String) {
        apiKeyStore.saveApiKey(rawKey)
        _uiState.update {
            it.copy(
                keyStatus = apiKeyStatus(apiKeyStore),
                isTier3Available = apiKeyStore.isTier3Available()
            )
        }
    }

    fun setDisplayName(rawName: String) {
        val cleaned = rawName.trim().take(32)
        if (cleaned == _displayName.value) return
        _displayName.value = cleaned
        vibePreferences.edit().putString(KEY_DISPLAY_NAME, cleaned).apply()
        refreshVibeText(currentVibeBucket(), invalidateCache = true)
    }

    private fun currentVibeBucket(): VibeBucket {
        val state = playbackController.uiState.value
        return VibeCopyManager.inferVibeBucket(state.title, state.artist, "")
    }

    private fun refreshVibeText(bucket: VibeBucket, invalidateCache: Boolean = false) {
        if (invalidateCache) vibeCopyManager.invalidateCache()
        vibeJob?.cancel()
        vibeJob = viewModelScope.launch {
            val lines = vibeCopyManager.getVibeBatch(
                vibeBucket = bucket,
                displayName = _displayName.value.takeIf { it.isNotBlank() },
                nowMs = System.currentTimeMillis()
            )
            _vibeLines.value = lines
            _vibeText.value = lines.firstOrNull().orEmpty()
        }
    }

    private suspend fun generateVibeCopy(prompt: String): Result<String> {
        if (!apiKeyStore.isTier3Available()) {
            return Result.failure(IllegalStateException("Tier 3 vibe copy unavailable"))
        }
        val requestBody = OnlineRadioCurator.buildGeminiRequestBody(prompt)
        val personalKey = apiKeyStore.getPersonalKey()
        var response = geminiVibeClient.executeGenerateContent(requestBody, personalKey)
        if (response.statusCode != HttpURLConnection.HTTP_OK &&
            personalKey.isNotBlank() &&
            apiKeyStore.hasProxyConfigured()
        ) {
            response = geminiVibeClient.executeGenerateContent(requestBody, personalKey = "")
        }
        val text = if (response.statusCode == HttpURLConnection.HTTP_OK) {
            OnlineRadioCurator.extractGeminiText(response.body)
        } else {
            null
        }
        return if (!text.isNullOrBlank()) {
            Result.success(text)
        } else {
            Result.failure(IllegalStateException(response.error ?: "Tier 3 vibe copy failed"))
        }
    }

    fun onQueryChange(query: String) {
        _uiState.update { it.copy(tier1Query = query) }
    }

    fun clearOnlineSearch() {
        _onlineTracks.value = emptyList()
        _onlineErrorMessage.value = null
        OnlineSearchCache.clear()
    }

    fun beginRouting() {
        _uiState.update {
            it.copy(
                isRouting = true,
                tier1Error = null,
                tier2Result = null,
                orchestratorOutcome = null
            )
        }
    }

    fun finishRouting() {
        _uiState.update { it.copy(isRouting = false) }
    }

    fun setTier1Error(message: String?) {
        _uiState.update { it.copy(tier1Error = message) }
    }

    fun clearTier1Error() {
        _uiState.update { it.copy(tier1Error = null) }
    }

    fun clearTier1ErrorIfMatches(message: String) {
        _uiState.update {
            if (it.tier1Error == message) it.copy(tier1Error = null) else it
        }
    }

    fun cancelVoiceResolution() {
        voiceResolveJob?.cancel()
        voiceResolveJob = null
        _isSearchingOnline.value = false
        _resolvingOnlineTrackId.value = null
        finishRouting()
    }

    fun applySyncedVoiceEvent(transcript: String, outcome: OrchestratorOutcome) {
        cancelVoiceResolution()
        _uiState.update {
            it.copy(
                tier1Query = if (outcomeStartsPlayback(outcome)) "" else transcript,
                tier1Error = null,
                orchestratorOutcome = outcome,
                tier2Result = extractTier2Result(outcome),
                isRouting = false
            )
        }
    }

    fun executeIntent(action: PlaybackAction) {
        if (action == PlaybackAction.RESUME) {
            cancelVoiceResolution()
        }
        playbackController.executeIntent(action)
    }

    fun seekTo(positionMs: Long) = playbackController.seekTo(positionMs)

    fun cycleRepeatMode() = playbackController.cycleRepeatMode()

    fun toggleShuffle() = playbackController.toggleShuffle()

    fun setAutoplayEnabled(enabled: Boolean) {
        playbackController.setAutoplayEnabled(enabled)
        playbackPreferences.edit().putBoolean(KEY_AUTOPLAY_ENABLED, enabled).apply()
    }

    fun setGaplessEnabled(enabled: Boolean) = PlaybackTransitionSettings.setGaplessEnabled(enabled)

    fun setCrossfadeSeconds(seconds: Int) = PlaybackTransitionSettings.setCrossfadeSeconds(seconds)

    fun playOnlineQueueIndex(index: Int) {
        _isLiveStream.value = false
        _radioError.value = null
        playbackController.playOnlineQueueIndex(index)
    }

    fun loadRadioStations(forceRefresh: Boolean = false) {
        if (radioJob?.isActive == true) return
        radioJob = viewModelScope.launch {
            _isLoadingRadio.value = true
            _radioError.value = null
            val result = withContext(Dispatchers.IO) {
                myanmarRadioRepository.getStations(forceRefresh)
            }
            result
                .onSuccess { stations ->
                    _radioStations.value = stations
                    if (stations.isEmpty()) _radioError.value = "No Myanmar radio stations found."
                }
                .onFailure { error ->
                    _radioError.value = error.localizedMessage ?: "Unable to load radio stations"
                }
            _isLoadingRadio.value = false
        }
    }

    fun playRadioStation(station: RadioStation) {
        val streamUrl = station.streamUrl.trim()
        if (streamUrl.isEmpty()) {
            _radioError.value = RADIO_STREAM_ERROR
            return
        }
        _radioError.value = null
        _isLiveStream.value = true
        val track = OnlineTrack(
            id = "radio:${station.id}",
            url = streamUrl,
            title = station.name,
            artist = "Myanmar FM Radio",
            durationMs = 0L,
            thumbnailUrl = station.faviconUrl
        )
        setActiveQueue(SOURCE_ONLINE, emptyList())
        playbackController.playOnlineTrack(track, streamUrl)
    }

    fun setSleepTimer(minutes: Int?) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        if (minutes == null || minutes <= 0) {
            _sleepTimerRemainingMs.value = null
            return
        }
        sleepTimerJob = viewModelScope.launch {
            var remainingMs = minutes * 60_000L
            _sleepTimerRemainingMs.value = remainingMs
            while (remainingMs > 0) {
                delay(1_000L)
                remainingMs = (remainingMs - 1_000L).coerceAtLeast(0L)
                _sleepTimerRemainingMs.value = remainingMs
            }
            executeIntent(PlaybackAction.PAUSE)
            _sleepTimerRemainingMs.value = null
        }
    }

    private fun setActiveQueue(source: String, tracks: List<TrackEntity>) {
        _activeQueueSource.value = source
        _localQueue.value = tracks
        _uiState.update { it.copy(activeQueueSource = source) }
    }

    private fun DownloadedTrackEntity.toQueueTrack(): TrackEntity = TrackEntity(
        id = syntheticOfflineTrackId(videoId),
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

    private fun downloadedArtworkMeta(track: TrackEntity, downloaded: DownloadedTrackEntity): EnrichedTrackMeta? =
        offlineArtworkUri(downloaded.videoId, downloaded.localCoverPath)?.let { coverUri ->
            EnrichedTrackMeta(
                trackName = track.title,
                artist = track.artist,
                album = track.album,
                coverUrl = coverUri
            )
        }

    fun restoreLibraryQueue() {
        viewModelScope.launch {
            val tracks = withContext(Dispatchers.IO) {
                trackDao.getAllForEmbedding()
                    .sortedBy { it.title.lowercase(Locale.ROOT) }
            }
            _isLiveStream.value = false
            _radioError.value = null
            setActiveQueue(SOURCE_LIBRARY, tracks)
            playbackController.restoreFullLibraryQueue(tracks)
        }
    }

    fun playLibraryTrack(trackId: Long, queueTrackIds: List<Long>? = null) {
        viewModelScope.launch {
            try {
                val tracks = withContext(Dispatchers.IO) {
                    trackDao.getAllForEmbedding()
                        .sortedBy { it.title.lowercase(Locale.ROOT) }
                }
                val tracksById = tracks.associateBy { it.id }
                val target = tracksById[trackId]
                if (target == null) {
                    Toast.makeText(app, "This track is no longer available.", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val queue = queueTrackIds?.mapNotNull(tracksById::get) ?: tracks
                val source = if (queueTrackIds != null) SOURCE_FAVORITES else SOURCE_LIBRARY
                _isLiveStream.value = false
                _radioError.value = null
                setActiveQueue(source, queue)
                playbackController.playTrack(target, queue)
            } catch (exception: Exception) {
                if (exception is CancellationException) throw exception
                Toast.makeText(
                    app,
                    exception.localizedMessage ?: "Unable to load the selected track.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    fun playCandidate(target: TrackEntity) {
        viewModelScope.launch {
            val downloaded = withContext(Dispatchers.IO) { userCollectionsDao.getAllDownloaded() }
            val fallbackDownload = downloaded.firstOrNull {
                syntheticOfflineTrackId(it.videoId) == target.id || downloadedTrackMatchesAudio(it, target)
            }
            val playbackQueue = downloaded.map { entity ->
                val queueTrack = entity.toQueueTrack()
                if (queueTrack.id == target.id) target else queueTrack
            }.let { queue ->
                if (queue.any { it.id == target.id }) queue else queue + target
            }
            val artworkByTrackId = mutableMapOf<Long, String>()
            playbackQueue.forEach { track ->
                val entity = downloaded.firstOrNull { syntheticOfflineTrackId(it.videoId) == track.id }
                    ?: fallbackDownload?.takeIf { track.id == target.id }
                val meta = entity?.let { downloadedArtworkMeta(track, it) } ?: return@forEach
                offlineArtworkByMediaId[track.id.toString()] = meta
                artworkByTrackId[track.id] = meta.coverUrl
            }
            val targetMeta = offlineArtworkByMediaId[target.id.toString()]
            _isLiveStream.value = false
            _radioError.value = null
            setActiveQueue(SOURCE_DOWNLOADED, playbackQueue)
            playbackController.playTrack(target, playbackQueue, artworkByTrackId)
            if (targetMeta != null) {
                onlineEnrichment.value = OnlineEnrichmentState(target.id.toString(), targetMeta)
            }
        }
    }

    fun playQueueTrack(trackId: Long) {
        if (_activeQueueSource.value == SOURCE_ONLINE) {
            val index = (-trackId - 1L).toInt()
            if (index in onlineQueue.value.indices) {
                _isLiveStream.value = false
                _radioError.value = null
                playbackController.playOnlineQueueIndex(index)
            }
            return
        }
        val queue = _localQueue.value
        val target = queue.firstOrNull { it.id == trackId } ?: return
        val artworkByTrackId = queue.mapNotNull { track ->
            offlineArtworkByMediaId[track.id.toString()]?.coverUrl?.let { track.id to it }
        }.toMap()
        _isLiveStream.value = false
        _radioError.value = null
        playbackController.playTrack(target, queue, artworkByTrackId)
    }

    suspend fun applyOrchestratorOutcome(
        outcome: OrchestratorOutcome,
        onRequestPlaybackPermission: () -> Unit = {}
    ): Boolean = when (outcome) {
        is OrchestratorOutcome.Tier1Playback -> {
            if (outcome.action == PlaybackAction.PLAY || outcome.action == PlaybackAction.RESUME) {
                onRequestPlaybackPermission()
            }
            playbackController.executeIntent(outcome.action)
            true
        }
        is OrchestratorOutcome.Tier1Track -> {
            playSingleFromLibrary(outcome.track, onRequestPlaybackPermission)
            true
        }
        is OrchestratorOutcome.Tier3SingleTrack -> {
            playSingleFromLibrary(outcome.track, onRequestPlaybackPermission)
            true
        }
        is OrchestratorOutcome.Tier3ShuffledPlaylist -> {
            if (outcome.tracks.isEmpty()) {
                false
            } else {
                onRequestPlaybackPermission()
                _isLiveStream.value = false
                _radioError.value = null
                val source = outcome.label.takeIf { it.isNotBlank() }
                    ?.let { "Playlist · $it" } ?: SOURCE_LIBRARY
                setActiveQueue(source, outcome.tracks)
                playbackController.playTemporaryPlaylist(outcome.label, outcome.tracks)
                true
            }
        }
        is OrchestratorOutcome.OfflineFallback -> {
            outcome.candidate?.let {
                playSingleFromLibrary(it, onRequestPlaybackPermission)
                true
            } ?: false
        }
    }

    private suspend fun playSingleFromLibrary(
        target: TrackEntity,
        onRequestPlaybackPermission: () -> Unit
    ) {
        onRequestPlaybackPermission()
        val queue = withContext(Dispatchers.IO) {
            trackDao.getAllForEmbedding().sortedBy { it.title.lowercase(Locale.ROOT) }
        }
        val playbackQueue = if (queue.any { it.id == target.id }) {
            queue
        } else {
            (queue + target).sortedBy { it.title.lowercase(Locale.ROOT) }
        }
        _isLiveStream.value = false
        _radioError.value = null
        setActiveQueue(SOURCE_LIBRARY, playbackQueue)
        playbackController.playTrack(target, playbackQueue)
    }

    private fun isNetworkAvailable(): Boolean = runCatching {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching false
        val network = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)

    private suspend fun playFirstOnlineTrack(
        query: String,
        onTtsFeedback: ((String) -> Unit)? = null
    ): Boolean {
        _onlineErrorMessage.value = null
        return try {
            val results = onlineMusicRepository.search(query)
            val track = results.firstOrNull()
            if (track == null) {
                val message = "No online tracks found for $query."
                _onlineErrorMessage.value = message
                setTier1Error(message)
                onTtsFeedback?.invoke(message)
                false
            } else {
                _resolvingOnlineTrackId.value = track.id
                val streamUrl = withContext(Dispatchers.IO) {
                    onlineMusicRepository.resolveAudioStreamUrl(track.url)
                }
                _isLiveStream.value = false
                _radioError.value = null
                setActiveQueue(SOURCE_ONLINE, emptyList())
                playbackController.playOnlineTrack(track, streamUrl)
                enrichOnlineTrackArtwork(track)
                onQueryChange("")
                true
            }
        } catch (exception: Exception) {
            if (exception is CancellationException) throw exception
            val message = exception.localizedMessage ?: "Unable to load online music."
            _onlineErrorMessage.value = message
            setTier1Error(message)
            onTtsFeedback?.invoke("Couldn't play online right now.")
            false
        } finally {
            _isSearchingOnline.value = false
            _resolvingOnlineTrackId.value = null
        }
    }

    suspend fun routeOnlineQuery(
        query: String,
        isOnlineTab: Boolean,
        onTtsFeedback: ((String) -> Unit)? = null
    ): Boolean {
        if (isOnlineTab) {
            _onlineErrorMessage.value = null
            _isSearchingOnline.value = true
            try {
                val results = onlineMusicRepository.search(query)
                _onlineTracks.value = results
                if (results.isEmpty()) {
                    _onlineErrorMessage.value = "No online tracks found. Try another search."
                } else {
                    OnlineSearchCache.save(query, results)
                    onQueryChange("")
                }
            } catch (exception: Exception) {
                if (exception is CancellationException) throw exception
                _onlineErrorMessage.value = exception.localizedMessage
                    ?: "Unable to load online music."
            } finally {
                _isSearchingOnline.value = false
                _resolvingOnlineTrackId.value = null
            }
            return true
        }

        val explicitDecision = VoiceOnlineRouter.route(
            rawTranscript = query,
            hasConfidentLocalMatch = true,
            isNetworkAvailable = isNetworkAvailable()
        )
        return when (explicitDecision) {
            is VoiceRouteDecision.PlayOnline -> try {
                val played = playFirstOnlineTrack(explicitDecision.query, onTtsFeedback)
                if (!played && _onlineErrorMessage.value.isNullOrBlank()) {
                    val message = "Couldn't play online right now."
                    _onlineErrorMessage.value = message
                    setTier1Error(message)
                    onTtsFeedback?.invoke(message)
                }
                true
            } finally {
                _resolvingOnlineTrackId.value = null
            }
            is VoiceRouteDecision.NoMatchOffline -> {
                val message = "No internet connection for online search."
                _onlineErrorMessage.value = message
                setTier1Error(message)
                onTtsFeedback?.invoke(message)
                true
            }
            VoiceRouteDecision.PlayLocal -> false
        }
    }

    fun handleVoiceQuery(
        transcript: String,
        wasPlayingBeforeListen: Boolean = false,
        onTtsFeedback: (String) -> Unit = {},
        onRequestPlaybackPermission: () -> Unit = {}
    ) {
        val trimmed = transcript.trim()
        if (trimmed.isEmpty()) {
            if (wasPlayingBeforeListen) executeIntent(PlaybackAction.RESUME)
            return
        }
        cancelVoiceResolution()
        onQueryChange(trimmed)
        clearTier1Error()
        beginRouting()
        voiceResolveJob = viewModelScope.launch {
            var startedPlayback = false
            try {
                when (
                    val explicitDecision = VoiceOnlineRouter.route(
                        rawTranscript = trimmed,
                        hasConfidentLocalMatch = true,
                        isNetworkAvailable = isNetworkAvailable()
                    )
                ) {
                    is VoiceRouteDecision.PlayOnline -> {
                        onTtsFeedback("Searching online for ${explicitDecision.query}.")
                        startedPlayback = playFirstOnlineTrack(explicitDecision.query, onTtsFeedback)
                        return@launch
                    }
                    is VoiceRouteDecision.NoMatchOffline -> {
                        val message = "No internet connection for online search."
                        _onlineErrorMessage.value = message
                        setTier1Error(message)
                        onTtsFeedback(message)
                        return@launch
                    }
                    VoiceRouteDecision.PlayLocal -> Unit
                }

                val outcome = resolveQuery(trimmed)
                if (hasConfidentLocalMatch(outcome)) {
                    if (applyOrchestratorOutcome(outcome, onRequestPlaybackPermission) &&
                        _uiState.value.tier1Query == trimmed
                    ) onQueryChange("")
                    val reply = outcomeTtsReply(outcome)
                    if (reply.isNotBlank()) onTtsFeedback(reply)
                    startedPlayback = outcomeStartsPlayback(outcome)
                    return@launch
                }

                when (
                    val fallbackDecision = VoiceOnlineRouter.route(
                        rawTranscript = trimmed,
                        hasConfidentLocalMatch = false,
                        isNetworkAvailable = isNetworkAvailable()
                    )
                ) {
                    is VoiceRouteDecision.PlayOnline -> {
                        onTtsFeedback("No local match. Searching online for ${fallbackDecision.query}.")
                        startedPlayback = playFirstOnlineTrack(fallbackDecision.query, onTtsFeedback)
                    }
                    is VoiceRouteDecision.NoMatchOffline -> {
                        val message = "No local match found and you're offline."
                        setTier1Error(message)
                        onTtsFeedback(message)
                    }
                    VoiceRouteDecision.PlayLocal -> Unit
                }
            } catch (exception: Exception) {
                if (exception is CancellationException) throw exception
                setTier1Error(exception.localizedMessage ?: "Routing failed.")
                onTtsFeedback("Couldn't complete voice request.")
            } finally {
                if (!startedPlayback && wasPlayingBeforeListen) {
                    playbackController.executeIntent(PlaybackAction.RESUME)
                }
                finishRouting()
            }
        }
    }

    fun submitTier1Query(
        isOnlineTab: Boolean,
        onRequestPlaybackPermission: () -> Unit = {},
        onTtsFeedback: ((String) -> Unit)? = null
    ) {
        val submittedQuery = _uiState.value.tier1Query
        if (submittedQuery.isBlank()) return
        cancelVoiceResolution()
        beginRouting()
        voiceResolveJob = viewModelScope.launch {
            try {
                if (!routeOnlineQuery(submittedQuery, isOnlineTab, onTtsFeedback)) {
                    val outcome = resolveQuery(submittedQuery)
                    if (hasConfidentLocalMatch(outcome)) {
                        if (applyOrchestratorOutcome(outcome, onRequestPlaybackPermission) &&
                            _uiState.value.tier1Query == submittedQuery
                        ) onQueryChange("")
                    } else {
                        when (
                            val fallbackDecision = VoiceOnlineRouter.route(
                                rawTranscript = submittedQuery,
                                hasConfidentLocalMatch = false,
                                isNetworkAvailable = isNetworkAvailable()
                            )
                        ) {
                            is VoiceRouteDecision.PlayOnline -> {
                                onTtsFeedback?.invoke("No local match. Searching online for ${fallbackDecision.query}.")
                                playFirstOnlineTrack(fallbackDecision.query, onTtsFeedback)
                            }
                            is VoiceRouteDecision.NoMatchOffline -> {
                                val message = "No local match found and you're offline."
                                setTier1Error(message)
                                onTtsFeedback?.invoke(message)
                            }
                            VoiceRouteDecision.PlayLocal -> Unit
                        }
                    }
                }
            } catch (exception: Exception) {
                if (exception is CancellationException) throw exception
                setTier1Error(exception.localizedMessage ?: "Routing failed.")
            } finally {
                finishRouting()
            }
        }
    }

    private fun enrichOnlineTrackArtwork(track: OnlineTrack) {
        if (_isLiveStream.value) return
        if (track.id.startsWith("radio:") || track.url.startsWith("radio:")) return
        val videoId = extractOnlineVideoId(track)
        if (!enrichingOnlineIds.add(videoId)) return
        val expectedMediaId = "yt:${track.id.ifBlank { track.url }}"
        viewModelScope.launch {
            try {
                val meta = onlineArtworkEnricher
                    .enrich(videoId, track.title, track.artist)
                    .getOrNull()
                val current = playbackController.uiState.value
                if (meta != null &&
                    current.currentMediaId == expectedMediaId &&
                    !_isLiveStream.value
                ) {
                    onlineEnrichment.value = OnlineEnrichmentState(expectedMediaId, meta)
                }
            } finally {
                enrichingOnlineIds.remove(videoId)
            }
        }
    }

    private fun extractOnlineVideoId(track: OnlineTrack): String {
        val url = track.url.ifBlank { track.id }
        for (pattern in VIDEO_ID_PATTERNS) {
            val match = pattern.find(url)
            if (match != null) return match.groupValues[1]
        }
        return track.id.ifBlank { url }
    }

    fun playOnlineTrack(track: OnlineTrack, onBeforePlay: () -> Unit = {}) {
        if (_resolvingOnlineTrackId.value != null) return
        viewModelScope.launch {
            _resolvingOnlineTrackId.value = track.id
            _onlineErrorMessage.value = null
            try {
                val videoId = extractOnlineVideoId(track)
                val downloaded = withContext(Dispatchers.IO) {
                    userCollectionsDao.getDownloadedByVideoId(OfflineTrackDownloader.sanitizeVideoId(videoId))
                        ?: userCollectionsDao.getDownloadedByVideoId(videoId)
                }
                val localAudio = downloaded?.localAudioPath?.let(::File)
                    ?.takeIf { it.isFile && it.length() > 0L }
                if (downloaded != null && localAudio != null) {
                    val offlineCover = offlineArtworkUri(
                        downloaded.videoId,
                        downloaded.localCoverPath,
                        track.thumbnailUrl
                    )
                    val playable = track.copy(
                        title = track.title.ifBlank { downloaded.title },
                        artist = track.artist.ifBlank { downloaded.artist },
                        durationMs = track.durationMs.takeIf { it > 0L } ?: downloaded.durationMs,
                        thumbnailUrl = offlineCover ?: track.thumbnailUrl
                    )
                    onBeforePlay()
                    _isLiveStream.value = false
                    _radioError.value = null
                    setActiveQueue(SOURCE_ONLINE, emptyList())
                    playbackController.playOnlineTrack(playable, offlineFileUri(localAudio))
                    enrichOnlineTrackArtwork(playable)
                    return@launch
                }
                val streamUrl = withContext(Dispatchers.IO) {
                    onlineMusicRepository.resolveAudioStreamUrl(track.url)
                }
                onBeforePlay()
                _isLiveStream.value = false
                _radioError.value = null
                setActiveQueue(SOURCE_ONLINE, emptyList())
                playbackController.playOnlineTrack(track, streamUrl)
                enrichOnlineTrackArtwork(track)
            } catch (exception: Exception) {
                if (exception is CancellationException) throw exception
                _onlineErrorMessage.value = exception.localizedMessage
                    ?: "Unable to play this online track."
            } finally {
                _resolvingOnlineTrackId.value = null
            }
        }
    }

    fun setEqEnabled(enabled: Boolean) = eqController.setEnabled(enabled)

    fun selectEqMode(mode: EqMode) = eqController.selectMode(mode)

    fun setEqBandGain(index: Int, gainDb: Float) = eqController.setCustomBandGain(index, gainDb)

    fun resetEqFlat() = eqController.resetFlat()

    fun toggleFavorite(trackId: Long) {
        runCatching { favoriteTrackStore.toggle(trackId) }
    }

    fun toggleFavoriteLocal(track: TrackEntity) {
        viewModelScope.launch {
            val key = TrackKeys.local(track.id)
            if (userCollectionsDao.isFavorite(key)) {
                userCollectionsDao.deleteFavorite(key)
            } else {
                userCollectionsDao.upsertFavorite(
                    UnifiedFavoriteEntity(
                        trackKey = key,
                        sourceType = TrackKeys.SOURCE_LOCAL,
                        title = track.title,
                        artist = track.artist,
                        album = track.album,
                        artworkUrl = null,
                        uriOrVideoId = track.contentUri,
                        durationMs = track.durationMs,
                        addedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun toggleFavoriteOnline(track: OnlineTrack) {
        val videoId = extractOnlineVideoId(track)
        val key = TrackKeys.youtube(videoId)
        viewModelScope.launch {
            if (userCollectionsDao.isFavorite(key)) {
                userCollectionsDao.deleteFavorite(key)
            } else {
                userCollectionsDao.upsertFavorite(
                    UnifiedFavoriteEntity(
                        trackKey = key,
                        sourceType = TrackKeys.SOURCE_YOUTUBE,
                        title = track.title,
                        artist = track.artist,
                        album = "",
                        artworkUrl = track.thumbnailUrl,
                        uriOrVideoId = videoId,
                        durationMs = track.durationMs,
                        addedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun createPlaylist(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            userCollectionsDao.insertPlaylist(
                PlaylistEntity(name = trimmed, createdAt = now, updatedAt = now)
            )
        }
    }

    fun deletePlaylist(id: Long) {
        viewModelScope.launch { userCollectionsDao.deletePlaylist(id) }
    }

    fun addTrackToPlaylist(playlistId: Long, track: TrackEntity, onResult: ((String) -> Unit)? = null) {
        addTrackToPlaylist(
            playlistId = playlistId,
            trackKey = TrackKeys.local(track.id),
            sourceType = TrackKeys.SOURCE_LOCAL,
            title = track.title,
            artist = track.artist,
            album = track.album,
            artworkUrl = null,
            uriOrVideoId = track.contentUri,
            durationMs = track.durationMs,
            onResult = onResult
        )
    }

    fun addTrackToPlaylist(playlistId: Long, track: OnlineTrack, onResult: ((String) -> Unit)? = null) {
        val videoId = extractOnlineVideoId(track)
        addTrackToPlaylist(
            playlistId = playlistId,
            trackKey = TrackKeys.youtube(videoId),
            sourceType = TrackKeys.SOURCE_YOUTUBE,
            title = track.title,
            artist = track.artist,
            album = "",
            artworkUrl = track.thumbnailUrl,
            uriOrVideoId = videoId,
            durationMs = track.durationMs,
            onResult = onResult
        )
    }

    fun addTrackToPlaylist(
        playlistId: Long,
        trackKey: String,
        sourceType: String,
        title: String,
        artist: String,
        album: String,
        artworkUrl: String?,
        uriOrVideoId: String,
        durationMs: Long,
        onResult: ((String) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val playlistName = userCollectionsDao.getPlaylist(playlistId)?.name?.takeIf { it.isNotBlank() } ?: "playlist"
            val existing = userCollectionsDao.observePlaylistItems(playlistId).first()
            if (existing.any { it.trackKey == trackKey }) {
                val message = "Already in $playlistName"
                Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
                onResult?.invoke(message)
                return@launch
            }
            val now = System.currentTimeMillis()
            userCollectionsDao.insertPlaylistItem(
                PlaylistItemEntity(
                    playlistId = playlistId,
                    trackKey = trackKey,
                    sourceType = sourceType,
                    title = title,
                    artist = artist,
                    album = album,
                    artworkUrl = artworkUrl,
                    uriOrVideoId = uriOrVideoId,
                    durationMs = durationMs,
                    position = existing.size,
                    addedAt = now
                )
            )
            userCollectionsDao.getPlaylist(playlistId)?.let { playlist ->
                userCollectionsDao.updatePlaylist(playlist.copy(updatedAt = now))
            }
            val message = "Added to $playlistName"
            Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
            onResult?.invoke(message)
        }
    }

    fun removeTrackFromPlaylist(itemId: Long) {
        viewModelScope.launch { userCollectionsDao.deletePlaylistItem(itemId) }
    }

    fun downloadOnlineTrack(
        videoId: String,
        title: String,
        artist: String,
        thumbUrl: String?,
        durationMs: Long = 0L,
        pageUrl: String? = null
    ) {
        val progressKey = OfflineTrackDownloader.sanitizeVideoId(videoId)
        if (offlineTrackDownloader.downloadProgress.value.containsKey(progressKey)) return
        viewModelScope.launch {
            try {
                offlineTrackDownloader.downloadOnlineTrack(
                    videoId = videoId,
                    title = title,
                    artist = artist,
                    thumbUrl = thumbUrl,
                    durationMs = durationMs,
                    pageUrl = pageUrl
                ).onSuccess { entity ->
                    Toast.makeText(app, "Downloaded: ${entity.title}", Toast.LENGTH_SHORT).show()
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                    val reason = error.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: error.javaClass.simpleName
                    Toast.makeText(app, "Download failed: $reason", Toast.LENGTH_SHORT).show()
                }
            } catch (exception: CancellationException) {
                throw exception
            }
        }
    }

    fun downloadOnlineTrack(track: OnlineTrack) {
        downloadOnlineTrack(
            videoId = extractOnlineVideoId(track),
            title = track.title,
            artist = track.artist,
            thumbUrl = track.thumbnailUrl,
            durationMs = track.durationMs,
            pageUrl = track.url
        )
    }

    fun deleteDownloadedTrack(videoId: String) {
        viewModelScope.launch {
            offlineTrackDownloader.deleteDownload(videoId)
            offlineArtworkByMediaId.remove(syntheticOfflineTrackId(videoId).toString())
        }
    }

    fun playUnifiedFavorites(startIndex: Int = 0) {
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                userCollectionsDao.observeFavorites().first().map { favorite ->
                    CollectionQueueItem(
                        trackKey = favorite.trackKey,
                        sourceType = favorite.sourceType,
                        title = favorite.title,
                        artist = favorite.artist,
                        album = favorite.album,
                        artworkUrl = favorite.artworkUrl,
                        uriOrVideoId = favorite.uriOrVideoId,
                        durationMs = favorite.durationMs
                    )
                }
            }
            playCollectionItems(items, startIndex, SOURCE_FAVORITES)
        }
    }

    fun playPlaylist(playlistId: Long, startIndex: Int = 0) {
        viewModelScope.launch {
            val playlist = withContext(Dispatchers.IO) { userCollectionsDao.getPlaylist(playlistId) }
            val items = withContext(Dispatchers.IO) {
                userCollectionsDao.observePlaylistItems(playlistId).first().map { item ->
                    CollectionQueueItem(
                        trackKey = item.trackKey,
                        sourceType = item.sourceType,
                        title = item.title,
                        artist = item.artist,
                        album = item.album,
                        artworkUrl = item.artworkUrl,
                        uriOrVideoId = item.uriOrVideoId,
                        durationMs = item.durationMs
                    )
                }
            }
            val source = playlist?.name?.takeIf { it.isNotBlank() }
                ?.let { "Playlist · $it" } ?: "Playlist"
            playCollectionItems(items, startIndex, source)
        }
    }

    private suspend fun playCollectionItems(
        items: List<CollectionQueueItem>,
        startIndex: Int,
        source: String
    ) {
        if (items.isEmpty()) {
            Toast.makeText(app, "Nothing to play in this list.", Toast.LENGTH_SHORT).show()
            return
        }
        offlineArtworkByMediaId.clear()
        val networkAvailable = isNetworkAvailable()
        val playable = mutableListOf<Pair<Int, TrackEntity>>()
        withContext(Dispatchers.IO) {
            items.forEachIndexed { index, item ->
                resolveCollectionItem(item, networkAvailable)?.let { entity ->
                    playable += index to entity
                }
            }
        }
        if (playable.isEmpty()) {
            val message = if (networkAvailable) {
                "No playable tracks in this list."
            } else {
                "Offline: no downloaded or local tracks to play."
            }
            Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
            return
        }
        val start = startIndex.coerceIn(0, items.lastIndex)
        val targetPosition = playable.indexOfFirst { it.first >= start }.let { if (it >= 0) it else 0 }
        val skippedCount = items.size - playable.size
        _isLiveStream.value = false
        _radioError.value = null
        val artworkByTrackId = playable.mapNotNull { (_, track) ->
            offlineArtworkByMediaId[track.id.toString()]?.coverUrl?.let { track.id to it }
        }.toMap()
        val playbackQueue = playable.map { it.second }
        setActiveQueue(source, playbackQueue)
        playbackController.playTrack(
            playbackQueue[targetPosition],
            playbackQueue,
            artworkByTrackId
        )
        if (skippedCount > 0) {
            val suffix = if (skippedCount == 1) "" else "s"
            val notice = if (networkAvailable) {
                "Skipped $skippedCount unavailable track$suffix."
            } else {
                "Offline: skipped $skippedCount online track$suffix."
            }
            _onlineErrorMessage.value = notice
            Toast.makeText(app, notice, Toast.LENGTH_SHORT).show()
        }
    }

    private suspend fun resolveCollectionItem(
        item: CollectionQueueItem,
        networkAvailable: Boolean
    ): TrackEntity? {
        if (item.sourceType == TrackKeys.SOURCE_LOCAL) {
            val trackId = item.trackKey.removePrefix("${TrackKeys.SOURCE_LOCAL}:").toLongOrNull()
                ?: item.uriOrVideoId.toLongOrNull()
            return trackId?.let { trackDao.getById(it) }
        }
        val isUrl = item.uriOrVideoId.startsWith("http", ignoreCase = true)
        val videoId = if (isUrl) {
            item.trackKey.substringAfter(':', "").takeIf { it.isNotBlank() }
                ?: item.uriOrVideoId.takeLastWhile { it != '/' && it != '=' }
        } else {
            item.uriOrVideoId.takeIf { it.isNotBlank() }
                ?: item.trackKey.substringAfter(':', "")
        }
        if (videoId.isBlank()) return null
        val pageUrl = if (isUrl) item.uriOrVideoId else "https://www.youtube.com/watch?v=$videoId"
        val source = offlineTrackDownloader.resolvePlaybackSource(
            videoId = videoId,
            pageUrl = pageUrl,
            fallbackArtworkUrl = item.artworkUrl,
            isNetworkAvailable = networkAvailable
        ) ?: return null
        val title = source.title.ifBlank { item.title }
        val artist = source.artist.ifBlank { item.artist }
        val album = source.album.ifBlank { item.album }
        val syntheticId = syntheticOfflineTrackId(source.videoId)
        val artworkUri = offlineArtworkUri(source.videoId, source.localCoverPath, source.artworkUrl)
        if (!artworkUri.isNullOrBlank()) {
            offlineArtworkByMediaId[syntheticId.toString()] = EnrichedTrackMeta(
                trackName = title,
                artist = artist,
                album = album,
                coverUrl = artworkUri
            )
        }
        return TrackEntity(
            id = syntheticId,
            mediaStoreId = syntheticId,
            title = title,
            artist = artist,
            album = album,
            durationMs = source.durationMs.takeIf { it > 0L } ?: item.durationMs,
            contentUri = source.audioUri,
            normalizedTitle = "",
            normalizedArtist = "",
            updatedAt = 0L
        )
    }

    fun selectStorefront(storefront: Storefront) {
        _selectedStorefront.value = storefront
        loadCharts(storefront)
    }

    fun refreshCharts() = loadCharts(_selectedStorefront.value, forceRefresh = true)

    fun loadCharts(storefront: Storefront, forceRefresh: Boolean = false) {
        chartJob?.cancel()
        chartJob = viewModelScope.launch {
            _isChartLoading.value = true
            _chartError.value = null
            val result = appleMusicChartsClient.fetchTopSongs(storefront, forceRefresh)
            result.onSuccess {
                _chartTracks.value = it.tracks
                _chartFetchedAtMs.value = it.fetchedAtMs
            }.onFailure {
                _chartError.value = it.localizedMessage ?: "Unable to load trending charts."
            }
            _isChartLoading.value = false
        }
    }

    suspend fun fetchCharts(storefront: Storefront, forceRefresh: Boolean = false): Result<ChartResult> =
        appleMusicChartsClient.fetchTopSongs(storefront, forceRefresh)

    suspend fun curateOnlineRadio(
        seed: OnlineTrack,
        recentHistory: List<OnlineTrack> = emptyList()
    ): List<OnlineTrack> = onlineRadioCurator.curate(seed, recentHistory)

    suspend fun resolveQuery(query: String): OrchestratorOutcome {
        val resolver = withContext(Dispatchers.IO) { orchestrator }
        val outcome = resolver.resolve(query)
        _uiState.update {
            it.copy(
                orchestratorOutcome = outcome,
                tier2Result = extractTier2Result(outcome)
            )
        }
        return outcome
    }

    fun outcomeTtsReply(outcome: OrchestratorOutcome): String = when (outcome) {
        is OrchestratorOutcome.Tier1Playback ->
            "Okay, ${outcome.action.name.lowercase(Locale.ROOT).replace('_', ' ')}."
        is OrchestratorOutcome.Tier1Track -> ""
        is OrchestratorOutcome.Tier3SingleTrack -> outcome.ttsReply
        is OrchestratorOutcome.Tier3ShuffledPlaylist -> outcome.ttsReply
        is OrchestratorOutcome.OfflineFallback -> outcome.ttsReply
    }

    fun clearPendingAliases() {
        aliasLearningCoordinator.clearPendingAliases()
    }

    suspend fun clearLearnedAliases() {
        trackDao.clearAllLearnedAliases()
    }

    fun scheduleStartupWork() {
        if (startupWorkJob?.isActive == true) return
        startupWorkJob = viewModelScope.launch {
            delay(1500L)
            if (ContextCompat.checkSelfPermission(
                    app,
                    requiredAudioPermission()
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                return@launch
            }
            registerMediaObserver()
            syncDeviceLibrary()
        }
    }

    private fun registerMediaObserver() {
        if (isObserverRegistered) return
        val observer = mediaContentObserver
            ?: MediaContentObserver(viewModelScope) { syncDeviceLibrary() }
                .also { mediaContentObserver = it }
        observer.register(app.contentResolver)
        isObserverRegistered = true
    }

    private fun syncDeviceLibrary() {
        if (syncJob?.isActive == true) return
        syncJob = viewModelScope.launch {
            try {
                val repository = withContext(Dispatchers.IO) { syncRepository }
                val summary = repository.syncDeviceLibrary()
                val hasUntagged = withContext(Dispatchers.IO) {
                    trackDao.getUntaggedTracks(1).isNotEmpty()
                }
                if (summary.inserted > 0 || hasUntagged) {
                    val enrichment = withContext(Dispatchers.IO) {
                        libraryAutoEnricher.enrichUntaggedTracks()
                    }
                    if (summary.inserted > 0 && !enrichment.enrichedWithAi) {
                        val notifier = withContext(Dispatchers.IO) { autoEnrichmentNotifier }
                        notifier.notifySynced(
                            count = summary.inserted,
                            enrichedWithAi = false,
                            sampleTitles = summary.insertedTitles
                        )
                    }
                } else {
                    startEmbeddingIndexing()
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                // Keep playback and UI responsive on sync failure
            }
        }
    }

    private fun startEmbeddingIndexing() {
        if (indexingJob?.isActive == true) return
        indexingJob = viewModelScope.launch {
            try {
                val indexManager = withContext(Dispatchers.IO) { embeddingIndexManager }
                indexManager.indexMissingEmbeddings { done, total ->
                    val progress = if (total > 0 && done < total) {
                        "Indexing embeddings: $done/$total"
                    } else {
                        null
                    }
                    _uiState.update { it.copy(indexingProgressText = progress) }
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                _uiState.update { it.copy(indexingProgressText = null) }
            }
        }
    }

    private fun requiredAudioPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    private fun loadThemeMode(): ThemeMode = runCatching {
        ThemeMode.valueOf(
            appearancePreferences.getString("themeMode", ThemeMode.DARK.name) ?: ThemeMode.DARK.name
        )
    }.getOrDefault(ThemeMode.DARK)

    private fun loadFrostedBlurEnabled(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            appearancePreferences.getBoolean("blurEnabled", true)

    private fun hasConfidentLocalMatch(outcome: OrchestratorOutcome): Boolean = when (outcome) {
        is OrchestratorOutcome.Tier1Playback -> true
        is OrchestratorOutcome.Tier1Track, is OrchestratorOutcome.Tier3SingleTrack -> true
        is OrchestratorOutcome.Tier3ShuffledPlaylist -> outcome.tracks.isNotEmpty()
        is OrchestratorOutcome.OfflineFallback -> false
    }

    private fun outcomeStartsPlayback(outcome: OrchestratorOutcome): Boolean = when (outcome) {
        is OrchestratorOutcome.Tier1Playback -> true
        is OrchestratorOutcome.Tier1Track, is OrchestratorOutcome.Tier3SingleTrack -> true
        is OrchestratorOutcome.Tier3ShuffledPlaylist -> outcome.tracks.isNotEmpty()
        is OrchestratorOutcome.OfflineFallback -> outcome.candidate != null
    }

    private fun extractTier2Result(outcome: OrchestratorOutcome): Tier2Result? = when (outcome) {
        is OrchestratorOutcome.Tier3SingleTrack -> outcome.tier2Result
        is OrchestratorOutcome.Tier3ShuffledPlaylist -> outcome.tier2Result
        is OrchestratorOutcome.OfflineFallback -> outcome.tier2Result
        is OrchestratorOutcome.Tier1Playback, is OrchestratorOutcome.Tier1Track -> null
    }

    override fun onCleared() {
        playbackController.release()
        voiceResolveJob?.cancel()
        radioJob?.cancel()
        chartJob?.cancel()
        sleepTimerJob?.cancel()
        vibeJob?.cancel()
        startupWorkJob?.cancel()
        syncJob?.cancel()
        indexingJob?.cancel()
        if (isObserverRegistered) {
            mediaContentObserver?.unregister(app.contentResolver)
            isObserverRegistered = false
        }
        if (embeddingProviderDelegate.isInitialized()) embeddingProvider.close()
        super.onCleared()
    }
}

private fun apiKeyStatus(store: ApiKeyStore): String = when {
    store.hasPersonalKey() -> "Personal Key Ready"
    store.isProxyConfigured() -> "Cloud Proxy Ready"
    else -> "Offline Only"
}

internal fun syntheticOfflineTrackId(videoId: String): Long {
    var hash = 1125899906842597L
    for (ch in videoId) hash = 31L * hash + ch.code
    return if (hash < 0L) hash else -(hash + 1L)
}

internal fun offlineFileUri(file: File): String {
    val uri = file.toURI().toString()
    return if (uri.startsWith("file:///")) uri else uri.replaceFirst("file:", "file://")
}

internal fun offlineArtworkUri(
    videoId: String?,
    localCoverPath: String?,
    remoteArtworkUrl: String? = null
): String? {
    val coverFile = localCoverPath?.takeIf { it.isNotBlank() }?.let(::File)
    if (coverFile != null && coverFile.isFile && coverFile.length() > 0L) {
        return offlineFileUri(coverFile)
    }
    val remote = remoteArtworkUrl?.trim().orEmpty()
    if (remote.isNotEmpty()) {
        if (!remote.startsWith("file:", ignoreCase = true)) return remote
        val path = runCatching { Uri.parse(remote).path }.getOrNull()
        if (path != null && File(path).isFile) return remote
    }
    return videoId?.takeIf { it.isNotBlank() }?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
}

private fun downloadedTrackMatchesAudio(downloaded: DownloadedTrackEntity, target: TrackEntity): Boolean {
    val targetPath = runCatching { Uri.parse(target.contentUri).path }.getOrNull() ?: return false
    return runCatching { File(downloaded.localAudioPath).canonicalPath == File(targetPath).canonicalPath }
        .getOrDefault(false)
}
