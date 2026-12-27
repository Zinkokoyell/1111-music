package com.zerowaste.music.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.SystemClock
import android.view.KeyEvent
import androidx.annotation.OptIn
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.core.content.IntentCompat
import com.zerowaste.music.MainActivity
import com.zerowaste.music.data.online.NewPipeHttpDownloader
import com.zerowaste.music.data.online.OnlineMusicRepository
import com.zerowaste.music.data.stats.ListeningStatsStore
import com.zerowaste.music.player.dsp.EqController
import com.zerowaste.music.voice.VoiceHeadsetTriggerActivity
import com.zerowaste.music.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var fadeJob: Job? = null
    private var fadeInStartedAtMs: Long = -1L
    private var crossfadeMs: Long = 0L
    private var gaplessEnabled: Boolean = true
    private var advancingFromEnd: Boolean = false
    private var statsStore: ListeningStatsStore? = null
    private var playingSinceMs = -1L
    private var lastFlushMs = -1L
    private var checkpointJob: Job? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        statsStore = ListeningStatsStore.getInstance(this)
        val eqProcessor = EqController.getInstance(this).audioProcessor
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(eqProcessor))
                .build()
        }
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(NewPipeHttpDownloader.DEFAULT_USER_AGENT)
            .setConnectTimeoutMs(NewPipeHttpDownloader.CONNECT_TIMEOUT_MS)
            .setReadTimeoutMs(NewPipeHttpDownloader.READ_TIMEOUT_MS)
            .setAllowCrossProtocolRedirects(true)
            .setKeepPostFor302Redirects(true)
        val chunkedHttpDataSourceFactory = ChunkedRangeDataSource.Factory(httpDataSourceFactory)
        val dataSourceFactory = DefaultDataSource.Factory(this, chunkedHttpDataSourceFactory)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 2_000, 4_000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(loadControl)
            .build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true
            )
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_LOCAL)
            addListener(object : Player.Listener {
                private var bufferingStartMs: Long = -1L

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) maybeAdvanceWithGap(this@apply)
                    val scheme = currentMediaItem?.localConfiguration?.uri?.scheme?.lowercase()
                    if (scheme != "http" && scheme != "https") {
                        bufferingStartMs = -1L
                        return
                    }
                    val mediaId = currentMediaItem?.mediaId
                    val posMs = currentPosition.coerceAtLeast(0L)
                    val bufferedAheadMs = (bufferedPosition - currentPosition).coerceAtLeast(0L)
                    when (playbackState) {
                        Player.STATE_BUFFERING -> {
                            if (bufferingStartMs < 0L) {
                                bufferingStartMs = SystemClock.elapsedRealtime()
                                Log.d(
                                    "OnlinePlayback",
                                    "STATE_BUFFERING mediaId=$mediaId posMs=$posMs bufferedAheadMs=$bufferedAheadMs"
                                )
                            }
                        }
                        Player.STATE_READY -> {
                            if (bufferingStartMs >= 0L) {
                                val bufferDurationMs = (SystemClock.elapsedRealtime() - bufferingStartMs).coerceAtLeast(0L)
                                bufferingStartMs = -1L
                                Log.d(
                                    "OnlinePlayback",
                                    "STATE_READY mediaId=$mediaId bufferDurationMs=$bufferDurationMs bufferedAheadMs=$bufferedAheadMs"
                                )
                            }
                        }
                        else -> {
                            bufferingStartMs = -1L
                        }
                    }
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    flushPlayingDelta()
                    WidgetUpdater.updateFromPlayer(this@PlaybackService, this@apply)
                    val fromEnd = advancingFromEnd
                    advancingFromEnd = false
                    val seamless = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                        reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                    if (mediaItem != null && (seamless || (fromEnd && reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK))) {
                        beginFadeIn(this@apply)
                    } else {
                        restartFadeMonitor(this@apply)
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (isPlaying) {
                        startPlayingTracking()
                        launchFadeMonitor(this@apply)
                    } else {
                        flushPlayingDelta()
                        stopPlayingTracking()
                        resetFade(this@apply)
                    }
                    WidgetUpdater.updateFromPlayer(this@PlaybackService, this@apply)
                }

                override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                    WidgetUpdater.updateFromPlayer(this@PlaybackService, this@apply)
                }

                override fun onPlayerError(error: PlaybackException) {
                    advancingFromEnd = false
                    resetFade(this@apply)
                    val mediaId = currentMediaItem?.mediaId
                    val httpCode = findHttpResponseCode(error)
                    val streamUrl = currentMediaItem?.localConfiguration?.uri?.toString()
                    val diag = OnlineMusicRepository.redactStreamDiagnostics(streamUrl, httpCode)
                    Log.e(
                        "OnlinePlayback",
                        "Player error mediaId=$mediaId code=${error.errorCodeName} $diag"
                    )
                }
            })
        }
        PlaybackTransitionSettings.bind(this)
        mainScope.launch {
            PlaybackTransitionSettings.gaplessEnabled.collect { applyGapless(player, it) }
        }
        mainScope.launch {
            PlaybackTransitionSettings.crossfadeSeconds.collect { applyCrossfade(player, it) }
        }
        val launchIntent = Intent(this, MainActivity::class.java)
        val launchPendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(launchPendingIntent)
            .setCallback(object : MediaSession.Callback {
                override fun onMediaButtonEvent(
                    mediaSession: MediaSession,
                    controllerInfo: MediaSession.ControllerInfo,
                    intent: Intent
                ): Boolean {
                    if (intent.action == Intent.ACTION_MEDIA_BUTTON) {
                        val keyEvent = IntentCompat.getParcelableExtra(
                            intent,
                            Intent.EXTRA_KEY_EVENT,
                            KeyEvent::class.java
                        )
                        if (keyEvent != null && HeadsetMediaButtonHandler.handleKeyEvent(
                                event = keyEvent,
                                onSingleClick = {
                                    if (player.isPlaying) player.pause() else player.play()
                                },
                                onDoubleClick = {
                                    player.seekToNextMediaItem()
                                    player.play()
                                },
                                onVoiceTrigger = {
                                    startActivity(
                                        Intent(
                                            this@PlaybackService,
                                            VoiceHeadsetTriggerActivity::class.java
                                        ).addFlags(
                                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                                Intent.FLAG_ACTIVITY_CLEAR_TOP
                                        )
                                    )
                                }
                            )
                        ) {
                            return true
                        }
                    }
                    return super.onMediaButtonEvent(mediaSession, controllerInfo, intent)
                }
            })
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!isPlaybackOngoing) pauseAllPlayersAndStopSelf()
    }

    fun handleWidgetAction(action: String) {
        val player = mediaSession?.player ?: return
        when (action) {
            WidgetUpdater.ACTION_PLAY_PAUSE -> {
                if (player.isPlaying) player.pause() else player.play()
            }
            WidgetUpdater.ACTION_PREV -> {
                if (player.hasPreviousMediaItem()) {
                    player.seekToPreviousMediaItem()
                } else {
                    player.seekTo(0L)
                }
                player.play()
            }
            WidgetUpdater.ACTION_NEXT -> {
                if (player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                }
                player.play()
            }
        }
    }

    private fun applyGapless(player: ExoPlayer, enabled: Boolean) {
        gaplessEnabled = enabled
        advancingFromEnd = false
        player.setPauseAtEndOfMediaItems(!enabled)
    }

    private fun applyCrossfade(player: Player, seconds: Int) {
        crossfadeMs = seconds.coerceAtLeast(0).toLong() * 1000L
        if (crossfadeMs <= 0L) {
            resetFade(player)
        } else if (player.isPlaying) {
            restartFadeMonitor(player)
        }
    }

    private fun maybeAdvanceWithGap(player: Player) {
        if (gaplessEnabled || advancingFromEnd || !player.hasNextMediaItem()) return
        advancingFromEnd = true
        player.seekToNextMediaItem()
        player.play()
    }

    private fun resetFade(player: Player) {
        fadeJob?.cancel()
        fadeJob = null
        fadeInStartedAtMs = -1L
        if (player.volume != 1f) player.volume = 1f
    }

    private fun restartFadeMonitor(player: Player) {
        resetFade(player)
        if (player.isPlaying && crossfadeMs > 0L) launchFadeMonitor(player)
    }

    private fun beginFadeIn(player: Player) {
        resetFade(player)
        if (crossfadeMs <= 0L) return
        player.volume = 0f
        fadeInStartedAtMs = SystemClock.elapsedRealtime()
        if (player.isPlaying) launchFadeMonitor(player)
    }

    private fun launchFadeMonitor(player: Player) {
        fadeJob?.cancel()
        fadeJob = null
        if (crossfadeMs <= 0L) return
        fadeJob = mainScope.launch {
            while (isActive && player.isPlaying) {
                val fadeInStart = fadeInStartedAtMs
                if (fadeInStart >= 0L) {
                    val progress = (SystemClock.elapsedRealtime() - fadeInStart).toFloat() / crossfadeMs
                    if (progress >= 1f) {
                        player.volume = 1f
                        fadeInStartedAtMs = -1L
                    } else {
                        player.volume = progress.coerceIn(0f, 1f)
                    }
                } else {
                    val duration = player.duration
                    val targetVolume = if (duration != C.TIME_UNSET && duration > crossfadeMs * 2 && player.hasNextMediaItem()) {
                        val remainingMs = duration - player.currentPosition
                        if (remainingMs in 0..crossfadeMs) remainingMs.toFloat() / crossfadeMs else 1f
                    } else 1f
                    if (player.volume != targetVolume) player.volume = targetVolume
                }
                delay(FADE_TICK_MS)
            }
        }
    }

    @Synchronized
    private fun startPlayingTracking() {
        if (playingSinceMs >= 0L) return
        val now = SystemClock.elapsedRealtime()
        playingSinceMs = now
        lastFlushMs = now
        checkpointJob = serviceScope.launch {
            while (isActive) {
                delay(STATS_CHECKPOINT_INTERVAL_MS)
                flushPlayingDelta()
            }
        }
    }

    @Synchronized
    private fun stopPlayingTracking() {
        checkpointJob?.cancel()
        checkpointJob = null
        playingSinceMs = -1L
        lastFlushMs = -1L
    }

    @Synchronized
    private fun flushPlayingDelta() {
        val store = statsStore ?: return
        if (playingSinceMs < 0L) return
        val now = SystemClock.elapsedRealtime()
        val deltaMs = (now - lastFlushMs.coerceAtLeast(playingSinceMs))
            .coerceIn(0L, ListeningStatsStore.MAX_DELTA_MS)
        lastFlushMs = now
        if (deltaMs > 0L) store.addListeningTime(deltaMs)
    }

    override fun onDestroy() {
        activeInstance = null
        flushPlayingDelta()
        stopPlayingTracking()
        mediaSession?.player?.let { resetFade(it) }
        mainScope.cancel()
        serviceScope.cancel()
        statsStore = null
        WidgetUpdater.resetToIdle(this)
        mediaSession?.release()
        mediaSession?.player?.release()
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        private const val STATS_CHECKPOINT_INTERVAL_MS = 30_000L
        private const val FADE_TICK_MS = 40L

        @Volatile
        var activeInstance: PlaybackService? = null
            private set
    }

    @OptIn(UnstableApi::class)
    private fun findHttpResponseCode(error: Throwable): Int? {
        var current: Throwable? = error
        val visited = mutableSetOf<Throwable>()
        while (current != null && visited.add(current)) {
            if (current is HttpDataSource.InvalidResponseCodeException) {
                return current.responseCode
            }
            current = current.cause
        }
        return null
    }
}

