package com.zerowaste.music.data.online

object OnlineQueryParser {
    private val explicitPrefixes = listOf(
        "play youtube ",
        "search youtube ",
        "play online ",
        "youtube ",
        "online "
    )
    private val sentencePunctuation = setOf('။', '၊', '.', '!', '?', ',')
    private val noisePhrase =
        """official\s+music\s+video|official\s+lyric\s+video|official\s+video|official\s+audio|official\s+mv|official\s+m/v|music\s+video|lyric\s+video|full\s+audio|visualizer|lyrics|m/v|mv|hd|4k"""
    private val bracketedNoiseRegex = Regex(
        """\s*[\(\[]\s*(?:(?:$noisePhrase|official)(?:[\s/\-&|]+(?:$noisePhrase|official))*)\s*[\)\]]""",
        RegexOption.IGNORE_CASE
    )
    private val trailingPipeNoiseRegex = Regex(
        """\s*\|\s*[^|]*\b(?:$noisePhrase|official)\b[^|]*$""",
        RegexOption.IGNORE_CASE
    )
    private val trailingNoiseRegex = Regex(
        """(?:\s*[-–—|•·]?\s+)\b(?:$noisePhrase|official)\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val leadingNoiseOnlyRegex = Regex(
        """^(?:$noisePhrase|official)$""",
        RegexOption.IGNORE_CASE
    )
    private val emptyBracketsRegex = Regex("""\s*[\(\[]\s*[\)\]]""")
    private val whitespaceRegex = Regex("""\s+""")
    private val trailingJunkRegex = Regex("""[\s\-–—|]+$""")

    fun extractExplicitOnlineQuery(raw: String): String? {
        var input = raw.trim()
        while (input.isNotEmpty() && input.last() in sentencePunctuation) {
            input = input.dropLast(1).trimEnd()
        }

        val prefix = explicitPrefixes.firstOrNull { input.startsWith(it, ignoreCase = true) }
            ?: return null
        return input.substring(prefix.length).trim().takeIf(String::isNotBlank)
    }

    fun cleanDisplayTitle(rawTitle: String, artistOrChannel: String? = null): String {
        val fallback = rawTitle.trim()
        if (fallback.isEmpty()) return ""

        var cleaned = fallback
            .replace(bracketedNoiseRegex, " ")
            .replace(emptyBracketsRegex, " ")

        var previous: String
        do {
            previous = cleaned
            cleaned = cleaned.replace(trailingPipeNoiseRegex, "")
            cleaned = cleaned.replace(trailingNoiseRegex, "")
            cleaned = cleaned.replace(trailingJunkRegex, "")
        } while (cleaned != previous)

        cleaned = cleaned.replace(whitespaceRegex, " ").trim()

        val artist = artistOrChannel?.trim().orEmpty()
        if (artist.isNotEmpty()) {
            val prefixRegex = Regex(
                """^${Regex.escape(artist)}\s*[-–—]\s*""",
                RegexOption.IGNORE_CASE
            )
            cleaned = cleaned.replace(prefixRegex, "").trim()
        }

        cleaned = cleaned
            .replace(emptyBracketsRegex, " ")
            .replace(trailingJunkRegex, "")
            .replace(whitespaceRegex, " ")
            .trim()

        if (cleaned.isEmpty() || leadingNoiseOnlyRegex.matches(cleaned)) {
            return fallback
        }
        return cleaned
    }
}
