package com.zerowaste.music.data.online

import androidx.compose.runtime.Immutable

@Immutable
data class OnlineTrack(
    val id: String,
    val url: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val thumbnailUrl: String?
)
