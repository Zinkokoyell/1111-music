package com.zerowaste.music.domain.tier1

sealed interface Tier1Result {
    data class PlaybackIntent(
        val action: PlaybackAction,
        val matchedRule: String
    ) : Tier1Result

    data class PlayTrack(
        val track: TrackSearchRecord,
        val confidence: Double,
        val matchSource: String
    ) : Tier1Result

    data class NeedsSemanticFallback(
        val cleanedQuery: String,
        val bestCandidate: TrackSearchRecord?,
        val bestScore: Double
    ) : Tier1Result
}
