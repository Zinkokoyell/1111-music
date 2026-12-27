package com.zerowaste.music.domain.tier2

import com.zerowaste.music.core.db.TrackEntity

data class Tier2Candidate(
    val track: TrackEntity,
    val score: Double,
    val source: String
)
