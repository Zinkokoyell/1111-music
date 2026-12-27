package com.zerowaste.music.domain.tier3

import org.json.JSONException
import org.json.JSONObject
import java.util.Locale

object GeminiResponseParser {
    fun parse(rawJson: String, allowedCandidateIds: Set<Long>): Tier3ParsedResponse? {
        if (rawJson.isBlank() || allowedCandidateIds.isEmpty()) return null
        return try {
            val root = JSONObject(rawJson)
            val totalTokenCount = extractTotalTokenCount(root)
            val payloadJson = extractPayloadJson(root) ?: return null
            val payload = JSONObject(stripCodeFences(payloadJson))

            val mode = when (payload.optString("mode", "").trim().lowercase(Locale.ROOT)) {
                "single" -> Tier3Mode.SINGLE
                "playlist" -> Tier3Mode.PLAYLIST
                else -> return null
            }

            val idsArray = payload.optJSONArray("song_ids") ?: return null
            val validIds = LinkedHashSet<Long>()
            for (i in 0 until idsArray.length()) {
                val rawValue = idsArray.opt(i) ?: continue
                val id = when (rawValue) {
                    is Number -> rawValue.toLong()
                    is String -> rawValue.trim().toLongOrNull()
                    else -> rawValue.toString().trim().toLongOrNull()
                } ?: continue
                if (id in allowedCandidateIds) {
                    validIds.add(id)
                }
            }
            if (validIds.isEmpty()) return null

            val normalizedIds = when (mode) {
                Tier3Mode.SINGLE -> listOf(validIds.first())
                Tier3Mode.PLAYLIST -> validIds.toList()
            }
            val ttsReply = payload.optString("tts_reply", "").trim()

            Tier3ParsedResponse(
                mode = mode,
                songIds = normalizedIds,
                ttsReply = ttsReply,
                totalTokenCount = totalTokenCount
            )
        } catch (_: JSONException) {
            null
        }
    }

    private fun extractTotalTokenCount(root: JSONObject): Int? {
        val usage = root.optJSONObject("usageMetadata") ?: return null
        if (!usage.has("totalTokenCount") || usage.isNull("totalTokenCount")) return null
        return usage.optInt("totalTokenCount", -1).takeIf { it >= 0 }
    }

    private fun extractPayloadJson(root: JSONObject): String? {
        if (root.has("mode") && root.has("song_ids")) {
            return root.toString()
        }
        val candidates = root.optJSONArray("candidates") ?: return null
        if (candidates.length() == 0) return null
        val firstCandidate = candidates.optJSONObject(0) ?: return null
        val content = firstCandidate.optJSONObject("content") ?: return null
        val parts = content.optJSONArray("parts") ?: return null
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            val text = part.optString("text", "")
            if (text.isNotBlank()) return text
        }
        return null
    }

    private fun stripCodeFences(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        return trimmed
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
    }
}
