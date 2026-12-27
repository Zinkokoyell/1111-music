package com.zerowaste.music.data.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

class LrcParserTest {
    @Test
    fun parsesTwoAndThreeDigitFractionsAsMilliseconds() {
        val lines = LrcParser.parse(
            """
                [00:01.23]Two digits
                [00:02.456]Three digits
            """.trimIndent()
        )

        assertEquals(
            listOf(
                LrcLine(1_230L, "Two digits"),
                LrcLine(2_456L, "Three digits")
            ),
            lines
        )
    }

    @Test
    fun expandsMultipleTimestampsOnOneLine() {
        val lines = LrcParser.parse("[00:01.00][00:02.50]Repeated lyric")

        assertEquals(
            listOf(
                LrcLine(1_000L, "Repeated lyric"),
                LrcLine(2_500L, "Repeated lyric")
            ),
            lines
        )
    }

    @Test
    fun ignoresMetadataAndBlankLyrics() {
        val lines = LrcParser.parse(
            """
                [ar:Artist]
                [ti:Title]
                [al:Album]
                [by:Contributor]
                [00:01.00]
                [00:02.00]  Lyric line
            """.trimIndent()
        )

        assertEquals(listOf(LrcLine(2_000L, "Lyric line")), lines)
    }

    @Test
    fun sortsLinesChronologically() {
        val lines = LrcParser.parse(
            """
                [00:03.00]Third
                [00:01.00]First
                [00:02.00]Second
            """.trimIndent()
        )

        assertEquals(listOf("First", "Second", "Third"), lines.map(LrcLine::text))
    }

    @Test
    fun findsActiveLineAtBoundaries() {
        val lines = listOf(
            LrcLine(1_000L, "First"),
            LrcLine(2_000L, "Second"),
            LrcLine(4_000L, "Third")
        )

        assertEquals(-1, LrcParser.findActiveLineIndex(emptyList(), 2_000L))
        assertEquals(-1, LrcParser.findActiveLineIndex(lines, 999L))
        assertEquals(0, LrcParser.findActiveLineIndex(lines, 1_000L))
        assertEquals(1, LrcParser.findActiveLineIndex(lines, 3_999L))
        assertEquals(2, LrcParser.findActiveLineIndex(lines, 4_000L))
        assertEquals(2, LrcParser.findActiveLineIndex(lines, 8_000L))
    }
}
