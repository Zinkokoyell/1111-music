package com.zerowaste.music.domain.tier1

class Tier1Router(
    private val ftsSearch: suspend (String) -> List<TrackSearchRecord>,
    private val allSearchRecords: suspend () -> List<TrackSearchRecord>
) {
    suspend fun route(rawQuery: String): Tier1Result {
        PlaybackIntentParser.parse(rawQuery)?.let { return it }

        val cleanedQuery = QueryCleaner.clean(rawQuery)
        val ftsCandidates = ftsSearch(cleanedQuery)
        val candidates = ftsCandidates.ifEmpty { allSearchRecords() }
        val best = candidates
            .map { track -> track to TrackFuzzyScorer.score(cleanedQuery, track) }
            .maxByOrNull { (_, score) -> score.confidence }

        if (best != null && best.second.confidence >= CONFIDENCE_THRESHOLD) {
            return Tier1Result.PlayTrack(
                track = best.first,
                confidence = best.second.confidence,
                matchSource = best.second.matchSource
            )
        }
        return Tier1Result.NeedsSemanticFallback(
            cleanedQuery = cleanedQuery,
            bestCandidate = best?.first,
            bestScore = best?.second?.confidence ?: 0.0
        )
    }

    companion object {
        const val CONFIDENCE_THRESHOLD = 0.85
    }
}
