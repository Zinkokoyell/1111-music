package com.zerowaste.music.domain.tier1

import com.zerowaste.music.core.text.TextNormalizer

object QueryCleaner {
    private val wrappers = listOf(
        "listen to",
        "play",
        "သီချင်း",
        "ဖွင့်ပေး",
        "ဖွင့်ပါ",
        "ဖွင့်",
        "နားထောင်ပေး",
        "နားထောင်"
    )

    fun clean(rawQuery: String): String {
        val normalized = TextNormalizer.normalize(rawQuery)
        var cleaned = normalized
        var changed: Boolean
        do {
            changed = false
            for (wrapper in wrappers) {
                val prefix = Regex("^${Regex.escape(wrapper)}(?:\\s+|$)")
                val next = cleaned.replaceFirst(prefix, "").trim()
                if (next != cleaned) {
                    cleaned = next
                    changed = true
                    break
                }
            }
        } while (changed)
        return cleaned.ifBlank { normalized }
    }
}
