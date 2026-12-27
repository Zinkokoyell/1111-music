package com.zerowaste.music.domain.tier2

data class Tier2Result(
    val candidates: List<Tier2Candidate>,
    val compactPipePayload: String,
    val topOfflineCandidate: Tier2Candidate?,
    val latencyMs: Long
)
