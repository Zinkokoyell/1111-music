package com.zerowaste.music.domain.tier3

import com.zerowaste.music.core.db.TrackDao
import com.zerowaste.music.core.db.TrackEntity
import com.zerowaste.music.domain.tier1.Tier1Result
import com.zerowaste.music.domain.tier1.Tier1Router
import com.zerowaste.music.domain.tier2.Tier2PreFilter
import com.zerowaste.music.domain.tier2.Tier2Result

class HybridMusicOrchestrator(
    private val tier1Router: Tier1Router,
    private val tier2PreFilter: Tier2PreFilter,
    private val tier3Client: Tier3RouterClient,
    private val apiKeyProvider: () -> String,
    private val tier3AvailableProvider: () -> Boolean = { apiKeyProvider().isNotBlank() },
    private val getTrackById: suspend (Long) -> TrackEntity?,
    private val appendAlias: suspend (Long, String) -> Boolean
) {
    constructor(
        tier1Router: Tier1Router,
        tier2PreFilter: Tier2PreFilter,
        tier3Client: Tier3RouterClient,
        apiKeyStore: ApiKeyStore,
        trackDao: TrackDao
    ) : this(
        tier1Router = tier1Router,
        tier2PreFilter = tier2PreFilter,
        tier3Client = tier3Client,
        apiKeyProvider = apiKeyStore::getApiKey,
        tier3AvailableProvider = apiKeyStore::isTier3Available,
        getTrackById = trackDao::getById,
        appendAlias = { trackId, query ->
            AliasLearningCoordinator.stagePendingAlias(trackId, query)
        }
    )

    suspend fun resolve(rawQuery: String): OrchestratorOutcome {
        val startedNs = System.nanoTime()
        val trimmedQuery = rawQuery.trim()
        when (val tier1 = tier1Router.route(trimmedQuery)) {
            is Tier1Result.PlaybackIntent -> {
                return OrchestratorOutcome.Tier1Playback(
                    action = tier1.action,
                    matchedRule = tier1.matchedRule,
                    latencyMs = elapsedMs(startedNs)
                )
            }

            is Tier1Result.PlayTrack -> {
                val track = getTrackById(tier1.track.id)
                if (track != null) {
                    return OrchestratorOutcome.Tier1Track(
                        track = track,
                        confidence = tier1.confidence,
                        matchSource = tier1.matchSource,
                        latencyMs = elapsedMs(startedNs)
                    )
                }
                return resolveViaTier2And3(trimmedQuery, startedNs)
            }

            is Tier1Result.NeedsSemanticFallback -> {
                val effectiveQuery = tier1.cleanedQuery.ifBlank { trimmedQuery }
                return resolveViaTier2And3(effectiveQuery, startedNs)
            }
        }
    }

    private suspend fun resolveViaTier2And3(
        effectiveQuery: String,
        startedNs: Long
    ): OrchestratorOutcome {
        val tier2Result = tier2PreFilter.filterTopCandidates(effectiveQuery)
        val topOffline = tier2Result.topOfflineCandidate?.track
        val apiKey = apiKeyProvider().trim()

        if (!tier3AvailableProvider()) {
            return offlineFallback(
                candidate = topOffline,
                tier2Result = tier2Result,
                reason = "Offline Mode (No API key)",
                startedNs = startedNs
            )
        }
        if (tier2Result.candidates.isEmpty()) {
            return offlineFallback(
                candidate = null,
                tier2Result = tier2Result,
                reason = "No candidate tracks",
                startedNs = startedNs
            )
        }

        return when (val clientResult = tier3Client.route(effectiveQuery, tier2Result, apiKey)) {
            is Tier3ClientResult.Failure -> offlineFallback(
                candidate = topOffline,
                tier2Result = tier2Result,
                reason = clientResult.reason,
                startedNs = startedNs
            )

            is Tier3ClientResult.Success -> {
                val candidateById = tier2Result.candidates.associateBy { it.track.id }
                val response = clientResult.response
                when (response.mode) {
                    Tier3Mode.SINGLE -> {
                        val selected = response.songIds.firstOrNull()?.let { candidateById[it]?.track }
                        if (selected == null) {
                            offlineFallback(
                                candidate = topOffline,
                                tier2Result = tier2Result,
                                reason = "Selected track missing from candidates",
                                startedNs = startedNs
                            )
                        } else {
                            val cached = appendAlias(selected.id, effectiveQuery)
                            OrchestratorOutcome.Tier3SingleTrack(
                                track = selected,
                                ttsReply = response.ttsReply,
                                totalTokenCount = response.totalTokenCount,
                                aliasCached = cached,
                                tier2Result = tier2Result,
                                latencyMs = elapsedMs(startedNs)
                            )
                        }
                    }

                    Tier3Mode.PLAYLIST -> {
                        val playlistTracks = response.songIds
                            .mapNotNull { candidateById[it]?.track }
                            .distinctBy { it.id }
                        if (playlistTracks.isEmpty()) {
                            offlineFallback(
                                candidate = topOffline,
                                tier2Result = tier2Result,
                                reason = "Playlist tracks missing from candidates",
                                startedNs = startedNs
                            )
                        } else {
                            OrchestratorOutcome.Tier3ShuffledPlaylist(
                                label = effectiveQuery,
                                tracks = playlistTracks,
                                ttsReply = response.ttsReply,
                                totalTokenCount = response.totalTokenCount,
                                tier2Result = tier2Result,
                                latencyMs = elapsedMs(startedNs)
                            )
                        }
                    }
                }
            }
        }
    }

    private fun offlineFallback(
        candidate: TrackEntity?,
        tier2Result: Tier2Result,
        reason: String,
        startedNs: Long
    ): OrchestratorOutcome.OfflineFallback {
        val ttsReply = if (candidate != null) {
            "Playing ${candidate.title}."
        } else {
            "I could not find a matching track."
        }
        return OrchestratorOutcome.OfflineFallback(
            candidate = candidate,
            tier2Result = tier2Result,
            reason = reason,
            ttsReply = ttsReply,
            latencyMs = elapsedMs(startedNs)
        )
    }

    private fun elapsedMs(startedNs: Long): Long =
        ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(0L)
}
