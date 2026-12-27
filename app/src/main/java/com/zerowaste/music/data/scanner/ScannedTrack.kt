package com.zerowaste.music.data.scanner

data class ScannedTrack(
    val mediaStoreId: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val contentUri: String,
    val normalizedTitle: String,
    val normalizedArtist: String
)
