package com.zerowaste.music.player

import androidx.media3.common.Player

data class PlaybackUiState(
    val currentTrackId: Long? = null,
    val artworkUri: String? = null,
    val currentMediaId: String? = null,
    val title: String = "",
    val artist: String = "",
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isPlaying: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val shuffleEnabled: Boolean = false,
    val isTemporaryPlaylist: Boolean = false,
    val queueTrackIds: List<Long> = emptyList(),
    val playlistLabel: String? = null,
    val errorMessage: String? = null
)
