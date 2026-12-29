package com.zerowaste.music.player

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.zerowaste.music.core.db.TrackEntity
import com.zerowaste.music.data.online.OnlineMusicRepository
import com.zerowaste.music.data.online.OnlineRadioCurator
import com.zerowaste.music.data.online.OnlineTrack
import com.zerowaste.music.domain.tier1.PlaybackAction
import com.zerowaste.music.domain.tier3.AliasLearningCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ExecutionException

class MusicPlaybackController(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val aliasLearningCoordinator = AliasLearningCoordinator.getInstance(appContext)
    private val onlineRadioCurator = OnlineRadioCurator.create(appContext)
    private val mainExecutor = ContextCompat.getMainExecutor(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val pendingOperations = mutableListOf<(MediaController) -> Unit>()
    private var controller: MediaController? = null
    private val controllerConnected = MutableStateFlow(false)
    private var released = false
    private var positionPollingJob: Job? = null
    private var onlinePrefetchJob: Job? = null
    private var onlineLazyResolveJob: Job? = null
    private var lastPrefetchedSeedKey: String? = null
    private val recentOnlineHistory = ArrayDeque<OnlineTrack>()
    private var activeOnlineTrack: OnlineTrack? = null
    private var onlineCandidateUrls: List<String> = emptyList()
    private var onlineCandidateIndex: Int = 0
    private var onlineSession: Int = 0
    private var onlineRefreshUsed: Boolean = false
    private var onlineRefreshInFlight: Boolean = false
    private var onlineResumedAtMs: Long? = null
    private val mutableUiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = mutableUiState.asStateFlow()
    private val mutableOnlineQueue = MutableStateFlow<List<OnlineTrack>>(emptyList())
    val onlineQueue: StateFlow<List<OnlineTrack>> = mutableOnlineQueue.asStateFlow()
    private val mutableAutoplayEnabled = MutableStateFlow(true)
    val autoplayEnabled: StateFlow<Boolean> = mutableAutoplayEnabled.asStateFlow()
    private val controllerFuture = MediaController.Builder(
        appContext,
        SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
    ).buildAsync()

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            maybeResetOnlineRefresh(player)
            updateUiState()
            updatePositionPolling()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            updateUiState()
            updatePositionPolling()
            val player = controller ?: return
            val onlineTrack = mediaItem?.toOnlineTrack() ?: return
            recordOnlineHistory(onlineTrack)
            if (needsStreamResolve(mediaItem)) {
                resolveLazyOnlineItem(player.currentMediaItemIndex, onlineTrack, autoPlay = true)
            } else {
                maybePrefetchAutoQueue()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            updateUiState()
            updatePositionPolling()
            if (isPlaying) {
                maybePrefetchAutoQueue()
            }
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            updateUiState()
        }

        @OptIn(UnstableApi::class)
        override fun onPlayerError(error: PlaybackException) {
            val currentItem = controller?.currentMediaItem
            val lazyTrack = currentItem?.takeIf(::needsStreamResolve)?.toOnlineTrack()
            if (lazyTrack != null) {
                resolveLazyOnlineItem(
                    controller?.currentMediaItemIndex ?: 0,
                    lazyTrack,
                    autoPlay = true
                )
                return
            }
            val track = activeOnlineTrack
            val mediaId = currentItem?.mediaId
            val httpCode = findHttpResponseCode(error)
            if (track != null && mediaId == onlineMediaId(track)) {
                val resumePositionMs = controller?.currentPosition?.coerceAtLeast(0L) ?: 0L
                val wasPlaying = controller?.playWhenReady == true || controller?.isPlaying == true
                val failedUrl = onlineCandidateUrls.getOrNull(onlineCandidateIndex)
                val diag = OnlineMusicRepository.redactStreamDiagnostics(failedUrl, httpCode)
                val nextIndex = OnlineMusicRepository.nextDistinctClientCandidateIndex(
                    onlineCandidateUrls,
                    onlineCandidateIndex,
                    httpCode
                )
                if (nextIndex != null && nextIndex < MAX_ONLINE_FALLBACK_ATTEMPTS) {
                    onlineCandidateIndex = nextIndex
                    val nextUrl = onlineCandidateUrls[nextIndex]
                    Log.w(
                        ONLINE_LOG_TAG,
                        "Retrying online track candidate ${nextIndex + 1}/${onlineCandidateUrls.size} " +
                            "after code=${error.errorCodeName} $diag"
                    )
                    playOnlineMediaItem(track, nextUrl, resumePositionMs, wasPlaying)
                    return
                }
                val isHttp403 = httpCode == 403 &&
                    error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
                if (isHttp403 && !onlineRefreshUsed && !onlineRefreshInFlight) {
                    onlineRefreshUsed = true
                    onlineRefreshInFlight = true
                    onlineResumedAtMs = null
                    Log.w(
                        ONLINE_LOG_TAG,
                        "Refreshing online stream after http=403 posMs=$resumePositionMs $diag"
                    )
                    refreshOnlineStream(
                        track,
                        resumePositionMs,
                        wasPlaying,
                        error.localizedMessage ?: "Playback failed (${error.errorCodeName})"
                    )
                    return
                }
                val reason = if (httpCode == 403 && onlineCandidateIndex + 1 < onlineCandidateUrls.size) {
                    "fail-fast (same clientParam on remaining candidates)"
                } else {
                    "all ${onlineCandidateUrls.size.coerceAtLeast(1)} candidates failed"
                }
                Log.e(
                    ONLINE_LOG_TAG,
                    "Online playback stopped: $reason code=${error.errorCodeName} $diag"
                )
            }
            mutableUiState.value = mutableUiState.value.copy(
                isPlaying = false,
                errorMessage = error.localizedMessage ?: "Playback failed (${error.errorCodeName})"
            )
        }
    }

    init {
        controllerFuture.addListener({
            if (released) return@addListener
            try {
                val connected = controllerFuture.get()
                controller = connected
                connected.addListener(playerListener)
                updateUiState()
                updatePositionPolling()
                pendingOperations.toList().forEach { it(requireNotNull(controller)) }
                pendingOperations.clear()
                controllerConnected.value = true
            } catch (exception: ExecutionException) {
                mutableUiState.value = mutableUiState.value.copy(
                    errorMessage = exception.cause?.localizedMessage
                        ?: exception.localizedMessage
                        ?: "Unable to connect to the playback service."
                )
            } catch (exception: InterruptedException) {
                Thread.currentThread().interrupt()
                mutableUiState.value = mutableUiState.value.copy(
                    errorMessage = "Playback service connection was interrupted."
                )
            }
        }, mainExecutor)
    }

    fun playTrack(
        target: TrackEntity,
        queue: List<TrackEntity>,
        artworkByTrackId: Map<Long, String> = emptyMap()
    ) {
        clearOnlinePlaybackState()
        val currentTrackId = currentTrackId()
        if (currentTrackId != null && currentTrackId != target.id) {
            notifyFastSkip(currentTrackId, currentPositionMs())
        }
        val items = queue.map { track -> toMediaItem(track, artworkByTrackId[track.id]) }
        val index = queue.indexOfFirst { it.id == target.id }
        require(index >= 0) { "Target track is not present in the playback queue." }
        mutableUiState.value = mutableUiState.value.copy(
            isTemporaryPlaylist = false,
            playlistLabel = null
        )
        val queueIds = queue.map { it.id.toString() }
        runWhenConnected { mediaController ->
            val currentIds = (0 until mediaController.mediaItemCount)
                .map { mediaController.getMediaItemAt(it).mediaId }
            if (queueIds != currentIds) {
                mediaController.setMediaItems(items, index, 0L)
                mediaController.prepare()
            } else {
                mediaController.seekTo(index, 0L)
            }
            mediaController.play()
            updateUiState()
        }
    }

    fun setAutoplayEnabled(enabled: Boolean) {
        mutableAutoplayEnabled.value = enabled
        if (enabled) {
            maybePrefetchAutoQueue()
        } else {
            onlinePrefetchJob?.cancel()
            onlinePrefetchJob = null
        }
    }

    fun playOnlineQueueIndex(index: Int) {
        runWhenConnected { mediaController ->
            if (index !in 0 until mediaController.mediaItemCount) return@runWhenConnected
            val item = mediaController.getMediaItemAt(index)
            val track = item.toOnlineTrack() ?: return@runWhenConnected
            recordOnlineHistory(track)
            if (needsStreamResolve(item)) {
                resolveLazyOnlineItem(index, track, autoPlay = true)
            } else {
                mediaController.seekTo(index, 0L)
                mediaController.play()
                updateUiState()
                maybePrefetchAutoQueue()
            }
        }
    }

    fun playOnlineTrack(track: OnlineTrack, streamUrl: String) {
        clearOnlinePlaybackState()
        recordOnlineHistory(track)
        val primaryUrl = streamUrl.trim()
        val cached = OnlineMusicRepository.getCachedCandidates(track.url)
        val ordered = (listOf(primaryUrl) + cached)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_ONLINE_FALLBACK_ATTEMPTS)
        activeOnlineTrack = track
        onlineCandidateUrls = ordered
        onlineCandidateIndex = 0
        playOnlineMediaItem(
            track = track,
            streamUrl = ordered.firstOrNull() ?: primaryUrl,
            replaceQueue = true
        )
    }

    private fun onlineMediaId(track: OnlineTrack): String =
        "${ONLINE_MEDIA_ID_PREFIX}${track.id.ifBlank { track.url }}"

    private fun buildOnlineMediaItem(
        track: OnlineTrack,
        streamUrl: String,
        needsResolve: Boolean
    ): MediaItem {
        val extras = Bundle().apply {
            putString(KEY_ONLINE_ID, track.id)
            putString(KEY_ONLINE_URL, track.url)
            putLong(KEY_ONLINE_DURATION_MS, track.durationMs)
            putBoolean(KEY_IS_ONLINE, true)
            putBoolean(KEY_NEEDS_STREAM_RESOLVE, needsResolve)
        }
        return MediaItem.Builder()
            .setMediaId(onlineMediaId(track))
            .setUri(streamUrl)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setArtworkUri(track.thumbnailUrl?.let(Uri::parse))
                    .setDurationMs(track.durationMs)
                    .setExtras(extras)
                    .build()
            )
            .build()
    }

    private fun needsStreamResolve(item: MediaItem?): Boolean =
        item?.mediaMetadata?.extras?.getBoolean(KEY_NEEDS_STREAM_RESOLVE, false) == true

    private fun recordOnlineHistory(track: OnlineTrack) {
        val key = OnlineRadioCurator.normalizeTrackKey(track.title, track.artist)
        recentOnlineHistory.removeAll { existing ->
            existing.url.equals(track.url, ignoreCase = true) ||
                OnlineRadioCurator.normalizeTrackKey(existing.title, existing.artist) == key
        }
        recentOnlineHistory.addLast(track)
        while (recentOnlineHistory.size > RECENT_ONLINE_HISTORY_LIMIT) {
            recentOnlineHistory.removeFirst()
        }
    }

    private fun maybePrefetchAutoQueue() {
        val mediaController = controller ?: return
        if (released || !mutableAutoplayEnabled.value) return
        if (mediaController.repeatMode == Player.REPEAT_MODE_ONE) return
        if (onlinePrefetchJob?.isActive == true) return
        val count = mediaController.mediaItemCount
        if (count == 0) return
        val currentIndex = mediaController.currentMediaItemIndex
        if (currentIndex != count - 1) return
        val currentItem = mediaController.currentMediaItem ?: return
        val seed = currentItem.toOnlineTrack() ?: return
        val seedKey = "$onlineSession:${currentItem.mediaId}"
        if (lastPrefetchedSeedKey == seedKey) return
        lastPrefetchedSeedKey = seedKey
        val session = onlineSession
        val historySnapshot = recentOnlineHistory.toList()

        Log.w(
            AUTOPLAY_LOG_TAG,
            "prefetch start seed=${seed.artist} - ${seed.title} url=${seed.url.take(60)} session=$session"
        )
        onlinePrefetchJob = scope.launch {
            val curated = try {
                onlineRadioCurator.curate(seed, historySnapshot)
            } catch (e: Exception) {
                Log.e(
                    AUTOPLAY_LOG_TAG,
                    "prefetch failed seed=${seed.artist} - ${seed.title}: ${e.javaClass.simpleName}: ${e.message}",
                    e
                )
                if (lastPrefetchedSeedKey == seedKey) lastPrefetchedSeedKey = null
                emptyList()
            }
            if (curated.isEmpty()) {
                Log.w(AUTOPLAY_LOG_TAG, "prefetch empty curated=0 seed=${seed.artist} - ${seed.title}")
                if (lastPrefetchedSeedKey == seedKey) lastPrefetchedSeedKey = null
                return@launch
            }
            if (released || session != onlineSession || !mutableAutoplayEnabled.value) {
                Log.w(
                    AUTOPLAY_LOG_TAG,
                    "prefetch discarded released=$released sessionMatch=${session == onlineSession} autoplay=${mutableAutoplayEnabled.value}"
                )
                return@launch
            }
            val activeController = controller ?: return@launch
            if (activeController.repeatMode == Player.REPEAT_MODE_ONE) {
                Log.w(AUTOPLAY_LOG_TAG, "prefetch skipped after curate: repeat_one")
                return@launch
            }
            val lastIdx = activeController.mediaItemCount - 1
            if (lastIdx < 0 || activeController.getMediaItemAt(lastIdx).mediaId != currentItem.mediaId) {
                Log.w(
                    AUTOPLAY_LOG_TAG,
                    "prefetch discarded: queue tail changed lastIdx=$lastIdx expected=${currentItem.mediaId}"
                )
                return@launch
            }
            val existingIds = HashSet<String>(activeController.mediaItemCount)
            val existingKeys = HashSet<String>(activeController.mediaItemCount)
            for (i in 0 until activeController.mediaItemCount) {
                val item = activeController.getMediaItemAt(i)
                existingIds += item.mediaId
                item.toOnlineTrack()?.let { existingKeys += OnlineRadioCurator.normalizeTrackKey(it.title, it.artist) }
            }
            val toAppend = curated.filter { track ->
                val id = onlineMediaId(track)
                val normKey = OnlineRadioCurator.normalizeTrackKey(track.title, track.artist)
                id !in existingIds && normKey !in existingKeys
            }.map { track ->
                buildOnlineMediaItem(
                    track = track,
                    streamUrl = LAZY_STREAM_PLACEHOLDER_URI,
                    needsResolve = true
                )
            }
            if (toAppend.isNotEmpty()) {
                activeController.addMediaItems(toAppend)
                updateUiState()
            }
            Log.w(
                AUTOPLAY_LOG_TAG,
                "prefetch done curated=${curated.size} appended=${toAppend.size} queueSize=${mutableOnlineQueue.value.size}"
            )
        }
    }

    private fun resolveLazyOnlineItem(index: Int, track: OnlineTrack, autoPlay: Boolean) {
        if (released) return
        onlineLazyResolveJob?.cancel()
        val session = onlineSession
        val mediaId = onlineMediaId(track)
        activeOnlineTrack = track
        onlineCandidateUrls = emptyList()
        onlineCandidateIndex = 0
        onlineRefreshUsed = false
        onlineRefreshInFlight = false
        onlineResumedAtMs = null
        mutableUiState.value = mutableUiState.value.copy(
            currentMediaId = mediaId,
            artworkUri = track.thumbnailUrl,
            title = track.title,
            artist = track.artist,
            durationMs = track.durationMs,
            errorMessage = null
        )
        controller?.pause()
        onlineLazyResolveJob = scope.launch {
            val candidates = try {
                OnlineMusicRepository.resolveAudioStreamCandidates(track.url)
            } catch (e: Exception) {
                Log.w(ONLINE_LOG_TAG, "Lazy stream resolve failed for ${track.url}: ${e.javaClass.simpleName}")
                emptyList()
            }
            if (released || session != onlineSession) return@launch
            val activeController = controller ?: return@launch
            val targetIndex = findMediaItemIndexById(activeController, mediaId, index) ?: return@launch
            val ordered = candidates
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(MAX_ONLINE_FALLBACK_ATTEMPTS)
            if (ordered.isEmpty()) {
                if (activeController.hasNextMediaItem()) {
                    activeController.seekToNextMediaItem()
                    activeController.play()
                } else {
                    mutableUiState.value = mutableUiState.value.copy(
                        isPlaying = false,
                        errorMessage = "Could not load stream for ${track.title}."
                    )
                }
                return@launch
            }
            onlineCandidateUrls = ordered
            onlineCandidateIndex = 0
            val resolvedItem = buildOnlineMediaItem(track, ordered.first(), needsResolve = false)
            activeController.replaceMediaItem(targetIndex, resolvedItem)
            activeController.seekTo(targetIndex, 0L)
            activeController.prepare()
            if (autoPlay) activeController.play()
            updateUiState()
            maybePrefetchAutoQueue()
        }
    }

    private fun findMediaItemIndexById(player: Player, mediaId: String, hintIndex: Int): Int? {
        if (hintIndex in 0 until player.mediaItemCount &&
            player.getMediaItemAt(hintIndex).mediaId == mediaId
        ) {
            return hintIndex
        }
        for (i in 0 until player.mediaItemCount) {
            if (player.getMediaItemAt(i).mediaId == mediaId) return i
        }
        return null
    }

    private fun playOnlineMediaItem(
        track: OnlineTrack,
        streamUrl: String,
        startPositionMs: Long = 0L,
        autoPlay: Boolean = true,
        replaceQueue: Boolean = false
    ) {
        val mediaId = onlineMediaId(track)
        val item = buildOnlineMediaItem(track, streamUrl, needsResolve = false)
        mutableUiState.value = mutableUiState.value.copy(
            isTemporaryPlaylist = false,
            playlistLabel = null,
            currentMediaId = mediaId,
            artworkUri = track.thumbnailUrl,
            title = track.title,
            artist = track.artist,
            durationMs = track.durationMs,
            errorMessage = null
        )
        runWhenConnected { mediaController ->
            val replaceIndex = if (replaceQueue) {
                null
            } else {
                findMediaItemIndexById(
                    mediaController,
                    mediaId,
                    mediaController.currentMediaItemIndex
                )
            }
            if (replaceIndex != null && mediaController.mediaItemCount > 1) {
                mediaController.replaceMediaItem(replaceIndex, item)
                mediaController.seekTo(replaceIndex, startPositionMs.coerceAtLeast(0L))
            } else {
                mediaController.setMediaItem(item, startPositionMs.coerceAtLeast(0L))
            }
            mediaController.prepare()
            if (autoPlay) mediaController.play()
            updateUiState()
            maybePrefetchAutoQueue()
        }
    }

    private fun refreshOnlineStream(
        track: OnlineTrack,
        resumePositionMs: Long,
        wasPlaying: Boolean,
        failureMessage: String
    ) {
        val session = onlineSession
        scope.launch {
            val fresh = try {
                OnlineMusicRepository.resolveAudioStreamCandidates(track.url, forceRefresh = true)
            } catch (e: Exception) {
                Log.w(
                    ONLINE_LOG_TAG,
                    "Online stream refresh extraction failed: ${e.javaClass.simpleName}"
                )
                null
            }
            if (released || session != onlineSession) return@launch
            onlineRefreshInFlight = false
            val ordered = fresh.orEmpty()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(MAX_ONLINE_FALLBACK_ATTEMPTS)
            if (ordered.isEmpty()) {
                Log.e(
                    ONLINE_LOG_TAG,
                    "Online stream refresh failed after http=403 posMs=$resumePositionMs (final)"
                )
                mutableUiState.value = mutableUiState.value.copy(
                    isPlaying = false,
                    errorMessage = failureMessage
                )
                return@launch
            }
            onlineCandidateUrls = ordered
            onlineCandidateIndex = 0
            onlineResumedAtMs = resumePositionMs
            Log.w(
                ONLINE_LOG_TAG,
                "Online stream refresh succeeded candidates=${ordered.size} posMs=$resumePositionMs"
            )
            playOnlineMediaItem(track, ordered.first(), resumePositionMs, wasPlaying)
        }
    }

    private fun maybeResetOnlineRefresh(player: Player) {
        if (!onlineRefreshUsed) return
        val resumedAt = onlineResumedAtMs ?: return
        if (player.isPlaying &&
            player.currentPosition >= resumedAt + ONLINE_REFRESH_PROGRESS_MS
        ) {
            onlineRefreshUsed = false
            onlineResumedAtMs = null
        }
    }

    fun playTemporaryPlaylist(label: String, tracks: List<TrackEntity>) {
        if (tracks.isEmpty()) return
        clearOnlinePlaybackState()
        val shuffled = tracks.shuffled(kotlin.random.Random(System.currentTimeMillis()))
        val currentTrackId = currentTrackId()
        if (currentTrackId != null && shuffled.first().id != currentTrackId) {
            notifyFastSkip(currentTrackId, currentPositionMs())
        }
        val items = shuffled.map(::toMediaItem)
        mutableUiState.value = mutableUiState.value.copy(
            isTemporaryPlaylist = true,
            playlistLabel = label
        )
        runWhenConnected { mediaController ->
            mediaController.setMediaItems(items, 0, 0L)
            mediaController.prepare()
            mediaController.play()
            updateUiState()
        }
    }

    fun restoreFullLibraryQueue(tracks: List<TrackEntity>) {
        clearOnlinePlaybackState()
        mutableUiState.value = mutableUiState.value.copy(
            isTemporaryPlaylist = false,
            playlistLabel = null
        )
        if (tracks.isEmpty()) return
        val items = tracks.map(::toMediaItem)
        runWhenConnected { mediaController ->
            val currentId = mediaController.currentMediaItem?.mediaId?.toLongOrNull()
            val targetIndex = currentId?.let { id -> tracks.indexOfFirst { it.id == id } }
                ?.takeIf { it >= 0 } ?: 0
            val targetTrackId = tracks[targetIndex].id
            if (currentId != null && targetTrackId != currentId) {
                notifyFastSkip(currentId, mediaController.currentPosition.coerceAtLeast(0L))
            }
            val startPositionMs = if (currentId != null && tracks.getOrNull(targetIndex)?.id == currentId) {
                mediaController.currentPosition.coerceAtLeast(0L)
            } else {
                0L
            }
            val wasPlaying = mediaController.isPlaying
            mediaController.setMediaItems(items, targetIndex, startPositionMs)
            mediaController.prepare()
            if (wasPlaying) mediaController.play()
            updateUiState()
        }
    }

    fun executeIntent(action: PlaybackAction) {
        val currentTrackId = currentTrackId()
        val currentPositionMs = currentPositionMs()
        when (action) {
            PlaybackAction.NEXT, PlaybackAction.PREVIOUS ->
                currentTrackId?.let { notifyFastSkip(it, currentPositionMs) }
            PlaybackAction.PAUSE, PlaybackAction.STOP ->
                if (currentPositionMs < FAST_SKIP_POSITION_MS) {
                    currentTrackId?.let { notifyFastSkip(it, currentPositionMs) }
                }
            else -> Unit
        }
        when (action) {
            PlaybackAction.VOLUME_UP ->
                audioManager.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_RAISE,
                    AudioManager.FLAG_SHOW_UI
                )
            PlaybackAction.VOLUME_DOWN ->
                audioManager.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI
                )
            else -> runWhenConnected { mediaController ->
                when (action) {
                    PlaybackAction.PLAY, PlaybackAction.RESUME -> mediaController.play()
                    PlaybackAction.PAUSE -> mediaController.pause()
                    PlaybackAction.STOP -> {
                        mediaController.pause()
                        mediaController.seekTo(0L)
                    }
                    PlaybackAction.NEXT -> {
                        mediaController.seekToNextMediaItem()
                        mediaController.play()
                    }
                    PlaybackAction.PREVIOUS -> {
                        mediaController.seekToPreviousMediaItem()
                        mediaController.play()
                    }
                    PlaybackAction.VOLUME_UP, PlaybackAction.VOLUME_DOWN -> Unit
                }
                updateUiState()
            }
        }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        runWhenConnected { mediaController ->
            val maxDuration = mediaController.duration.takeIf { it > 0L }
            val target = if (maxDuration != null) clamped.coerceAtMost(maxDuration) else clamped
            mediaController.seekTo(target)
            updateUiState()
        }
    }

    fun cycleRepeatMode() {
        runWhenConnected { mediaController ->
            val nextMode = when (mediaController.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            mediaController.repeatMode = nextMode
            updateUiState()
            if (nextMode != Player.REPEAT_MODE_ONE) {
                maybePrefetchAutoQueue()
            }
        }
    }

    fun toggleShuffle() {
        runWhenConnected { mediaController ->
            mediaController.shuffleModeEnabled = !mediaController.shuffleModeEnabled
            updateUiState()
        }
    }

    suspend fun awaitConnected(timeoutMs: Long = 2_000L): Boolean {
        if (controller != null) return true
        if (released || timeoutMs <= 0L) return false
        return withTimeoutOrNull(timeoutMs) {
            controllerConnected.first { it }
        } ?: (controller != null)
    }

    fun release() {
        released = true
        controllerConnected.value = false
        positionPollingJob?.cancel()
        onlinePrefetchJob?.cancel()
        onlineLazyResolveJob?.cancel()
        controller?.removeListener(playerListener)
        controller = null
        pendingOperations.clear()
        MediaController.releaseFuture(controllerFuture)
        scope.coroutineContext[Job]?.cancel()
    }

    private fun runWhenConnected(operation: (MediaController) -> Unit) {
        val connectedController = controller
        if (connectedController == null) {
            pendingOperations += operation
        } else {
            operation(connectedController)
        }
    }

    private fun toMediaItem(track: TrackEntity, artworkUri: String? = null): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
        artworkUri?.takeIf { it.isNotBlank() }?.let { metadata.setArtworkUri(Uri.parse(it)) }
        return MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setUri(track.contentUri)
            .setMediaMetadata(metadata.build())
            .build()
    }

    private fun updateUiState() {
        val currentController = controller ?: return
        rehydrateFromController(currentController)
        val item = currentController.currentMediaItem
        val mediaId = item?.mediaId
        val currentState = mutableUiState.value
        val onlineTrack = activeOnlineTrack
        mutableUiState.value = currentState.copy(
            currentTrackId = mediaId?.toLongOrNull(),
            currentMediaId = mediaId,
            artworkUri = item?.mediaMetadata?.artworkUri?.toString()
                ?: onlineTrack?.thumbnailUrl
                ?: currentState.artworkUri.takeIf { currentState.currentMediaId == mediaId },
            title = item?.mediaMetadata?.title?.toString()?.takeIf { it.isNotBlank() }
                ?: onlineTrack?.title.orEmpty(),
            artist = item?.mediaMetadata?.artist?.toString()?.takeIf { it.isNotBlank() }
                ?: onlineTrack?.artist.orEmpty(),
            currentPositionMs = currentController.currentPosition.coerceAtLeast(0L),
            durationMs = currentController.duration.takeIf { it > 0L }
                ?: onlineTrack?.durationMs?.takeIf { it > 0L }
                ?: currentState.durationMs.takeIf { currentState.currentMediaId == mediaId }
                ?: 0L,
            isPlaying = currentController.isPlaying,
            repeatMode = currentController.repeatMode,
            shuffleEnabled = currentController.shuffleModeEnabled,
            queueTrackIds = (0 until currentController.mediaItemCount)
                .mapNotNull { currentController.getMediaItemAt(it).mediaId.toLongOrNull() },
            errorMessage = if (currentController.playerError != null) currentState.errorMessage else null
        )
    }

    private fun rehydrateFromController(player: Player) {
        val count = player.mediaItemCount
        val queue = ArrayList<OnlineTrack>(count)
        for (index in 0 until count) {
            val track = player.getMediaItemAt(index).toOnlineTrack()
            if (track != null) queue += track
        }
        mutableOnlineQueue.value = queue
        val active = player.currentMediaItem?.toOnlineTrack()
        if (active == null) {
            resetActiveOnlineTrack()
            return
        }
        val activeMediaId = player.currentMediaItem?.mediaId
        val trackedMediaId = activeOnlineTrack?.let(::onlineMediaId)
        if (trackedMediaId != activeMediaId || activeOnlineTrack?.url?.trim().orEmpty() != active.url.trim()) {
            restoreActiveOnlineTrack(active, player)
        }
    }

    private fun restoreActiveOnlineTrack(track: OnlineTrack, player: Player) {
        val streamUrl = player.currentMediaItem?.localConfiguration?.uri?.toString()?.trim().orEmpty()
        val ordered = (listOf(streamUrl) + OnlineMusicRepository.getCachedCandidates(track.url))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_ONLINE_FALLBACK_ATTEMPTS)
        activeOnlineTrack = track
        onlineCandidateUrls = ordered
        onlineCandidateIndex = ordered.indexOf(streamUrl).coerceAtLeast(0)
        onlineSession += 1
        onlineRefreshUsed = false
        onlineRefreshInFlight = false
        onlineResumedAtMs = null
    }

    private fun resetActiveOnlineTrack() {
        if (activeOnlineTrack == null && onlineCandidateUrls.isEmpty()) return
        activeOnlineTrack = null
        onlineCandidateUrls = emptyList()
        onlineCandidateIndex = 0
        onlineSession += 1
        onlineRefreshUsed = false
        onlineRefreshInFlight = false
        onlineResumedAtMs = null
    }

    private fun MediaItem.toOnlineTrack(): OnlineTrack? {
        val extras = mediaMetadata.extras
        val isOnline = extras?.getBoolean(KEY_IS_ONLINE, false) == true ||
            mediaId.startsWith(ONLINE_MEDIA_ID_PREFIX, ignoreCase = true)
        if (!isOnline) return null
        val fallbackId = mediaId.removePrefix(ONLINE_MEDIA_ID_PREFIX)
        val id = extras?.getString(KEY_ONLINE_ID)?.takeIf { it.isNotBlank() } ?: fallbackId
        val canonicalUrl = extras?.getString(KEY_ONLINE_URL)?.takeIf { it.isNotBlank() }
            ?: fallbackId.takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
            ?: ""
        val durationMs = extras?.getLong(KEY_ONLINE_DURATION_MS, 0L)?.takeIf { it > 0L }
            ?: mediaMetadata.durationMs?.takeIf { it > 0L }
            ?: 0L
        return OnlineTrack(
            id = id,
            url = canonicalUrl,
            title = mediaMetadata.title?.toString().orEmpty(),
            artist = mediaMetadata.artist?.toString().orEmpty(),
            durationMs = durationMs,
            thumbnailUrl = mediaMetadata.artworkUri?.toString()
        )
    }

    private fun updatePositionPolling() {
        if (controller?.isPlaying == true) {
            if (positionPollingJob?.isActive != true) {
                positionPollingJob = scope.launch {
                    while (isActive && controller?.isPlaying == true) {
                        delay(500L)
                        val currentController = controller
                        if (currentController?.isPlaying == true) {
                            maybeResetOnlineRefresh(currentController)
                            updateUiState()
                            val trackId = currentController.currentMediaItem?.mediaId?.toLongOrNull()
                            if (trackId != null) {
                                aliasLearningCoordinator.onPositionTick(
                                    trackId,
                                    currentController.currentPosition.coerceAtLeast(0L),
                                    currentController.duration.coerceAtLeast(0L)
                                )
                            }
                        }
                    }
                }
            }
        } else {
            positionPollingJob?.cancel()
            positionPollingJob = null
            updateUiState()
        }
    }

    private fun currentTrackId(): Long? =
        controller?.currentMediaItem?.mediaId?.toLongOrNull()
            ?: mutableUiState.value.currentTrackId

    private fun currentPositionMs(): Long =
        controller?.currentPosition?.coerceAtLeast(0L)
            ?: mutableUiState.value.currentPositionMs

    private fun notifyFastSkip(trackId: Long, positionMs: Long) {
        scope.launch { aliasLearningCoordinator.onFastSkip(trackId, positionMs) }
    }

    private fun clearOnlinePlaybackState() {
        onlinePrefetchJob?.cancel()
        onlinePrefetchJob = null
        onlineLazyResolveJob?.cancel()
        onlineLazyResolveJob = null
        lastPrefetchedSeedKey = null
        activeOnlineTrack = null
        mutableOnlineQueue.value = emptyList()
        onlineCandidateUrls = emptyList()
        onlineCandidateIndex = 0
        onlineSession += 1
        onlineRefreshUsed = false
        onlineRefreshInFlight = false
        onlineResumedAtMs = null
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

    private companion object {
        const val FAST_SKIP_POSITION_MS = 7_000L
        const val MAX_ONLINE_FALLBACK_ATTEMPTS = 4
        const val ONLINE_REFRESH_PROGRESS_MS = 5_000L
        const val ONLINE_LOG_TAG = "OnlinePlayback"
        const val AUTOPLAY_LOG_TAG = "OnlineAutoplay"
        const val ONLINE_MEDIA_ID_PREFIX = "yt:"
        const val KEY_IS_ONLINE = "is_online"
        const val KEY_ONLINE_ID = "online_id"
        const val KEY_ONLINE_URL = "online_url"
        const val KEY_ONLINE_DURATION_MS = "online_duration_ms"
        const val KEY_NEEDS_STREAM_RESOLVE = "needs_stream_resolve"
        const val LAZY_STREAM_PLACEHOLDER_URI = "about:blank"
        const val RECENT_ONLINE_HISTORY_LIMIT = 30
    }
}
