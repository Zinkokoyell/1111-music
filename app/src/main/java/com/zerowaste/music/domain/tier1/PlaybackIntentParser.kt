package com.zerowaste.music.domain.tier1

import com.zerowaste.music.core.text.TextNormalizer

object PlaybackIntentParser {
    private val politeSuffixes = listOf("please", "now", "music", "song", "track", "\u1015\u102b", "\u1014\u1031\u102c\u103a", "\u101c\u102d\u102f\u1000\u103a", "\u1015\u1031\u1038", "\u1005\u1019\u103a\u1038", "\u1010\u1031\u102c\u1037", "\u1026\u1038", "\u1021\u102f\u1036\u1038", "\u101c\u1031\u1038", "\u1017\u103b\u102c", "\u101b\u103e\u1004\u1037\u103a", "á€•á€«", "á€œá€­á€¯á€€á€º", "á€•á€±á€¸")

    private val rules = listOf(
        PlaybackAction.NEXT to listOf("next", "skip", "ကျော်", "ကျော်လိုက်", "နောက်တစ်ပုဒ်"),
        PlaybackAction.PREVIOUS to listOf("previous", "prev", "back", "နောက်ပြန်", "အရင်တစ်ပုဒ်"),
        PlaybackAction.PAUSE to listOf("pause", "တိတ်", "ရပ်", "ခဏရပ်", "ခဏနား"),
        PlaybackAction.RESUME to listOf("resume", "continue", "ပြန်ဖွင့်", "ဆက်ဖွင့်"),
        PlaybackAction.STOP to listOf("stop", "ရပ်လိုက်", "ပိတ်"),
        PlaybackAction.VOLUME_UP to listOf("volume up", "louder", "အသံတိုး", "အသံမြှင့်"),
        PlaybackAction.VOLUME_DOWN to listOf("volume down", "quieter", "အသံလျှော့", "အသံချ"),
        PlaybackAction.PLAY to listOf("play", "ဖွင့်", "ဖွင့်ပေး", "ဖွင့်ပါ")
    )

    fun parse(rawQuery: String): Tier1Result.PlaybackIntent? {
        val normalized = TextNormalizer.normalize(rawQuery)
        val collapsed = normalized.replace(Regex("\\s+"), " ").trim()
        val trimmed = trimPoliteSuffixes(collapsed)
        if (trimmed.isEmpty()) return null

        val forms = listOf(trimmed, trimmed.replace(" ", ""))
        if (Regex("^play\\s+.+$").matches(trimmed)) return null
        val burmeseCommands = listOf(
            PlaybackAction.NEXT to "\u1000\u103b\u1031\u102c\u103a",
            PlaybackAction.NEXT to "\u1014\u1031\u102c\u1000\u103a\u1010\u1005\u103a\u1015\u102f\u1012\u103a",
            PlaybackAction.PAUSE to "\u101b\u1015\u103a",
            PlaybackAction.PAUSE to "\u1001\u1014\u101b\u1015\u103a",
            PlaybackAction.PAUSE to "\u1015\u102d\u1010\u103a",
            PlaybackAction.RESUME to "\u1015\u103c\u1014\u103a\u1016\u103d\u1004\u1037\u103a",
            PlaybackAction.RESUME to "\u101e\u1000\u103a\u1016\u103d\u1004\u1037\u103a",
            PlaybackAction.VOLUME_DOWN to "\u1021\u101e\u1036\u1010\u102d\u102f\u1038",
            PlaybackAction.VOLUME_UP to "\u1021\u101e\u1036\u1019\u103c\u103e\u1004\u1037\u103a",
            PlaybackAction.VOLUME_DOWN to "\u1021\u101e\u1036\u101c\u103b\u103e\u1031\u102c\u1037"
        )
        burmeseCommands.firstOrNull { (_, command) -> forms.any { form -> form == command || form.startsWith(command) } }
            ?.let { return Tier1Result.PlaybackIntent(it.first, it.second) }
        val match = rules.firstNotNullOfOrNull { (action, phrases) ->
            phrases.firstOrNull { phrase -> forms.any { it == phrase || it == phrase.replace(" ", "") } }?.let { action to it }
        } ?: return null

        return Tier1Result.PlaybackIntent(
            action = match.first,
            matchedRule = match.second
        )
    }

    private fun trimPoliteSuffixes(value: String): String {
        var result = value
        var changed: Boolean
        do {
            changed = false
            for (suffix in politeSuffixes) {
                val next = when {
                    result.endsWith(" $suffix") -> result.dropLast(suffix.length + 1).trimEnd()
                    result.endsWith(suffix) ->
                        result.dropLast(suffix.length).trimEnd()
                    else -> result
                }
                if (next != result) {
                    result = next
                    changed = true
                    break
                }
            }
        } while (changed)
        return result
    }
}
