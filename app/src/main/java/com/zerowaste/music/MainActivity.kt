package com.zerowaste.music

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.CompositionLocalProvider
import com.zerowaste.music.ui.EqualizerSheet
import com.zerowaste.music.ui.LocalListeningStats
import com.zerowaste.music.ui.LocalNowPlayingArtwork
import com.zerowaste.music.ui.LocalOpenEqualizer
import com.zerowaste.music.ui.NowPlayingArtworkInfo
import com.zerowaste.music.ui.formatDuration
import com.zerowaste.music.ui.PlayerHomeScreen
import com.zerowaste.music.ui.HomeTab
import com.zerowaste.music.ui.NowPlayingBar
import com.zerowaste.music.ui.SettingsScreen
import com.zerowaste.music.ui.UpdateAvailableDialog
import com.zerowaste.music.ui.LaunchOverlay
import com.zerowaste.music.ui.theme.LiquidGlassColors
import com.zerowaste.music.ui.theme.LiquidGlassTheme
import com.zerowaste.music.ui.theme.liquidGlass
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.zerowaste.music.core.db.TrackDao
import com.zerowaste.music.core.db.TrackEntity
import com.zerowaste.music.domain.tier1.Tier1Result
import com.zerowaste.music.domain.tier1.PlaybackAction
import com.zerowaste.music.domain.tier3.OrchestratorOutcome
import com.zerowaste.music.player.HeadsetMediaButtonHandler
import com.zerowaste.music.voice.VoiceHeadsetTriggerActivity
import com.zerowaste.music.voice.VoiceCommandRecognizer
import com.zerowaste.music.voice.VoiceCommandSyncBus
import com.zerowaste.music.voice.VoiceResumePolicy
import com.zerowaste.music.voice.VoiceSettingsStore
import com.zerowaste.music.voice.VoiceUiState
import com.zerowaste.music.voice.TtsFeedbackSpeaker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var viewModel: MusicViewModel
    private lateinit var voiceSettingsStore: VoiceSettingsStore
    private lateinit var notificationPermissionLauncher: ActivityResultLauncher<String>
    private lateinit var audioPermissionLauncher: ActivityResultLauncher<String>
    private var notificationPermissionRequestInFlight = false
    private var permissionMessage by mutableStateOf<String?>(null)
    private var canDrawOverlays by mutableStateOf(false)
    private var voiceStateJob: Job? = null
    private val voiceUiState = MutableStateFlow<VoiceUiState>(VoiceUiState.Idle)
    private val trackDao: TrackDao
        get() = viewModel.trackDao

    private val voiceRecognizerDelegate = lazy(LazyThreadSafetyMode.NONE) {
        VoiceCommandRecognizer(this).also { recognizer ->
            voiceStateJob = lifecycleScope.launch {
                recognizer.state.collect { voiceUiState.value = it }
            }
        }
    }
    private val voiceRecognizer by voiceRecognizerDelegate
    private val ttsSpeakerDelegate = lazy(LazyThreadSafetyMode.NONE) {
        TtsFeedbackSpeaker(this)
    }
    private val ttsSpeaker by ttsSpeakerDelegate

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestHighestRefreshRate()
        canDrawOverlays = Settings.canDrawOverlays(this)
        voiceSettingsStore = VoiceSettingsStore(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        notificationPermissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { notificationPermissionRequestInFlight = false }
        audioPermissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                permissionMessage = null
                viewModel.scheduleStartupWork()
            } else {
                permissionMessage = "Audio permission is required to scan local music."
            }
        }
        viewModel = ViewModelProvider(this)[MusicViewModel::class.java]
        viewModel.scheduleStartupWork()

        val audioPermission = requiredAudioPermission()
        if (ContextCompat.checkSelfPermission(this, audioPermission) != PackageManager.PERMISSION_GRANTED) {
            audioPermissionLauncher.launch(audioPermission)
        }

        setContent {
            val uiState by viewModel.uiState.collectAsState()
            var showLaunchOverlay by rememberSaveable { mutableStateOf(true) }
            val trackRows by trackDao.observeTrackRows().collectAsState(initial = emptyList())
            val playbackState by viewModel.playbackState.collectAsState()
            val onlineQueue by viewModel.onlineQueue.collectAsState()
            val autoplayEnabled by viewModel.autoplayEnabled.collectAsState()
            val sleepTimerRemainingMs by viewModel.sleepTimerRemainingMs.collectAsState()
            val favoriteTrackIds by viewModel.favoriteTrackIds.collectAsState()
            val activeQueueTracks by viewModel.queue.collectAsState()
            val updateUiState by viewModel.updateUiState.collectAsState()
            var selectedTab by remember { mutableStateOf(HomeTab.Library) }
            val onlineTracks by viewModel.onlineTracks.collectAsState()
            val isSearchingOnline by viewModel.isSearchingOnline.collectAsState()
            val resolvingOnlineTrackId by viewModel.resolvingOnlineTrackId.collectAsState()
            val onlineErrorMessage by viewModel.onlineErrorMessage.collectAsState()
            var showAliasResetConfirmation by remember { mutableStateOf(false) }
            var apiKeyInput by remember { mutableStateOf("") }
            var voiceLanguage by remember { mutableStateOf(voiceSettingsStore.languageTag) }
            var ttsEnabled by remember { mutableStateOf(voiceSettingsStore.ttsEnabled) }
            var showDialog by remember { mutableStateOf(false) }
            suspend fun routeOnlineQuery(query: String): Boolean =
                viewModel.routeOnlineQuery(query, selectedTab == HomeTab.Online)
            fun submitTier1Query() {
                viewModel.submitTier1Query(selectedTab == HomeTab.Online) {
                    requestNotificationPermissionIfNeeded()
                }
            }
            var showEqualizer by remember { mutableStateOf(false) }
            val eqState by viewModel.eqState.collectAsState()
            val focusManager = LocalFocusManager.current
            val keyboardController = LocalSoftwareKeyboardController.current
            LaunchedEffect(showLaunchOverlay, showDialog, showAliasResetConfirmation) {
                focusManager.clearFocus(force = true)
                keyboardController?.hide()
            }
            LaunchedEffect(Unit) {
                val fastSkipEvents = withContext(Dispatchers.IO) { viewModel.fastSkipEvents }
                fastSkipEvents.collect {
                    Toast.makeText(
                        this@MainActivity,
                        "AI match unlearned",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            var wasPlayingBeforeListen by remember { mutableStateOf(false) }
            var headsetTranscript by remember { mutableStateOf<String?>(null) }
            val voiceState by voiceUiState.collectAsState()
            val headsetVoiceEvent by VoiceCommandSyncBus.events.collectAsState()
            val micPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { granted ->
                if (granted) {
                    beginVoiceListening(
                        voiceRecognizer,
                        ttsSpeaker,
                        playbackState.isPlaying,
                        voiceLanguage
                    ) { wasPlayingBeforeListen = it }
                } else {
                    permissionMessage = "Microphone permission is required for voice commands."
                }
            }
            LaunchedEffect(voiceState) {
                when (val state = voiceState) {
                    is VoiceUiState.Result -> {
                        viewModel.onQueryChange(state.transcript)
                        viewModel.clearTier1Error()
                        var onlineHandled = false
                        val outcome = try {
                            onlineHandled = runCatching { routeOnlineQuery(state.transcript) }.getOrDefault(true)
                            if (onlineHandled) null else runCatching { viewModel.resolveQuery(state.transcript) }.getOrNull()
                        } finally {
                            if (onlineHandled) voiceRecognizer.cancel()
                        }
                        if (outcome != null) {
                            if (viewModel.applyOrchestratorOutcome(outcome) {
                                    requestNotificationPermissionIfNeeded()
                                } &&
                                viewModel.uiState.value.tier1Query == state.transcript
                            ) {
                                viewModel.onQueryChange("")
                            }
                            if (ttsEnabled) {
                                val reply = viewModel.outcomeTtsReply(outcome)
                                if (reply.isNotBlank()) {
                                    ttsSpeaker.speak(reply, voiceLanguage)
                                }
                            }
                        }
                        val resumeEquivalent = when (outcome) {
                            is OrchestratorOutcome.Tier1Playback ->
                                Tier1Result.PlaybackIntent(outcome.action, outcome.matchedRule)
                            is OrchestratorOutcome.OfflineFallback if outcome.candidate == null ->
                                Tier1Result.NeedsSemanticFallback(state.transcript, null, 0.0)
                            null -> null
                            else -> Tier1Result.PlayTrack(
                                com.zerowaste.music.domain.tier1.TrackSearchRecord(0L, "", "", "", "", ""),
                                1.0,
                                "orchestrator"
                            )
                        }
                        if (!onlineHandled && VoiceResumePolicy.shouldResumeAfterVoice(wasPlayingBeforeListen, resumeEquivalent, outcome == null)) {
                            viewModel.executeIntent(PlaybackAction.RESUME)
                        }
                    }
                    is VoiceUiState.Error -> {
                        if (VoiceResumePolicy.shouldResumeAfterVoice(wasPlayingBeforeListen, null, true)) {
                            viewModel.executeIntent(PlaybackAction.RESUME)
                        }
                        kotlinx.coroutines.delay(4_000L)
                        voiceRecognizer.dismissError(state.message)
                    }
                    is VoiceUiState.Listening -> headsetTranscript = null
                    else -> Unit
                }
            }
            val tier1Error = uiState.tier1Error
            LaunchedEffect(tier1Error) {
                val message = tier1Error ?: return@LaunchedEffect
                kotlinx.coroutines.delay(4_000L)
                viewModel.clearTier1ErrorIfMatches(message)
            }
            LaunchedEffect(headsetVoiceEvent) {
                headsetVoiceEvent?.let { event ->
                    headsetTranscript = event.transcript
                    viewModel.applySyncedVoiceEvent(event.transcript, event.outcome)
                }
            }

            val toggleVoice: () -> Unit = {
                if (voiceState is VoiceUiState.Listening) voiceRecognizer.stopListening()
                else if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    beginVoiceListening(voiceRecognizer, ttsSpeaker, playbackState.isPlaying, voiceLanguage) { wasPlayingBeforeListen = it }
                } else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }

            LiquidGlassTheme(themeMode = uiState.themeMode) {
                CompositionLocalProvider(
                    LocalOpenEqualizer provides { showEqualizer = true }
                ) {
                val displayedQueueTracks = activeQueueTracks
                val activeLocalArtUri = playbackState.currentTrackId?.let { id ->
                    trackRows.firstOrNull { it.id == id }?.contentUri
                }
                val nowPlayingArtwork = NowPlayingArtworkInfo(
                    trackKey = playbackState.currentMediaId ?: playbackState.currentTrackId?.toString(),
                    artworkUri = playbackState.artworkUri ?: activeLocalArtUri,
                    title = playbackState.title,
                    artist = playbackState.artist
                )
                CompositionLocalProvider(
                    LocalListeningStats provides viewModel.listeningStatsFlow,
                    LocalNowPlayingArtwork provides nowPlayingArtwork
                ) {
                PlayerHomeScreen(
                    tracks = trackRows,
                    queueTracks = displayedQueueTracks,
                    playbackState = playbackState,
                    voiceState = voiceState,
                    query = uiState.tier1Query,
                    onQueryChange = viewModel::onQueryChange,
                    statusMessage = uiState.tier1Error
                        ?: playbackState.errorMessage
                        ?: (voiceState as? VoiceUiState.Error)?.message,
                    onSubmit = { submitTier1Query() },
                    onToggleVoice = toggleVoice,
                    isRouting = uiState.isRouting,
                    onSettings = { showDialog = true },
                    onTrackClick = { track ->
                        requestNotificationPermissionIfNeeded()
                        viewModel.playLibraryTrack(track.id)
                    },
                    onQueueTrackClick = { track ->
                        requestNotificationPermissionIfNeeded()
                        viewModel.playQueueTrack(track.id)
                    },
                    onFavoriteTrackClick = { trackRow, favoriteRows ->
                        requestNotificationPermissionIfNeeded()
                        viewModel.playLibraryTrack(
                            trackRow.id,
                            favoriteRows.map { it.id }
                        )
                    },
                    onPrevious = { viewModel.executeIntent(PlaybackAction.PREVIOUS) },
                    onPlayPause = {
                        val action = if (playbackState.isPlaying) PlaybackAction.PAUSE else PlaybackAction.PLAY
                        if (action == PlaybackAction.PLAY) requestNotificationPermissionIfNeeded()
                        viewModel.executeIntent(action)
                    },
                    onNext = { viewModel.executeIntent(PlaybackAction.NEXT) },
                    onCycleRepeatMode = viewModel::cycleRepeatMode,
                    onToggleShuffle = viewModel::toggleShuffle,
                    onRestoreLibrary = { viewModel.restoreLibraryQueue() },
                    favoriteTrackIds = favoriteTrackIds,
                    onToggleFavorite = { trackId ->
                        trackId
                            ?.takeIf { id -> trackRows.any { it.id == id } }
                            ?.let { id -> viewModel.toggleFavorite(id) }
                    },
                    onSeekTo = viewModel::seekTo,
                    blurEnabled = uiState.frostedBlurEnabled
                    , selectedTab = selectedTab,
                    onSelectedTabChange = { selectedTab = it },
                    onlineTracks = onlineTracks,
                    isSearchingOnline = isSearchingOnline,
                    resolvingOnlineTrackId = resolvingOnlineTrackId,
                    onlineErrorMessage = onlineErrorMessage,
                    onlineQueue = onlineQueue,
                    autoplayEnabled = autoplayEnabled,
                    onAutoplayEnabledChange = viewModel::setAutoplayEnabled,
                    sleepTimerRemainingMs = sleepTimerRemainingMs,
                    onSetSleepTimer = viewModel::setSleepTimer,
                    onOnlineQueueItemClick = viewModel::playOnlineQueueIndex,
                    onOnlineTrackClick = { track ->
                        viewModel.playOnlineTrack(track) {
                            requestNotificationPermissionIfNeeded()
                        }
                    }
                )
                }
                if (showLaunchOverlay) LaunchOverlay(onDismissed = { showLaunchOverlay = false })
                }
            }
            if (showDialog) {
                LiquidGlassTheme(themeMode = uiState.themeMode) {
                    SettingsScreen(
                        onDismissRequest = { showDialog = false },
                        apiKeyInput = apiKeyInput,
                        onApiKeyChange = { apiKeyInput = it },
                        onSaveApiKey = {
                            viewModel.saveApiKey(apiKeyInput)
                            apiKeyInput = ""
                        },
                        keyStatus = uiState.keyStatus,
                        keyStatusColor = if (uiState.isTier3Available) Color(0xFFE2E8F0) else Color(0xFF94A3B8),
                        voiceLanguage = voiceLanguage,
                        onLanguageChange = {
                            voiceLanguage = it
                            voiceSettingsStore.languageTag = voiceLanguage
                        },
                        ttsEnabled = ttsEnabled,
                        onTtsToggle = {
                            ttsEnabled = it
                            voiceSettingsStore.ttsEnabled = ttsEnabled
                        },
                        showAliasResetConfirmation = showAliasResetConfirmation,
                        onShowAliasResetConfirmation = { showAliasResetConfirmation = true },
                        onAliasResetConfirm = {
                            showAliasResetConfirmation = false
                            viewModel.clearPendingAliases()
                            lifecycleScope.launch {
                                try {
                                    viewModel.clearLearnedAliases()
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Learned aliases reset",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } catch (exception: Exception) {
                                    if (exception is CancellationException) throw exception
                                    viewModel.setTier1Error(
                                        exception.localizedMessage ?: "Unable to reset learned aliases."
                                    )
                                }
                            }
                        },
                        onAliasResetCancel = { showAliasResetConfirmation = false },
                        blurEnabled = uiState.frostedBlurEnabled,
                        onBlurToggle = viewModel::setFrostedBlurEnabled,
                        themeMode = uiState.themeMode,
                        onThemeModeChange = viewModel::setThemeMode,
                        onOpenEqualizer = {
                            showDialog = false
                            showEqualizer = true
                        },
                        currentVersion = BuildConfig.VERSION_NAME,
                        updateStatus = updateUiState.manualCheckStatus,
                        isCheckingForUpdates = updateUiState.isManualChecking,
                        onCheckForUpdates = viewModel::checkForUpdateManual
                    )
                }
            }
            if (showEqualizer) {
                LiquidGlassTheme(themeMode = uiState.themeMode) {
                    EqualizerSheet(
                        state = eqState,
                        onToggleEnabled = viewModel::setEqEnabled,
                        onSelectMode = viewModel::selectEqMode,
                        onBandChange = viewModel::setEqBandGain,
                        onResetFlat = viewModel::resetEqFlat,
                        onDismiss = { showEqualizer = false }
                    )
                }
            }
            updateUiState.availableRelease?.let { release ->
                LiquidGlassTheme(themeMode = uiState.themeMode) {
                    UpdateAvailableDialog(
                        currentVersion = BuildConfig.VERSION_NAME,
                        release = release,
                        downloadState = updateUiState.downloadState,
                        onDownloadAndInstall = viewModel::downloadAndInstallUpdate,
                        onDismiss = viewModel::dismissUpdateDialog
                    )
                }
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !notificationPermissionRequestInFlight &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionRequestInFlight = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onResume() {
        super.onResume()
        requestHighestRefreshRate()
        canDrawOverlays = Settings.canDrawOverlays(this)
    }

    private fun requestHighestRefreshRate() {
        runCatching {
            @Suppress("DEPRECATION")
            val currentDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                windowManager.defaultDisplay
            } ?: return@runCatching
            val currentMode = currentDisplay.mode
            val bestMode = currentDisplay.supportedModes
                .filter {
                    it.physicalWidth == currentMode.physicalWidth &&
                        it.physicalHeight == currentMode.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
                ?: return@runCatching
            val attributes = window.attributes
            if (attributes.preferredDisplayModeId != bestMode.modeId) {
                attributes.preferredDisplayModeId = bestMode.modeId
                window.attributes = attributes
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (HeadsetMediaButtonHandler.handleKeyEvent(
                event = event,
                onSingleClick = {
                    viewModel.executeIntent(
                        if (viewModel.playbackState.value.isPlaying) {
                            PlaybackAction.PAUSE
                        } else {
                            PlaybackAction.PLAY
                        }
                    )
                },
                onDoubleClick = {
                    viewModel.executeIntent(PlaybackAction.NEXT)
                },
                onVoiceTrigger = {
                    startActivity(
                        Intent(this, VoiceHeadsetTriggerActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    )
                }
            )
        ) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        voiceStateJob?.cancel()
        if (voiceRecognizerDelegate.isInitialized()) voiceRecognizer.destroy()
        if (ttsSpeakerDelegate.isInitialized()) ttsSpeaker.shutdown()
        super.onDestroy()
    }

    private fun requiredAudioPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    private fun beginVoiceListening(
        recognizer: VoiceCommandRecognizer,
        speaker: TtsFeedbackSpeaker,
        wasPlaying: Boolean,
        languageTag: String,
        onPlaybackCaptured: (Boolean) -> Unit
    ) {
        speaker.stop()
        onPlaybackCaptured(wasPlaying)
        if (wasPlaying) viewModel.executeIntent(PlaybackAction.PAUSE)
        lifecycleScope.launch {
            if (wasPlaying) kotlinx.coroutines.delay(150L)
            recognizer.startListening(languageTag)
        }
    }

}

@androidx.compose.runtime.Composable
private fun TrackPreview(track: TrackEntity, isActive: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (isActive) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
            .padding(horizontal = 8.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("ID ${track.id} · ${track.title}", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(formatDuration(track.durationMs), style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(2.dp))
    }
}


