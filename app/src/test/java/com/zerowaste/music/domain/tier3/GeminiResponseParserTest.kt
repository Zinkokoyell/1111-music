package com.zerowaste.music.domain.tier3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GeminiResponseParserTest {
    @Test
    fun parsesSingleModeEnvelopeAndTokenCount() {
        val raw = """
            {
              "candidates": [{
                "content": {
                  "parts": [{
                    "text": "{\"mode\":\"single\",\"song_ids\":[\"12\"],\"tts_reply\":\"Playing Track 12.\"}"
                  }]
                }
              }],
              "usageMetadata": {
                "totalTokenCount": 184
              }
            }
        """.trimIndent()

        val parsed = GeminiResponseParser.parse(raw, setOf(10L, 12L, 15L))
        assertNotNull(parsed)
        assertEquals(Tier3Mode.SINGLE, parsed!!.mode)
        assertEquals(listOf(12L), parsed.songIds)
        assertEquals("Playing Track 12.", parsed.ttsReply)
        assertEquals(184, parsed.totalTokenCount)
    }

    @Test
    fun parsesPlaylistModeAndFiltersHallucinatedIds() {
        val raw = """
            {
              "candidates": [{
                "content": {
                  "parts": [{
                    "text": "{\"mode\":\"playlist\",\"song_ids\":[\"999\",\"2\",\"5\",\"2\",\"888\",\"7\"],\"tts_reply\":\"Here is your mix.\"}"
                  }]
                }
              }],
              "usageMetadata": {
                "totalTokenCount": 250
              }
            }
        """.trimIndent()

        val parsed = GeminiResponseParser.parse(raw, setOf(1L, 2L, 5L, 7L))
        assertNotNull(parsed)
        assertEquals(Tier3Mode.PLAYLIST, parsed!!.mode)
        assertEquals(listOf(2L, 5L, 7L), parsed.songIds)
        assertEquals("Here is your mix.", parsed.ttsReply)
        assertEquals(250, parsed.totalTokenCount)
    }

    @Test
    fun returnsNullWhenAllIdsAreHallucinated() {
        val raw = """
            {
              "candidates": [{
                "content": {
                  "parts": [{
                    "text": "{\"mode\":\"single\",\"song_ids\":[\"404\"],\"tts_reply\":\"Nope\"}"
                  }]
                }
              }]
            }
        """.trimIndent()

        assertNull(GeminiResponseParser.parse(raw, setOf(1L, 2L)))
    }

    @Test
    fun returnsNullOnMalformedJson() {
        assertNull(GeminiResponseParser.parse("{not-json", setOf(1L)))
        assertNull(GeminiResponseParser.parse("", setOf(1L)))
    }
}
