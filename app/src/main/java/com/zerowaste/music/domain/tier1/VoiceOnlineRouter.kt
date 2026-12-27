package com.zerowaste.music.domain.tier1

sealed interface VoiceRouteDecision {
    data object PlayLocal : VoiceRouteDecision
    data class PlayOnline(val query: String) : VoiceRouteDecision
    data class NoMatchOffline(val query: String) : VoiceRouteDecision
}

object VoiceOnlineRouter {
    private val ONLINE_KEYWORD_REGEX = Regex(
        """\b(?:on\s*line|youtube|stream)\b|အွန်\s*လိုင်း""",
        RegexOption.IGNORE_CASE,
    )
    private val MULTI_SPACE_REGEX = Regex("""\s+""")

    fun route(
        rawTranscript: String,
        hasConfidentLocalMatch: Boolean,
        isNetworkAvailable: Boolean,
    ): VoiceRouteDecision {
        val trimmed = rawTranscript.trim()
        val hasOnlineKeyword = ONLINE_KEYWORD_REGEX.containsMatchIn(trimmed)
        if (hasOnlineKeyword) {
            val cleanQuery = ONLINE_KEYWORD_REGEX
                .replace(trimmed, " ")
                .replace(MULTI_SPACE_REGEX, " ")
                .trim()
            if (cleanQuery.isNotEmpty()) {
                return if (isNetworkAvailable) {
                    VoiceRouteDecision.PlayOnline(cleanQuery)
                } else {
                    VoiceRouteDecision.NoMatchOffline(cleanQuery)
                }
            }
        }

        if (hasConfidentLocalMatch) {
            return VoiceRouteDecision.PlayLocal
        }

        return if (isNetworkAvailable) {
            VoiceRouteDecision.PlayOnline(trimmed)
        } else {
            VoiceRouteDecision.NoMatchOffline(trimmed)
        }
    }
}
