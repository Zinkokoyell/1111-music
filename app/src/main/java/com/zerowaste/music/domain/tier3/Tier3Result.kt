package com.zerowaste.music.domain.tier3

import com.zerowaste.music.core.db.TrackEntity
import com.zerowaste.music.domain.tier1.PlaybackAction
import com.zerowaste.music.domain.tier2.Tier2Result

enum class Tier3Mode {
    SINGLE,
    PLAYLIST
}

data class Tier3ParsedResponse(
    val mode: Tier3Mode,
    val songIds: List<Long>,
    val ttsReply: String,
    val totalTokenCount: Int?
)

sealed interface Tier3ClientResult {
    data class Success(
        val response: Tier3ParsedResponse,
        val latencyMs: Long
    ) : Tier3ClientResult

    data class Failure(
        val reason: String,
        val latencyMs: Long
    ) : Tier3ClientResult
}

sealed interface OrchestratorOutcome {
    val latencyMs: Long

    data class Tier1Playback(
        val action: PlaybackAction,
        val matchedRule: String,
        override val latencyMs: Long
    ) : OrchestratorOutcome

    data class Tier1Track(
        val track: TrackEntity,
        val confidence: Double,
        val matchSource: String,
        override val latencyMs: Long
    ) : OrchestratorOutcome

    data class Tier3SingleTrack(
        val track: TrackEntity,
        val ttsReply: String,
        val totalTokenCount: Int?,
        val aliasCached: Boolean,
        val tier2Result: Tier2Result,
        override val latencyMs: Long
    ) : OrchestratorOutcome

    data class Tier3ShuffledPlaylist(
        val label: String,
        val tracks: List<TrackEntity>,
        val ttsReply: String,
        val totalTokenCount: Int?,
        val tier2Result: Tier2Result,
        override val latencyMs: Long
    ) : OrchestratorOutcome

    data class OfflineFallback(
        val candidate: TrackEntity?,
        val tier2Result: Tier2Result,
        val reason: String,
        val ttsReply: String,
        override val latencyMs: Long
    ) : OrchestratorOutcome
}
