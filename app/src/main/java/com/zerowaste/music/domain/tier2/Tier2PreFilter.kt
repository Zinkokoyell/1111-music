package com.zerowaste.music.domain.tier2

import com.zerowaste.music.core.db.TrackDao
import com.zerowaste.music.core.db.TrackEntity
import com.zerowaste.music.core.text.TextNormalizer
import com.zerowaste.music.domain.tier1.TrackFuzzyScorer
import com.zerowaste.music.domain.tier1.TrackSearchRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.max
import kotlin.random.Random

class Tier2PreFilter(
    private val getIndexedTracks: suspend () -> List<TrackEntity>,
    private val getAllTracks: suspend () -> List<TrackEntity>,
    private val embeddingProvider: TextEmbeddingProvider
) {
    constructor(
        trackDao: TrackDao,
        embeddingProvider: TextEmbeddingProvider
    ) : this(
        getIndexedTracks = trackDao::getIndexedTracks,
        getAllTracks = trackDao::getAllForEmbedding,
        embeddingProvider = embeddingProvider
    )

    suspend fun filterTopCandidates(
        rawQuery: String,
        limit: Int = defaultLimitFor(rawQuery)
    ): Tier2Result {
        val startedNs = System.nanoTime()
        val trimmedQuery = rawQuery.trim()
        if (trimmedQuery.isEmpty() || limit <= 0) {
            return Tier2Result(
                candidates = emptyList(),
                compactPipePayload = "",
                topOfflineCandidate = null,
                latencyMs = 0L
            )
        }

        val isBroadMoodQuery = BurmeseMoodExpander.isBroadMoodOrPlaylistQuery(trimmedQuery)
        val queryMoodPolarity = detectQueryMoodPolarity(trimmedQuery)
        val semanticQuota = max(1, (limit * 7) / 10)
        val embeddingQuery = BurmeseMoodExpander.expandForEmbedding(trimmedQuery)
        val queryEmbedding = embeddingProvider.embed(embeddingQuery)

        val semanticCandidates = if (queryEmbedding != null && queryEmbedding.isNotEmpty()) {
            val indexed = withContext(Dispatchers.IO) { getIndexedTracks() }
            withContext(Dispatchers.Default) {
                val scored = indexed.mapNotNull { track ->
                    val blob = track.embeddingBlob ?: return@mapNotNull null
                    if (blob.isEmpty()) return@mapNotNull null
                    val trackEmbedding = EmbeddingCodec.decode(blob)
                    val similarity = EmbeddingCodec.cosineSimilarity(queryEmbedding, trackEmbedding)
                    val adjustedScore = applyNegativeMoodPenalty(queryMoodPolarity, track, similarity)
                    Tier2Candidate(track = track, score = adjustedScore, source = "semantic")
                }.sortedByDescending { it.score }

                if (isBroadMoodQuery) {
                    val eligiblePool = scored
                        .filter { it.score >= MIN_PLAYLIST_SCORE }
                        .take(PLAYLIST_POOL_SIZE)
                    val pool = if (eligiblePool.size >= semanticQuota) {
                        eligiblePool
                    } else {
                        scored.take(PLAYLIST_POOL_SIZE)
                    }
                    val perturbed = pool.map { candidate ->
                        val jitter = Random.nextFloat() * PLAYLIST_SCORE_JITTER
                        candidate.copy(score = candidate.score + jitter)
                    }.sortedByDescending { it.score }
                    selectDiverseCandidates(perturbed, semanticQuota)
                } else {
                    scored.take(semanticQuota)
                }
            }
        } else {
            emptyList()
        }

        val selectedIds = semanticCandidates.mapTo(HashSet()) { it.track.id }
        val remainingSlots = (limit - semanticCandidates.size).coerceAtLeast(0)
        val rescueTakeCount = if (isBroadMoodQuery) max(remainingSlots, PLAYLIST_POOL_SIZE) else remainingSlots

        val rescueCandidates = if (remainingSlots > 0) {
            val allTracks = withContext(Dispatchers.IO) { getAllTracks() }
            withContext(Dispatchers.Default) {
                val transliteratedQuery = BurmesePhoneticTransliterator.transliterate(trimmedQuery)
                allTracks
                    .asSequence()
                    .filter { it.id !in selectedIds }
                    .map { track ->
                        val rawRecord = TrackSearchRecord(
                            id = track.id,
                            title = track.title,
                            artist = track.artist,
                            normalizedTitle = track.normalizedTitle.ifBlank {
                                TextNormalizer.normalize(track.title)
                            },
                            normalizedArtist = track.normalizedArtist.ifBlank {
                                TextNormalizer.normalize(track.artist)
                            },
                            aliasKeywords = track.aliasKeywords
                        )
                        val phoneticRecord = TrackSearchRecord(
                            id = track.id,
                            title = track.title,
                            artist = track.artist,
                            normalizedTitle = BurmesePhoneticTransliterator.transliterate(track.title),
                            normalizedArtist = BurmesePhoneticTransliterator.transliterate(track.artist),
                            aliasKeywords = BurmesePhoneticTransliterator.transliterate(track.aliasKeywords)
                        )

                        val directScore = TrackFuzzyScorer.score(trimmedQuery, rawRecord).confidence
                        val phoneticTrackScore = TrackFuzzyScorer.score(trimmedQuery, phoneticRecord).confidence
                        val transliteratedDirectScore = if (transliteratedQuery.isNotBlank()) {
                            TrackFuzzyScorer.score(transliteratedQuery, rawRecord).confidence
                        } else {
                            0.0
                        }
                        val transliteratedPhoneticScore = if (transliteratedQuery.isNotBlank()) {
                            TrackFuzzyScorer.score(transliteratedQuery, phoneticRecord).confidence
                        } else {
                            0.0
                        }
                        val bestScore = maxOf(
                            directScore,
                            phoneticTrackScore,
                            transliteratedDirectScore,
                            transliteratedPhoneticScore
                        )
                        val adjustedScore = applyNegativeMoodPenalty(queryMoodPolarity, track, bestScore)
                        Tier2Candidate(track = track, score = adjustedScore, source = "phonetic_fuzzy")
                    }
                    .sortedByDescending { it.score }
                    .take(rescueTakeCount)
                    .toList()
            }
        } else {
            emptyList()
        }

        val combined = if (isBroadMoodQuery) {
            selectDiverseCandidates(semanticCandidates + rescueCandidates, limit)
        } else {
            (semanticCandidates + rescueCandidates).take(limit)
        }
        val compactPayload = combined.joinToString("\n") { candidate ->
            val cleanTitle = sanitizeTitle(candidate.track.title).replace("|", " ").trim()
            val cleanArtist = candidate.track.artist
                .replace(TOPIC_SUFFIX_REGEX, "")
                .replace("|", " ")
                .trim()
            "${candidate.track.id}|$cleanTitle|$cleanArtist"
        }
        val latencyMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(0L)
        return Tier2Result(
            candidates = combined,
            compactPipePayload = compactPayload,
            topOfflineCandidate = combined.maxByOrNull { it.score },
            latencyMs = latencyMs
        )
    }

    private fun selectDiverseCandidates(
        sortedCandidates: List<Tier2Candidate>,
        limit: Int
    ): List<Tier2Candidate> {
        if (sortedCandidates.size <= limit) return sortedCandidates
        val selected = ArrayList<Tier2Candidate>(limit)
        val selectedIds = HashSet<Long>(limit)
        val artistCounts = HashMap<String, Int>()
        for (candidate in sortedCandidates) {
            if (selected.size >= limit) break
            val artistKey = candidate.track.artist.trim().lowercase(Locale.ROOT)
            val count = artistCounts[artistKey] ?: 0
            if (artistKey.isBlank() || count < MAX_PER_ARTIST_DIVERSITY) {
                selected += candidate
                selectedIds += candidate.track.id
                if (artistKey.isNotBlank()) {
                    artistCounts[artistKey] = count + 1
                }
            }
        }
        if (selected.size < limit) {
            for (candidate in sortedCandidates) {
                if (selected.size >= limit) break
                if (selectedIds.add(candidate.track.id)) {
                    selected += candidate
                }
            }
        }
        return selected
    }

    private data class QueryMoodPolarity(
        val isHappy: Boolean,
        val isSad: Boolean
    )

    private fun detectQueryMoodPolarity(query: String): QueryMoodPolarity {
        val lower = query.lowercase(Locale.ROOT)
        val isHappy = HAPPY_QUERY_ASCII_REGEX.containsMatchIn(lower) ||
            HAPPY_QUERY_BURMESE_TOKENS.any { query.contains(it) }
        val isSad = SAD_QUERY_ASCII_REGEX.containsMatchIn(lower) ||
            SAD_QUERY_BURMESE_TOKENS.any { query.contains(it) }
        return QueryMoodPolarity(isHappy = isHappy, isSad = isSad)
    }

    private fun applyNegativeMoodPenalty(
        polarity: QueryMoodPolarity,
        track: TrackEntity,
        score: Double
    ): Double {
        if (!polarity.isHappy && !polarity.isSad) return score
        val combinedText = "${track.aliasKeywords} ${track.title}"
        val combinedLower = combinedText.lowercase(Locale.ROOT)
        var penalized = score
        if (polarity.isHappy) {
            val hasSadConflict = CONFLICT_SAD_ASCII_REGEX.containsMatchIn(combinedLower) ||
                CONFLICT_SAD_BURMESE_TOKENS.any { combinedText.contains(it) }
            if (hasSadConflict) {
                penalized *= NEGATIVE_MOOD_PENALTY_FACTOR
            }
        }
        if (polarity.isSad) {
            val hasUpbeatConflict = CONFLICT_UPBEAT_ASCII_REGEX.containsMatchIn(combinedLower)
            if (hasUpbeatConflict) {
                penalized *= NEGATIVE_MOOD_PENALTY_FACTOR
            }
        }
        return penalized
    }

    private fun sanitizeTitle(title: String): String {
        val stripped = NOISE_TAG_REGEX.replace(title, " ")
            .replace(TOPIC_SUFFIX_REGEX, "")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
        return stripped.ifBlank { title.trim() }
    }

    companion object {
        const val DEFAULT_SINGLE_LIMIT = 10
        const val BROAD_PLAYLIST_LIMIT = 25
        private const val MAX_PER_ARTIST_DIVERSITY = 2
        private const val PLAYLIST_POOL_SIZE = 40
        private const val MIN_PLAYLIST_SCORE = 0.40
        private const val PLAYLIST_SCORE_JITTER = 0.05f
        private const val NEGATIVE_MOOD_PENALTY_FACTOR = 0.65

        private val HAPPY_QUERY_ASCII_REGEX =
            Regex("\\b(?:happy|joy|party|dance|upbeat)\\b")
        private val HAPPY_QUERY_BURMESE_TOKENS = listOf("ပျော်", "မြူး")

        private val SAD_QUERY_ASCII_REGEX =
            Regex("\\b(?:sad|heartbreak)\\b")
        private val SAD_QUERY_BURMESE_TOKENS = listOf("ဝမ်းနည်း", "အသဲကွဲ", "လွမ်း", "ငို")

        private val CONFLICT_SAD_ASCII_REGEX =
            Regex("\\b(?:sad|heartbreak|sorrow|melancholic|ballad|slow)\\b")
        private val CONFLICT_SAD_BURMESE_TOKENS = listOf("ဆွေး", "လွမ်း", "ငို")

        private val CONFLICT_UPBEAT_ASCII_REGEX =
            Regex("\\b(?:dance|party|upbeat|club|disco|edm)\\b")

        private val NOISE_TAG_REGEX = Regex(
            """\(\s*official\b[^)]*\)|\[\s*official\b[^\]]*\]|\(\s*lyrics?\b[^)]*\)|\[\s*lyrics?\b[^\]]*\]|\(\s*mono\s*\)|\[\s*mono\s*\]|\(\s*live\b[^)]*\)|\[\s*live\b[^\]]*\]|\[\s*remastered\b[^\]]*\]|\(\s*remastered\b[^)]*\)""",
            RegexOption.IGNORE_CASE
        )
        private val TOPIC_SUFFIX_REGEX = Regex("""\s*-\s*topic\s*$""", RegexOption.IGNORE_CASE)
        private val MULTI_SPACE_REGEX = Regex("""\s{2,}""")

        fun defaultLimitFor(rawQuery: String): Int =
            if (BurmeseMoodExpander.isBroadMoodOrPlaylistQuery(rawQuery)) {
                BROAD_PLAYLIST_LIMIT
            } else {
                DEFAULT_SINGLE_LIMIT
            }
    }
}
