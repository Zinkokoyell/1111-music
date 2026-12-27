package com.zerowaste.music.domain.tier2

import java.util.Locale

object BurmeseMoodExpander {
    private const val SAD_HEARTBREAK_HINTS =
        "sad heartbreak emotional acoustic melancholic slow sorrow"

    private val burmeseMoodHints: List<Pair<String, String>> = listOf(
        "အသဲကွဲ" to SAD_HEARTBREAK_HINTS,
        "ဝမ်းနည်း" to SAD_HEARTBREAK_HINTS,
        "လွမ်း" to SAD_HEARTBREAK_HINTS,
        "ငို" to SAD_HEARTBREAK_HINTS,
        "ကြေကွဲ" to SAD_HEARTBREAK_HINTS,
        "နာကျင်" to SAD_HEARTBREAK_HINTS,
        "စိတ်ညစ်" to SAD_HEARTBREAK_HINTS,
        "ကားစီး" to "driving road trip cruising upbeat",
        "ခရီး" to "travel road trip acoustic chill",
        "မိုး" to "rainy cozy chill acoustic ballad",
        "အိပ်" to "sleep lullaby calm relaxing soft",
        "ပျော်" to "happy upbeat cheerful party pop",
        "အေးအေး" to "chill calm relaxing soft",
        "အေး" to "chill calm relaxing",
        "မြူး" to "upbeat energetic dance party"
    )

    private val broadKeywords: Set<String> = setOf(
        "သီချင်းများ",
        "playlist",
        "mix",
        "songs",
        "tracks",
        "sad",
        "chill",
        "driving",
        "workout",
        "rain",
        "rainy",
        "sleep",
        "happy",
        "party",
        "relax",
        "mood",
        "vibe",
        "acoustic",
        "heartbreak",
        "travel"
    )

    private val broadKeywordRegex = Regex(
        broadKeywords
            .filter { it.all { ch -> ch.isLetterOrDigit() && ch.code < 128 } }
            .joinToString("|") { "\\b${Regex.escape(it)}\\b" }
    )

    fun isBroadMoodOrPlaylistQuery(query: String): Boolean {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase(Locale.ROOT)
        if (burmeseMoodHints.any { (keyword, _) -> trimmed.contains(keyword) }) return true
        if (trimmed.contains("သီချင်းများ") || trimmed.contains("သီချင်းတွေ")) return true
        return broadKeywordRegex.containsMatchIn(lower)
    }

    fun expandForEmbedding(query: String): String {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return ""
        val hints = LinkedHashSet<String>()
        for ((keyword, expansion) in burmeseMoodHints) {
            if (trimmed.contains(keyword)) {
                expansion.split(' ').forEach { token ->
                    if (token.isNotBlank()) hints.add(token)
                }
            }
        }
        return if (hints.isEmpty()) {
            trimmed
        } else {
            "$trimmed ${hints.joinToString(" ")}"
        }
    }
}
