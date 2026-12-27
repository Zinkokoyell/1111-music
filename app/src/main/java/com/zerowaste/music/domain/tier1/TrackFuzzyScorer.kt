package com.zerowaste.music.domain.tier1

import com.zerowaste.music.core.text.TextNormalizer
import kotlin.math.max

object TrackFuzzyScorer {
    data class Score(
        val confidence: Double,
        val matchSource: String
    )

    fun score(query: String, track: TrackSearchRecord): Score {
        val normalizedQuery = TextNormalizer.normalize(query)
        if (normalizedQuery.isBlank()) return Score(0.0, "none")

        val candidates = listOf(
            "title" to track.normalizedTitle,
            "artist" to track.normalizedArtist,
            "title+artist" to "${track.normalizedTitle} ${track.normalizedArtist}",
            "artist+title" to "${track.normalizedArtist} ${track.normalizedTitle}",
            "alias" to TextNormalizer.normalize(track.aliasKeywords)
        ).filter { it.second.isNotBlank() } + listOf(
            "title-clean" to cleanMetadata(track.normalizedTitle),
            "artist-clean" to cleanMetadata(track.normalizedArtist),
            "title+artist-clean" to cleanMetadata("${track.normalizedTitle} ${track.normalizedArtist}")
        ).filter { it.second.isNotBlank() }

        val queryTokens = normalizedQuery.split(Regex("\\s+")).filter(String::isNotBlank)
        val best = candidates.maxByOrNull { (_, candidate) ->
            candidateScore(normalizedQuery, queryTokens, candidate)
        } ?: return Score(0.0, "none")

        var bestScore = candidateScore(normalizedQuery, queryTokens, best.second)
        if (queryTokens.size > 1 && tokenCoverage(queryTokens, candidates.map { it.second }) < 0.65) {
            bestScore = minOf(bestScore, 0.84)
        }
        return Score(bestScore.coerceIn(0.0, 1.0), best.first)
    }

    private fun cleanMetadata(value: String): String = TextNormalizer.normalize(value)
        .replace(Regex("\\((?:feat\\.?|ft\\.?)\\s+[^)]*\\)", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("\\[(?:official\\b)[^]]*]", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("\\((?:official\\b|live\\b|mono\\b|remastered\\b)[^)]*\\)", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("\\s+-\\s+topic$", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("\\s+"), " ").trim()

    private fun candidateScore(query: String, queryTokens: List<String>, candidate: String): Double {
        val normalizedCandidate = TextNormalizer.normalize(candidate)
        if (query == normalizedCandidate) return 1.0
        if (normalizedCandidate.contains(query) || query.contains(normalizedCandidate)) return 0.99

        val jaroWinkler = jaroWinkler(query, normalizedCandidate)
        val levenshtein = normalizedLevenshtein(query, normalizedCandidate)
        val overlap = tokenOverlap(queryTokens, normalizedCandidate)
        return (0.80 * jaroWinkler + 0.15 * levenshtein + 0.05 * overlap)
            .coerceIn(0.0, 1.0)
    }

    private fun tokenCoverage(queryTokens: List<String>, candidates: List<String>): Double {
        if (queryTokens.isEmpty()) return 0.0
        val candidateTokens = candidates.flatMap { it.split(Regex("\\s+")) }.toSet()
        val covered = queryTokens.count { queryToken ->
            candidateTokens.any { candidateToken ->
                queryToken == candidateToken ||
                    jaroWinkler(queryToken, candidateToken) >= 0.72
            }
        }
        return covered.toDouble() / queryTokens.size
    }

    private fun tokenOverlap(queryTokens: List<String>, candidate: String): Double {
        if (queryTokens.isEmpty()) return 0.0
        val candidateTokens = candidate.split(Regex("\\s+")).toSet()
        return queryTokens.count { it in candidateTokens }.toDouble() / queryTokens.size
    }

    private fun normalizedLevenshtein(left: String, right: String): Double {
        val longest = max(left.length, right.length)
        if (longest == 0) return 1.0
        val previous = IntArray(right.length + 1) { it }
        for (i in left.indices) {
            var diagonal = previous[0]
            previous[0] = i + 1
            for (j in right.indices) {
                val above = previous[j + 1]
                previous[j + 1] = minOf(
                    previous[j + 1] + 1,
                    previous[j] + 1,
                    diagonal + if (left[i] == right[j]) 0 else 1
                )
                diagonal = above
            }
        }
        return 1.0 - previous[right.length].toDouble() / longest
    }

    private fun jaroWinkler(left: String, right: String): Double {
        if (left == right) return 1.0
        if (left.isEmpty() || right.isEmpty()) return 0.0
        val distance = (max(left.length, right.length) / 2) - 1
        val leftMatches = BooleanArray(left.length)
        val rightMatches = BooleanArray(right.length)
        var matches = 0

        for (i in left.indices) {
            val start = max(0, i - distance)
            val end = minOf(i + distance + 1, right.length)
            for (j in start until end) {
                if (!rightMatches[j] && left[i] == right[j]) {
                    leftMatches[i] = true
                    rightMatches[j] = true
                    matches++
                    break
                }
            }
        }
        if (matches == 0) return 0.0

        var transpositions = 0
        var rightIndex = 0
        for (i in left.indices) {
            if (!leftMatches[i]) continue
            while (!rightMatches[rightIndex]) rightIndex++
            if (left[i] != right[rightIndex]) transpositions++
            rightIndex++
        }
        val matchCount = matches.toDouble()
        val jaro = (
            matchCount / left.length +
                matchCount / right.length +
                (matchCount - transpositions / 2.0) / matchCount
            ) / 3.0
        val prefixLength = left.zip(right).takeWhile { (a, b) -> a == b }.size.coerceAtMost(4)
        return jaro + prefixLength * 0.1 * (1.0 - jaro)
    }
}