object PlaybackTransitionSettings {
    const val KEY_GAPLESS_ENABLED = "gapless_enabled"
    const val KEY_CROSSFADE_SECONDS = "crossfade_seconds"
    private const val PREFS_NAME = "playback"
    private val ALLOWED_CROSSFADE_SECONDS = setOf(0, 3, 5)

    private val mutableGaplessEnabled = MutableStateFlow(true)
    val gaplessEnabled: StateFlow<Boolean> = mutableGaplessEnabled.asStateFlow()
    private val mutableCrossfadeSeconds = MutableStateFlow(0)
    val crossfadeSeconds: StateFlow<Int> = mutableCrossfadeSeconds.asStateFlow()

    @Volatile
    private var preferences: SharedPreferences? = null

    @Synchronized
    fun bind(context: Context) {
        if (preferences != null) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        preferences = prefs
        mutableGaplessEnabled.value = prefs.getBoolean(KEY_GAPLESS_ENABLED, true)
        mutableCrossfadeSeconds.value = normalizeCrossfadeSeconds(prefs.getInt(KEY_CROSSFADE_SECONDS, 0))
    }

    fun setGaplessEnabled(enabled: Boolean) {
        mutableGaplessEnabled.value = enabled
        preferences?.edit()?.putBoolean(KEY_GAPLESS_ENABLED, enabled)?.apply()
    }

    fun setCrossfadeSeconds(seconds: Int) {
        val normalized = normalizeCrossfadeSeconds(seconds)
        mutableCrossfadeSeconds.value = normalized
        preferences?.edit()?.putInt(KEY_CROSSFADE_SECONDS, normalized)?.apply()
    }

    fun normalizeCrossfadeSeconds(seconds: Int): Int =
        if (seconds in ALLOWED_CROSSFADE_SECONDS) seconds else 0
}
