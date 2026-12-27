package com.zerowaste.music.domain.tier1

data class TrackSearchRecord(
    val id: Long,
    val title: String,
    val artist: String,
    val normalizedTitle: String,
    val normalizedArtist: String,
    val aliasKeywords: String
)
