package com.zerowaste.music.domain.enrichment

data class CleanedTrackMeta(
    val title: String,
    val artist: String
)

object YouTubeMetadataCleaner {

    private val NOISE_PHRASES = listOf(
        "official music video",
        "official lyrics video",
        "official lyric video",
        "official video",
        "official audio",
        "official mv",
        "official m/v",
        "music video",
        "lyric video",
        "lyrics video",
        "color coded lyrics",
        "colour coded lyrics",
        "color-coded lyrics",
        "color coded",
        "color-coded",
        "m/v",
        "mv",
        "lyrics",
        "audio only",
        "audio",
        "visualizer",
        "performance video",
        "dance practice video",
        "dance practice",
        "practice video",
        "full video",
        "official",
        "4k",
        "8k",
        "uhd",
        "hd",
        "hq"
    ).sortedByDescending { it.length }

    private val NOISE_ALT = NOISE_PHRASES.joinToString("|") { Regex.escape(it) }

    private val BRACKET_NOISE = Regex(
        """[\(\[\{（【]\s*(?:$NOISE_ALT)\s*[\)\]\}）】]""",
        RegexOption.IGNORE_CASE
    )

    private val TRAILING_NOISE = Regex(
        """(?:\s*[-–—|]\s*|\s+)(?:$NOISE_ALT)\s*$""",
        RegexOption.IGNORE_CASE
    )

    private val LEADING_NOISE = Regex(
        """^(?:$NOISE_ALT)(?:\s*[-–—|]\s*|\s+)""",
        RegexOption.IGNORE_CASE
    )

    private val TOPIC_SUFFIX = Regex("""\s*-\s*topic\s*$""", RegexOption.IGNORE_CASE)

    private val QUOTED_TITLE = Regex("""^(.+?)\s*["“”'](.+?)["“”']\s*$""")
    private val DASH_SPLIT = Regex("""^(.+?)\s+[-–—]\s+(.+)$""")

    private val LABEL_KEYWORDS = listOf(
        "jyp entertainment",
        "hybe",
        "big hit",
        "bighit",
        "smtown",
        "sm entertainment",
        "sm town",
        "1thek",
        "yg entertainment",
        "stone music",
        "vevo",
        "lyric",
        "warner music",
        "sony music",
        "universal music",
        "avex",
        "genie music",
        "kakao",
        "kq entertainment",
        "mnet",
        "mbckpop",
        "kbs kpop",
        "sbs kpop",
        "records",
        "labels"
    )

    fun clean(rawTitle: String?, rawUploader: String?): CleanedTrackMeta {
        val uploader = cleanUploader(rawUploader)
        val cleanedTitle = cleanTitle(rawTitle)

        if (cleanedTitle.isEmpty()) {
            return CleanedTrackMeta(title = cleanedTitle, artist = uploader)
        }

        val uploaderLike = uploader.lowercase()
        val titleLike = cleanedTitle.lowercase()
        val isLabel = uploader.isEmpty() ||
            uploader.equals("YouTube", ignoreCase = true) ||
            isLabelUploader(uploaderLike)

        val uploaderInTitle = uploader.isNotEmpty() &&
            titleLike.contains(uploaderLike)

        if (!isLabel && uploaderInTitle) {
            val stripped = stripLeadingArtist(cleanedTitle, uploader)
            return CleanedTrackMeta(title = stripped.ifEmpty { cleanedTitle }, artist = uploader)
        }

        if (isLabel || !uploaderInTitle) {
            extractArtistTitle(cleanedTitle)?.let { (artist, title) ->
                if (artist.isNotBlank() && title.isNotBlank()) {
                    return CleanedTrackMeta(title = title, artist = artist)
                }
            }
        }

        return CleanedTrackMeta(title = cleanedTitle, artist = uploader)
    }

    private fun cleanUploader(raw: String?): String {
        val trimmed = raw.orEmpty().replace(Regex("""\s+"""), " ").trim()
        if (trimmed.isEmpty()) return ""
        return trimmed.replace(TOPIC_SUFFIX, "").trim()
    }

    private fun isLabelUploader(lower: String): Boolean {
        if (lower.contains("vevo")) return true
        if (LABEL_KEYWORDS.any { lower.contains(it) }) return true
        if (lower.endsWith("entertainment") || lower.endsWith("ent.")) return true
        if (lower.endsWith("music") && !lower.contains(" - ")) return true
        if (lower.endsWith("official")) return true
        return false
    }

    private fun cleanTitle(raw: String?): String {
        var text = raw.orEmpty().replace(Regex("""\s+"""), " ").trim()
        if (text.isEmpty()) return ""
        var prev: String
        do {
            prev = text
            text = text.replace(BRACKET_NOISE, " ")
            text = text.replace(TRAILING_NOISE, "")
            text = text.replace(LEADING_NOISE, "")
            text = text.replace(Regex("""\s+"""), " ").trim()
            text = text.trim('-', '–', '—', '|', ':', ' ').trim()
        } while (text != prev)
        return text.trim()
    }

    private fun stripLeadingArtist(title: String, artist: String): String {
        val escaped = Regex.escape(artist)
        val prefix = Regex("""^$escaped\s*(?:[-–—:|]\s*|["“”']\s*)""", RegexOption.IGNORE_CASE)
        val match = prefix.find(title) ?: return title
        var rest = title.substring(match.range.last + 1).trim()
        rest = rest.trimEnd('"', '“', '”', '\'').trim()
        return rest
    }

    private fun extractArtistTitle(title: String): Pair<String, String>? {
        val quoted = QUOTED_TITLE.matchEntire(title)
        if (quoted != null) {
            val artist = quoted.groupValues[1].trim().trim('-', '–', '—', ':', '|').trim()
            val song = quoted.groupValues[2].trim()
            if (artist.isNotEmpty() && song.isNotEmpty()) return artist to song
        }
        val dashed = DASH_SPLIT.matchEntire(title)
        if (dashed != null) {
            val artist = dashed.groupValues[1].trim()
            val song = dashed.groupValues[2].trim()
            if (artist.isNotEmpty() && song.isNotEmpty()) return artist to song
        }
        return null
    }
}
