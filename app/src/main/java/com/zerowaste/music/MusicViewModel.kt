package com.zerowaste.music

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.widget.Toast
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zerowaste.music.core.db.MusicDatabase
import com.zerowaste.music.core.db.TrackDao
import com.zerowaste.music.core.db.TrackEntity
import com.zerowaste.music.data.charts.AppleMusicChartsClient
import com.zerowaste.music.data.charts.ChartResult
import com.zerowaste.music.data.charts.ChartTrack
import com.zerowaste.music.data.charts.Storefront
import com.zerowaste.music.data.favorites.FavoriteTrackStore
import com.zerowaste.music.data.online.OnlineMusicRepository
import com.zerowaste.music.data.online.OnlineQueryParser
import com.zerowaste.music.data.online.OnlineRadioCurator
import com.zerowaste.music.data.online.OnlineSearchCache
import com.zerowaste.music.data.online.OnlineTrack
import com.zerowaste.music.data.scanner.LocalMediaScanner
import com.zerowaste.music.data.scanner.MediaContentObserver
import com.zerowaste.music.data.scanner.TrackSyncRepository
import com.zerowaste.music.data.stats.ListeningHistoryStore
import com.zerowaste.music.data.stats.ListeningStatsSnapshot
import com.zerowaste.music.data.stats.ListeningStatsStore
import com.zerowaste.music.data.stats.RecentPlay
import com.zerowaste.music.domain.enrichment.AutoEnrichmentNotifier
import com.zerowaste.music.domain.enrichment.LibraryAutoEnricher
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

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
    val isRouting: Boolean = false
)

private const val KEY_AUTOPLAY_ENABLED = "autoplay_enabled"

class MusicViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application
    private val appearancePreferences = app.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    private val playbackPreferences = app.getSharedPreferences("playback", Context.MODE_PRIVATE)
    private val database = MusicDatabase.getInstance(app)
    val trackDao: TrackDao = database.trackDao()
    private val apiKeyStore = ApiKeyStore(app)
    private val playbackController = MusicPlaybackController(app)
    private val eqController = EqController.getInstance(app)
    private val listeningStatsStore = ListeningStatsStore.getInstance(app)
    private val listeningHistoryStore = ListeningHistoryStore.getInstance(app)
    private val favoriteTrackStore = FavoriteTrackStore(app)
    private val onlineMusicRepository = OnlineMusicRepository
    private val onlineRadioCurator by lazy { OnlineRadioCurator.create(app) }
    private val appleMusicChartsClient = AppleMusicChartsClient.getInstance(app)

    val playbackState: StateFlow<PlaybackUiState> = playbackController.uiState
    val onlineQueue: StateFlow<List<OnlineTrack>> = playbackController.onlineQueue
    val autoplayEnabled: StateFlow<Boolean> = playbackController.autoplayEnabled
    val gaplessEnabled: StateFlow<Boolean> = PlaybackTransitionSettings.gaplessEnabled
    val crossfadeSeconds: StateFlow<Int> = PlaybackTransitionSettings.crossfadeSeconds
    val eqState: StateFlow<EqUiState> = eqController.uiState
    val listeningStatsFlow: StateFlow<ListeningStatsSnapshot>
        get() = listeningStatsStore.statsFlow
    val favoriteTrackIds: StateFlow<Set<Long>> = favoriteTrackStore.favoriteIds

    private val _onlineTracks = MutableStateFlow(OnlineSearchCache.results)
    val onlineTracks: StateFlow<List<OnlineTrack>> = _onlineTracks.asStateFlow()
    private val _isSearchingOnline = MutableStateFlow(false)
    val isSearchingOnline: StateFlow<Boolean> = _isSearchingOnline.asStateFlow()
    private val _resolvingOnlineTrackId = MutableStateFlow<String?>(null)
    val resolvingOnlineTrackId: StateFlow<String?> = _resolvingOnlineTrackId.asStateFlow()
    private val _onlineErrorMessage = MutableStateFlow<String?>(null)
    val onlineErrorMessage: StateFlow<String?> = _onlineErrorMessage.asStateFlow()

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
            playbackController.uiState
                .map { state -> state.currentMediaId to state.title }
                .distinctUntilChanged()
                .collect { (mediaId, title) ->
                    if (!mediaId.isNullOrBlank() && title.isNotBlank()) recordListeningHistory(mediaId)
                }
        }
    }

    private fun recordListeningHistory(mediaId: String) {
        val state = playbackController.uiState.value
        val localId = state.currentTrackId
        val play = if (localId != null) {
            RecentPlay(
                trackKey = "local:$localId",
                title = state.title,
                artist = state.artist,
                artworkUri = state.artworkUri,
                localTrackId = localId,
                durationMs = state.durationMs
            )
        } else {
            val online = playbackController.onlineQueue.value
                .firstOrNull { "yt:${it.id.ifBlank { it.url }}" == mediaId } ?: return
            RecentPlay(
                trackKey = "online:${online.id}",
                title = online.title.ifBlank { state.title },
                artist = online.artist.ifBlank { state.artist },
                artworkUri = online.thumbnailUrl ?: state.artworkUri,
                onlineTrackId = online.id,
                onlineUrl = online.url,
                durationMs = online.durationMs
            )
        }
        listeningHistoryStore.recordPlay(play)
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

    fun playOnlineQueueIndex(index: Int) = playbackController.playOnlineQueueIndex(index)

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

    fun restoreLibraryQueue() {
        viewModelScope.launch {
            val tracks = withContext(Dispatchers.IO) {
                trackDao.getAllForEmbedding()
                    .sortedBy { it.title.lowercase(Locale.ROOT) }
            }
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
            val tracks = withContext(Dispatchers.IO) {
                trackDao.getAllForEmbedding()
                    .sortedBy { it.title.lowercase(Locale.ROOT) }
            }
            val playbackQueue = if (tracks.any { it.id == target.id }) {
                tracks
            } else {
                (tracks + target).sortedBy { it.title.lowercase(Locale.ROOT) }
            }
            playbackController.playTrack(target, playbackQueue)
        }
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
                playbackController.playOnlineTrack(track, streamUrl)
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

    fun playOnlineTrack(track: OnlineTrack, onBeforePlay: () -> Unit = {}) {
        if (_resolvingOnlineTrackId.value != null) return
        viewModelScope.launch {
            _resolvingOnlineTrackId.value = track.id
            _onlineErrorMessage.value = null
            try {
                val streamUrl = withContext(Dispatchers.IO) {
                    onlineMusicRepository.resolveAudioStreamUrl(track.url)
                }
                onBeforePlay()
                playbackController.playOnlineTrack(track, streamUrl)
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
        chartJob?.cancel()
        sleepTimerJob?.cancel()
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
