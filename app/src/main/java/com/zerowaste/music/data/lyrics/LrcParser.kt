package com.zerowaste.music.data.lyrics

object LrcParser {
    private val timestampPattern = Regex("""\[(\d+):([0-5]\d)\.(\d{2,3})]""")

    fun parse(lrcText: String): List<LrcLine> =
        lrcText.lineSequence()
            .flatMap { rawLine ->
                val matches = timestampPattern.findAll(rawLine).toList()
                if (matches.isEmpty()) {
                    emptySequence()
                } else {
                    val text = rawLine.substring(matches.last().range.last + 1).trim()
                    if (text.isBlank()) {
                        emptySequence()
                    } else {
                        matches.asSequence().mapNotNull { match ->
                            val minutes = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
                            val seconds = match.groupValues[2].toLongOrNull() ?: return@mapNotNull null
                            val fraction = match.groupValues[3]
                            val millis = fraction.toLongOrNull() ?: return@mapNotNull null
                            val normalizedMillis = if (fraction.length == 2) millis * 10L else millis
                            val timeMs = minutes * 60_000L + seconds * 1_000L + normalizedMillis
                            LrcLine(timeMs, text)
                        }
                    }
                }
            }
            .sortedBy(LrcLine::timeMs)
            .toList()

    fun findActiveLineIndex(lines: List<LrcLine>, positionMs: Long): Int {
        var low = 0
        var high = lines.lastIndex
        var activeIndex = -1

        while (low <= high) {
            val middle = low + (high - low) / 2
            if (lines[middle].timeMs <= positionMs) {
                activeIndex = middle
                low = middle + 1
            } else {
                high = middle - 1
            }
        }

        return activeIndex
    }
}
