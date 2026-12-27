package com.zerowaste.music.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.util.Log
import android.widget.Toast
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zerowaste.music.core.db.MusicDatabase
import com.zerowaste.music.core.db.TrackDao
import com.zerowaste.music.core.db.TrackEntity
import com.zerowaste.music.data.online.OnlineMusicRepository
import com.zerowaste.music.domain.tier1.PlaybackAction
import com.zerowaste.music.domain.tier1.Tier1Result
import com.zerowaste.music.domain.tier1.Tier1Router
import com.zerowaste.music.domain.tier1.VoiceOnlineRouter
import com.zerowaste.music.domain.tier1.VoiceRouteDecision
import com.zerowaste.music.domain.tier2.MediaPipeTextEmbeddingProvider
import com.zerowaste.music.domain.tier2.Tier2PreFilter
import com.zerowaste.music.domain.tier3.ApiKeyStore
import com.zerowaste.music.domain.tier3.GeminiTier3Client
import com.zerowaste.music.domain.tier3.HybridMusicOrchestrator
import com.zerowaste.music.domain.tier3.OrchestratorOutcome
import com.zerowaste.music.player.MusicPlaybackController
import com.zerowaste.music.ui.theme.LiquidGlassTheme
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class VoiceHeadsetTriggerActivity : ComponentActivity() {
    private lateinit var playbackController: MusicPlaybackController
    private lateinit var voiceRecognizer: VoiceCommandRecognizer
    private lateinit var ttsSpeaker: TtsFeedbackSpeaker
    private lateinit var voiceSettingsStore: VoiceSettingsStore
    private lateinit var trackDao: TrackDao
    private lateinit var embeddingProvider: MediaPipeTextEmbeddingProvider
    private lateinit var orchestrator: HybridMusicOrchestrator
    private lateinit var audioPermissionLauncher: androidx.activity.result.ActivityResultLauncher<String>
    private var wakeLock: PowerManager.WakeLock? = null
    private var wasPlayingBeforeListen = false
    private var completionHandled = false
    private var submitted = false
    private var lastPartialText = ""
    private var partialWatchdogJob: Job? = null
    private var noSpeechGuardrailJob: Job? = null
    private var hardSafetyTimeoutJob: Job? = null
    private var setupJob: Job? = null
    private var submissionJob: Job? = null
    private var onlineResolveJob: Job? = null
    private var languageTag = VoiceSettingsStore.DEFAULT_LANGUAGE_TAG
    private var ttsEnabled = false
    private var resolvingQuery by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setTurnScreenOn(true)
            setShowWhenLocked(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        Log.d(TAG, "Voice trigger started")
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "ZeroWaste:ScreenOffVoiceTrigger"
        ).apply {
            setReferenceCounted(false)
            acquire(WAKE_LOCK_TIMEOUT_MS)
        }
        hardSafetyTimeoutJob = lifecycleScope.launch {
            delay(HARD_SAFETY_TIMEOUT_MS)
            if (!submitted && !isFinishing) cancelAndExit()
        }
        initializeComponents()
        audioPermissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) lifecycleScope.launch { listenForCommand() }
            else lifecycleScope.launch { finishWithError("Microphone permission is required.") }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                cancelAndExit()
            }
        })
        setContent {
            val voiceState by voiceRecognizer.state.collectAsState()
            val partialText = (voiceState as? VoiceUiState.Listening)?.partialText?.trim().orEmpty()
            var lastPartial by remember { mutableStateOf("") }
            LaunchedEffect(partialText) {
                partialWatchdogJob?.cancel()
                partialWatchdogJob = null
                if (partialText.isNotBlank() && partialText != lastPartial && !submitted) {
                    lastPartial = partialText
                    lastPartialText = partialText
                    partialWatchdogJob = lifecycleScope.launch {
                        delay(PARTIAL_TEXT_WATCHDOG_MS)
                        submitQuery(partialText)
                    }
                }

            }
            LaunchedEffect(voiceState) {
                if (voiceState is VoiceUiState.Result) {
                    submitQuery((voiceState as VoiceUiState.Result).transcript)
                }
            }
            LiquidGlassTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.50f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { cancelAndExit() },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    val listeningState = voiceState as? VoiceUiState.Listening
                    val isResolving = resolvingQuery != null
                    val isError = voiceState is VoiceUiState.Error
                    val smoothedRms by animateFloatAsState(
                        targetValue = listeningState?.rmsLevel?.coerceIn(0f, 1f) ?: 0f,
                        animationSpec = spring(stiffness = 180f),
                        label = "voice-rms"
                    )
                    val status = when {
                        isResolving -> "Resolving..."
                        listeningState != null -> "Listening · $languageTag"
                        isError -> (voiceState as VoiceUiState.Error).message
                        else -> "Voice · $languageTag"
                    }
                    val transcript = resolvingQuery?.let { "“$it”" }
                        ?: when (val state = voiceState) {
                            is VoiceUiState.Listening ->
                                state.partialText.ifBlank { "Speak now…" }
                            is VoiceUiState.Error -> ""
                            is VoiceUiState.Result -> state.transcript
                            VoiceUiState.Idle -> "Starting voice recognition…"
                        }

                    VoiceBezelGlow(
                        modifier = Modifier.fillMaxSize(),
                        rmsLevel = smoothedRms,
                        isResolving = isResolving,
                        isError = isError
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .padding(bottom = 28.dp),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = status,
                                    color = if (isError) Color(0xFFFFB17A)
                                        else Color.White.copy(alpha = 0.62f),
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (transcript.isNotBlank()) {
                                    Text(
                                        text = transcript,
                                        color = Color.White,
                                        style = MaterialTheme.typography.bodyLarge.copy(
                                            shadow = Shadow(
                                                color = Color.Black.copy(alpha = 0.85f),
                                                offset = Offset(0f, 2f),
                                                blurRadius = 8f
                                            )
                                        ),
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 5.dp)
                                    )
                                }
                            }
                            VoiceReactiveOrb(
                                modifier = Modifier
                                    .size(88.dp)
                                    .clickable(
                                        interactionSource = remember {
                                            MutableInteractionSource()
                                        },
                                        indication = null,
                                        onClickLabel = "Submit voice command",
                                        role = androidx.compose.ui.semantics.Role.Button
                                    ) {
                                        val targetQuery = (voiceState as? VoiceUiState.Result)
                                            ?.transcript
                                            ?: partialText.ifBlank { lastPartial }
                                        submitQuery(targetQuery)
                                    },
                                rmsLevel = smoothedRms,
                                isResolving = isResolving,
                                isError = isError
                            )
                        }
                    }
                }

            }
        }

        setupJob = lifecycleScope.launch {
            playbackController.awaitConnected(PLAYBACK_CONNECT_TIMEOUT_MS)
            wasPlayingBeforeListen = playbackController.uiState.value.isPlaying
            if (wasPlayingBeforeListen) {
                playbackController.executeIntent(PlaybackAction.PAUSE)
                delay(PAUSE_SETTLE_DELAY_MS)
            }
            if (ContextCompat.checkSelfPermission(
                    this@VoiceHeadsetTriggerActivity,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                listenForCommand()
            } else {
                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    override fun onDestroy() {
        onlineResolveJob?.cancel()
        partialWatchdogJob?.cancel()
        noSpeechGuardrailJob?.cancel()
        hardSafetyTimeoutJob?.cancel()
        releaseWakeLock()
        if (!completionHandled && !submitted && lastPartialText.isBlank() &&
            wasPlayingBeforeListen && ::playbackController.isInitialized &&
            VoiceResumePolicy.shouldResumeAfterVoice(wasPlayingBeforeListen, null, true)
        ) {
            playbackController.executeIntent(PlaybackAction.RESUME)
        }
        if (::voiceRecognizer.isInitialized) voiceRecognizer.destroy()
        if (::ttsSpeaker.isInitialized) ttsSpeaker.shutdown()
        if (::embeddingProvider.isInitialized) embeddingProvider.close()
        if (::playbackController.isInitialized) playbackController.release()
        super.onDestroy()
    }

    private fun initializeComponents() {
        voiceSettingsStore = VoiceSettingsStore(this)
        languageTag = voiceSettingsStore.languageTag
        ttsEnabled = voiceSettingsStore.ttsEnabled
        trackDao = MusicDatabase.getInstance(this).trackDao()
        playbackController = MusicPlaybackController(this)
        voiceRecognizer = VoiceCommandRecognizer(this)
        ttsSpeaker = TtsFeedbackSpeaker(this)
        embeddingProvider = MediaPipeTextEmbeddingProvider(this)
        val tier1Router = Tier1Router(
            ftsSearch = trackDao::safeSearchFts,
            allSearchRecords = trackDao::getAllSearchRecords
        )
        orchestrator = HybridMusicOrchestrator(
            tier1Router = tier1Router,
            tier2PreFilter = Tier2PreFilter(trackDao, embeddingProvider),
            tier3Client = GeminiTier3Client(),
            apiKeyStore = ApiKeyStore(this),
            trackDao = trackDao
        )
    }

    private suspend fun listenForCommand() {
        playEarphoneCueAndRelease()
        voiceRecognizer.startListening(languageTag)
        noSpeechGuardrailJob = lifecycleScope.launch {
            delay(NO_SPEECH_GUARDRAIL_MS)
            if (lastPartialText.isBlank() && !submitted && !completionHandled) {
                Log.d(TAG, "No speech detected before guardrail")
                voiceRecognizer.cancel()
                finishWithError("No speech was heard.")
            }
        }
        val state = try {
            withTimeoutOrNull(SPEECH_TIMEOUT_MS) {
                voiceRecognizer.state.first { newState ->
                    newState is VoiceUiState.Result || newState is VoiceUiState.Error
                }
            }
        } finally {
            noSpeechGuardrailJob?.cancel()
            noSpeechGuardrailJob = null
        }
        if (submitted || completionHandled) return
        when (state) {
            is VoiceUiState.Result -> submitQuery(state.transcript)
            is VoiceUiState.Error -> handleSpeechFailure(state.message)
            else -> {
                Log.d(TAG, "Speech input timed out")
                voiceRecognizer.cancel()
                handleSpeechFailure("Voice command timed out.")
            }
        }
    }

    private fun submitQuery(targetQuery: String) {
        onlineResolveJob?.cancel()
        onlineResolveJob = null
        if (submitted || completionHandled || isFinishing) return
        submitted = true
        lastPartialText = targetQuery.trim()
        partialWatchdogJob?.cancel()
        noSpeechGuardrailJob?.cancel()
        submissionJob = lifecycleScope.launch { routeAndExecute(lastPartialText) }
    }

    private suspend fun handleSpeechFailure(message: String) {
        if (submitted || completionHandled) return
        if (lastPartialText.isNotBlank()) {
            submitQuery(lastPartialText)
        } else {
            finishWithError(message)
        }
    }

    private fun cancelAndExit() {
        if (isFinishing) return
        submitted = true
        completionHandled = true
        partialWatchdogJob?.cancel()
        noSpeechGuardrailJob?.cancel()
        hardSafetyTimeoutJob?.cancel()
        setupJob?.cancel()
        submissionJob?.cancel()
        onlineResolveJob?.cancel()
        if (::voiceRecognizer.isInitialized) voiceRecognizer.cancel()
        if (::playbackController.isInitialized &&
            VoiceResumePolicy.shouldResumeAfterVoice(wasPlayingBeforeListen, null, true)
        ) {
            playbackController.executeIntent(PlaybackAction.RESUME)
        }
        resolvingQuery = null
        releaseWakeLock()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        finish()
    }

    private suspend fun routeAndExecute(query: String) {
        resolvingQuery = query
        try {
            voiceRecognizer.stopListening()
            if (query.isBlank()) {
                speakFeedback("Please say a song name.")
                finishWithError("No speech was recognized.")
                return
            }
            val explicitRoute = VoiceOnlineRouter.route(
                query,
                hasConfidentLocalMatch = true,
                isNetworkAvailable = isNetworkAvailable()
            )
            if (handleOnlineRoute(explicitRoute)) return

            val outcome = orchestrator.resolve(query)
            Log.d(TAG, "Orchestrator outcome: ${outcome.javaClass.simpleName}")
            if (!hasConfidentLocalMatch(outcome)) {
                val fallbackRoute = VoiceOnlineRouter.route(
                    query,
                    hasConfidentLocalMatch = false,
                    isNetworkAvailable = isNetworkAvailable()
                )
                if (handleOnlineRoute(fallbackRoute)) return
            }
            val connected = withTimeoutOrNull(SERVICE_CONNECT_TIMEOUT_MS) {
                playbackController.awaitConnected(SERVICE_CONNECT_TIMEOUT_MS)
            } == true
            if (!connected) {
                resolvingQuery = null
                speakFeedback("Playback service timed out.")
                delay(TTS_FINISH_DELAY_MS)
                finishWithError(
                    "Unable to connect to the playback service.",
                    speechFailedOrCancelled = false
                )
                return
            }
            when (outcome) {
                is OrchestratorOutcome.Tier1Playback ->
                    playbackController.executeIntent(outcome.action)
                is OrchestratorOutcome.Tier1Track ->
                    playTrack(outcome.track)
                is OrchestratorOutcome.Tier3SingleTrack ->
                    playTrack(outcome.track)
                is OrchestratorOutcome.Tier3ShuffledPlaylist ->
                    playbackController.playTemporaryPlaylist(outcome.label, outcome.tracks)
                is OrchestratorOutcome.OfflineFallback ->
                    outcome.candidate?.let { playTrack(it) }
            }
            VoiceCommandSyncBus.publish(query, outcome, System.currentTimeMillis())

            val resumeResult = when (outcome) {
                is OrchestratorOutcome.Tier1Playback ->
                    Tier1Result.PlaybackIntent(outcome.action, outcome.matchedRule)
                is OrchestratorOutcome.OfflineFallback ->
                    if (outcome.candidate == null) {
                        Tier1Result.NeedsSemanticFallback(query, null, 0.0)
                    } else {
                        null
                    }
                else -> null
            }
            if (VoiceResumePolicy.shouldResumeAfterVoice(
                    wasPlayingBeforeListen,
                    resumeResult,
                    false
                )
            ) {
                playbackController.executeIntent(PlaybackAction.RESUME)
            }

            val reply = outcomeReply(outcome)
            if (ttsEnabled && reply.isNotBlank()) {
                ttsSpeaker.speak(reply, languageTag)
                delay(TTS_FINISH_DELAY_MS)
            }
            delay(BINDER_FLUSH_DELAY_MS)
            complete()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            speakFeedback("Unable to process the voice command.")
            finishWithError(
                exception.localizedMessage ?: "Unable to process the voice command.",
                speechFailedOrCancelled = false
            )
        } finally {
            resolvingQuery = null
        }
    }

    private fun hasConfidentLocalMatch(outcome: OrchestratorOutcome): Boolean = when (outcome) {
        is OrchestratorOutcome.Tier1Playback,
        is OrchestratorOutcome.Tier1Track,
        is OrchestratorOutcome.Tier3SingleTrack,
        is OrchestratorOutcome.Tier3ShuffledPlaylist -> true
        is OrchestratorOutcome.OfflineFallback -> outcome.candidate != null
    }

    private suspend fun handleOnlineRoute(decision: VoiceRouteDecision): Boolean = when (decision) {
        is VoiceRouteDecision.PlayOnline -> {
            playOnlineQuery(decision.query)
            true
        }
        is VoiceRouteDecision.NoMatchOffline -> {
            speakFeedback("You're offline, so I can't search online.")
            delay(TTS_FINISH_DELAY_MS)
            complete()
            true
        }
        VoiceRouteDecision.PlayLocal -> false
    }

    private suspend fun playOnlineQuery(query: String) {
        val job = lifecycleScope.launch(start = CoroutineStart.LAZY) {
            try {
                speakFeedback("Searching online.")
                val resolved = withTimeoutOrNull(ONLINE_RESOLVE_TIMEOUT_MS) {
                    val track = OnlineMusicRepository.search(query).firstOrNull()
                        ?: return@withTimeoutOrNull Result.success(null)
                    Result.success(track to OnlineMusicRepository.resolveAudioStreamUrl(track.url))
                }
                if (resolved == null) {
                    resolvingQuery = null
                    speakFeedback("Online search timed out.")
                    delay(TTS_FINISH_DELAY_MS)
                    complete()
                    return@launch
                }
                val trackAndStream = resolved.getOrNull()
                if (trackAndStream == null) {
                    resolvingQuery = null
                    speakFeedback("No online tracks found.")
                    delay(TTS_FINISH_DELAY_MS)
                    complete()
                    return@launch
                }
                val (track, streamUrl) = trackAndStream
                val connected = withTimeoutOrNull(SERVICE_CONNECT_TIMEOUT_MS) {
                    playbackController.awaitConnected(SERVICE_CONNECT_TIMEOUT_MS)
                } == true
                if (!connected) {
                    resolvingQuery = null
                    speakFeedback("Playback service timed out.")
                    delay(TTS_FINISH_DELAY_MS)
                    finishWithError(
                        "Unable to connect to the playback service.",
                        speechFailedOrCancelled = false
                    )
                    return@launch
                }
                playbackController.playOnlineTrack(track, streamUrl)
                speakFeedback("Playing online.")
                delay(TTS_FINISH_DELAY_MS)
                delay(BINDER_FLUSH_DELAY_MS)
                complete()
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                speakFeedback("Couldn't play online right now.")
                delay(TTS_FINISH_DELAY_MS)
                finishWithError(
                    exception.localizedMessage ?: "Unable to play online music.",
                    speechFailedOrCancelled = false
                )
            } finally {
                resolvingQuery = null
            }
        }
        onlineResolveJob = job
        try {
            job.start()
            job.join()
        } finally {
            if (onlineResolveJob === job) onlineResolveJob = null
            resolvingQuery = null
        }
    }

    private fun speakFeedback(message: String) {
        if (ttsEnabled && ::ttsSpeaker.isInitialized) {
            ttsSpeaker.speak(message, languageTag)
        }
    }

    private fun isNetworkAvailable(): Boolean = try {
        val connectivityManager =
            getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    } catch (exception: SecurityException) {
        Log.w(TAG, "Unable to check network availability", exception)
        false
    }

    private suspend fun playTrack(target: TrackEntity) {
        val queue = trackDao.getAllForEmbedding()
            .sortedBy { it.title.lowercase(Locale.ROOT) }
        val playbackQueue = if (queue.any { it.id == target.id }) {
            queue
        } else {
            (queue + target).sortedBy { it.title.lowercase(Locale.ROOT) }
        }
        playbackController.playTrack(target, playbackQueue)
    }

    private suspend fun finishWithError(
        message: String?,
        speechFailedOrCancelled: Boolean = true
    ) {
        if (completionHandled) return
        submitted = true
        if (message != null) Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        partialWatchdogJob?.cancel()
        noSpeechGuardrailJob?.cancel()
        resolvingQuery = null
        if (speechFailedOrCancelled && lastPartialText.isBlank() &&
            VoiceResumePolicy.shouldResumeAfterVoice(wasPlayingBeforeListen, null, true) &&
            playbackController.awaitConnected(PLAYBACK_CONNECT_TIMEOUT_MS)
        ) {
            playbackController.executeIntent(PlaybackAction.RESUME)
            delay(BINDER_FLUSH_DELAY_MS)
        }
        complete()
    }

    private fun complete() {
        partialWatchdogJob?.cancel()
        noSpeechGuardrailJob?.cancel()
        hardSafetyTimeoutJob?.cancel()
        resolvingQuery = null
        completionHandled = true
        releaseWakeLock()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        finish()
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun outcomeReply(outcome: OrchestratorOutcome): String = when (outcome) {
        is OrchestratorOutcome.Tier1Playback ->
            "Okay, ${outcome.action.name.lowercase(Locale.ROOT).replace('_', ' ')}."
        is OrchestratorOutcome.Tier1Track -> ""
        is OrchestratorOutcome.Tier3SingleTrack -> outcome.ttsReply
        is OrchestratorOutcome.Tier3ShuffledPlaylist -> outcome.ttsReply
        is OrchestratorOutcome.OfflineFallback -> outcome.ttsReply
    }

    private suspend fun playEarphoneCueAndRelease() {
        var cue: ToneGenerator? = null
        try {
            cue = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
            cue.startTone(ToneGenerator.TONE_PROP_BEEP, BEEP_DURATION_MS)
            delay(BEEP_RELEASE_DELAY_MS)
        } catch (exception: RuntimeException) {
            Toast.makeText(this, "Unable to play the voice cue.", Toast.LENGTH_SHORT).show()
        } finally {
            cue?.release()
        }
    }

    companion object {
        const val EXTRA_TTS_ENABLED = "com.zerowaste.music.extra.TTS_ENABLED"
        private const val TAG = "VoiceHeadsetTrigger"
        private const val BEEP_DURATION_MS = 150
        private const val BEEP_RELEASE_DELAY_MS = 180L
        private const val PAUSE_SETTLE_DELAY_MS = 150L
        private const val PLAYBACK_CONNECT_TIMEOUT_MS = 2_000L
        private const val SERVICE_CONNECT_TIMEOUT_MS = 5_000L
        private const val ONLINE_RESOLVE_TIMEOUT_MS = 18_000L
        private const val HARD_SAFETY_TIMEOUT_MS = 15_000L
        private const val WAKE_LOCK_TIMEOUT_MS = 15_000L
        private const val NO_SPEECH_GUARDRAIL_MS = 10_000L
        private const val SPEECH_TIMEOUT_MS = 20_000L
        private const val PARTIAL_TEXT_WATCHDOG_MS = 2_500L
        private const val BINDER_FLUSH_DELAY_MS = 150L
        private const val TTS_FINISH_DELAY_MS = 2_000L
    }
}

@Composable
private fun VoiceBezelGlow(
    modifier: Modifier,
    rmsLevel: Float,
    isResolving: Boolean,
    isError: Boolean
) {
    val transition = rememberInfiniteTransition(label = "voice-bezel")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isResolving) 6_000 else 10_000),
            repeatMode = RepeatMode.Restart
        ),
        label = "voice-bezel-phase"
    )
    val glowAlpha = when {
        isError -> 0.42f
        isResolving -> 0.24f + (0.5f + 0.5f * kotlin.math.sin(phase * 2f * Math.PI).toFloat()) * 0.16f
        else -> 0.12f + rmsLevel * 0.48f
    }
    val palette = if (isError) {
        listOf(Color(0xFFFB923C), Color(0xFFEF4444), Color(0xFFFFB45F))
    } else {
        listOf(
            Color(0xFF38BDF8),
            Color(0xFF60A5FA),
            Color(0xFFA855F7),
            Color(0xFFEC4899),
            Color(0xFFFB923C)
        )
    }
    val colors = shiftedColors(palette, if (isError) phase * 0.15f else phase)
    Canvas(modifier = modifier) {
        val feather = 44.dp.toPx()
        val topColor = colors.first().copy(alpha = glowAlpha * 0.30f)
        val bottomColor = colors.last().copy(alpha = glowAlpha * 0.27f)
        val leftColor = colors[1].copy(alpha = glowAlpha * 0.26f)
        val rightColor = colors[3].copy(alpha = glowAlpha * 0.28f)
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(topColor, Color.Transparent),
                startY = 0f,
                endY = feather
            ),
            size = Size(size.width, feather)
        )
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, bottomColor),
                startY = size.height - feather,
                endY = size.height
            ),
            topLeft = Offset(0f, size.height - feather),
            size = Size(size.width, feather)
        )
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(leftColor, Color.Transparent),
                startX = 0f,
                endX = feather
            ),
            size = Size(feather, size.height)
        )
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, rightColor),
                startX = size.width - feather,
                endX = size.width
            ),
            topLeft = Offset(size.width - feather, 0f),
            size = Size(feather, size.height)
        )

        val topGradient = Brush.linearGradient(colors, start = Offset(0f, 0f), end = Offset(size.width, 0f))
        val bottomGradient = Brush.linearGradient(colors.reversed(), start = Offset(0f, 0f), end = Offset(size.width, 0f))
        val leftGradient = Brush.linearGradient(colors, start = Offset(0f, 0f), end = Offset(0f, size.height))
        val rightGradient = Brush.linearGradient(colors.reversed(), start = Offset(0f, 0f), end = Offset(0f, size.height))
        val inset = 7.dp.toPx()
        val thicknessScale = if (isError) 1f else 1f + rmsLevel * 0.45f
        val strokes = listOf(
            14.dp.toPx() * thicknessScale to 0.13f,
            7.dp.toPx() * thicknessScale to 0.24f,
            1.4.dp.toPx() * thicknessScale to 0.90f
        )
        strokes.forEach { (width, alpha) ->
            val layerAlpha = glowAlpha * alpha
            drawLine(topGradient, Offset(0f, inset), Offset(size.width, inset), width, alpha = layerAlpha)
            drawLine(
                bottomGradient,
                Offset(0f, size.height - inset),
                Offset(size.width, size.height - inset),
                width,
                alpha = layerAlpha
            )
            drawLine(leftGradient, Offset(inset, 0f), Offset(inset, size.height), width, alpha = layerAlpha)
            drawLine(
                rightGradient,
                Offset(size.width - inset, 0f),
                Offset(size.width - inset, size.height),
                width,
                alpha = layerAlpha
            )
        }
    }
}

