package com.zerowaste.music.core.db

import androidx.compose.runtime.Immutable

@Immutable
data class TrackRowUi(
    val id: Long,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val contentUri: String
)