@Composable
private fun VoiceReactiveOrb(
    modifier: Modifier,
    rmsLevel: Float,
    isResolving: Boolean,
    isError: Boolean
) {
    val transition = rememberInfiniteTransition(label = "voice-orb")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isResolving) 5_000 else 9_000),
            repeatMode = RepeatMode.Restart
        ),
        label = "voice-orb-phase"
    )
    val pulse by animateFloatAsState(
        targetValue = when {
            isError -> 0.18f
            isResolving -> 0.22f + 0.08f * kotlin.math.sin(phase * 2f * Math.PI).toFloat()
            else -> rmsLevel
        },
        animationSpec = spring(stiffness = 140f),
        label = "voice-orb-pulse"
    )
    val orbColors = when {
        isError -> listOf(
            Color(0xFFFF667D),
            Color(0xFFFB923C),
            Color(0xFFFFB45F),
            Color(0xFFEF4444)
        )
        else -> shiftedColors(
            listOf(
                Color(0xFF38BDF8),
                Color(0xFF60A5FA),
                Color(0xFFA855F7),
                Color(0xFFEC4899),
                Color(0xFFFB923C)
            ),
            phase
        )
    }
    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension / 2f
        val pulseAmount = pulse.coerceIn(0f, 1f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    orbColors[1].copy(alpha = 0.0f),
                    orbColors[1].copy(alpha = 0.08f + pulseAmount * 0.10f),
                    orbColors[3].copy(alpha = 0.18f + pulseAmount * 0.25f),
                    Color.Transparent
                ),
                center = center,
                radius = radius
            ),
            radius = radius,
            center = center
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF0A0D14),
                    Color(0xFF101522),
                    Color(0xFF05070B)
                ),
                center = Offset(center.x - radius * 0.22f, center.y - radius * 0.28f),
                radius = radius * 0.95f
            ),
            radius = radius * 0.75f,
            center = center
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.60f),
            radius = radius * 0.75f,
            center = center,
            style = Stroke(width = 0.8.dp.toPx())
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                center = Offset(center.x - radius * 0.23f, center.y - radius * 0.38f),
                radius = radius * 0.68f
            ),
            radius = radius * 0.68f,
            center = Offset(center.x - radius * 0.10f, center.y - radius * 0.12f)
        )

        val unit = size.minDimension * 0.0058f
        val origin = Offset(center.x - unit * 50f, center.y - unit * 50f)
        val emblem = Path().apply {
            moveTo(31f, 70f)
            cubicTo(24f, 74f, 20f, 68f, 24f, 61f)
            cubicTo(28f, 54f, 39f, 50f, 48f, 47f)
            cubicTo(60f, 44f, 72f, 47f, 76f, 38f)
            cubicTo(81f, 28f, 73f, 18f, 59f, 18f)
            cubicTo(46f, 18f, 36f, 23f, 35f, 32f)
            cubicTo(33f, 42f, 45f, 46f, 58f, 49f)
            cubicTo(69f, 52f, 74f, 60f, 77f, 69f)
            cubicTo(79f, 75f, 82f, 80f, 87f, 83f)
        }.apply {
            translate(origin)
        }
        val ribbonBrush = Brush.linearGradient(
            colors = orbColors,
            start = Offset(origin.x + unit * 24f, origin.y + unit * 68f),
            end = Offset(origin.x + unit * 78f, origin.y + unit * 26f)
        )
        drawPath(
            path = emblem,
            brush = ribbonBrush,
            style = Stroke(
                width = 5f * unit,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            ),
            alpha = 0.24f + pulseAmount * 0.25f
        )
        drawPath(
            path = emblem,
            brush = ribbonBrush,
            style = Stroke(
                width = 2.8f * unit,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
        drawPath(
            path = emblem,
            color = Color(0xFFEAF8FF).copy(alpha = 0.78f),
            style = Stroke(
                width = 0.75f * unit,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
        val dotCenter = Offset(origin.x + unit * 90f, origin.y + unit * 77f)
        drawCircle(
            color = orbColors[3].copy(alpha = 0.42f + pulseAmount * 0.25f),
            radius = 5f * unit,
            center = dotCenter
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White, orbColors[1]),
                center = Offset(dotCenter.x - unit, dotCenter.y - unit),
                radius = 4f * unit
            ),
            radius = 2.7f * unit,
            center = dotCenter
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.75f),
            radius = 0.8f * unit,
            center = Offset(dotCenter.x - unit * 0.7f, dotCenter.y - unit * 0.8f)
        )
    }
}

private fun shiftedColors(palette: List<Color>, phase: Float): List<Color> {
    val normalizedPhase = ((phase % 1f) + 1f) % 1f
    val offset = normalizedPhase * palette.size
    return (0..palette.size).map { index ->
        val position = (index + offset) % palette.size
        val start = position.toInt()
        lerp(palette[start], palette[(start + 1) % palette.size], position - start)
    }
}
