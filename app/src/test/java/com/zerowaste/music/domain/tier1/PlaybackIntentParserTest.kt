package com.zerowaste.music.domain.tier1

import com.zerowaste.music.core.db.TrackDao
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackIntentParserTest {
    @Test
    fun parsesBurmeseAndEnglishCommandsForEveryPlaybackAction() {
        val commands = listOf(
            PlaybackAction.PLAY to ("play music" to "ဖွင့်ပေး"),
            PlaybackAction.PAUSE to ("pause please" to "ခဏရပ်ပါ"),
            PlaybackAction.RESUME to ("resume please" to "ပြန်ဖွင့်ပါ"),
            PlaybackAction.NEXT to ("next song" to "ကျော်လိုက်"),
            PlaybackAction.PREVIOUS to ("previous please" to "နောက်ပြန်"),
            PlaybackAction.STOP to ("stop please" to "ပိတ်ပေး"),
            PlaybackAction.VOLUME_UP to ("volume up please" to "အသံမြှင့်ပါ"),
            PlaybackAction.VOLUME_DOWN to ("volume down please" to "အသံလျှော့ပေး")
        )
        commands.forEach { (action, samples) ->
            assertEquals(action, PlaybackIntentParser.parse(samples.first)?.action)
        }
    }

    @Test
    fun trackPhraseDoesNotCollideWithPlaybackCommands() {
        assertNull(PlaybackIntentParser.parse("play next to you"))
        assertNull(PlaybackIntentParser.parse("play pause"))
    }

    @Test
    fun removesOnlyCompleteRequestWrappers() {
        assertEquals("next to you", QueryCleaner.clean("play next to you"))
        assertEquals("moonlight", QueryCleaner.clean("listen to moonlight"))
        assertEquals("playful melody", QueryCleaner.clean("playful melody"))
        assertEquals("ဖွင့်မိုး", QueryCleaner.clean("ဖွင့်မိုး"))
    }

    @Test
    fun sanitizesFtsOperatorsAndReservedWords() {
        assertEquals(
            "myo gyee",
            TrackDao.sanitizeFtsQuery("""myo -gyee* "AND" (OR) NOT: NEAR""")
        )
    }
    @Test
    fun parsesBurmeseSttPunctuationAndStackedSuffixes() {
        assertEquals(PlaybackAction.NEXT, PlaybackIntentParser.parse("\u1000\u103b\u1031\u102c\u103a\u101c\u102d\u102f\u1000\u103a\u1015\u102b\u104b")?.action)
        assertEquals(PlaybackAction.NEXT, PlaybackIntentParser.parse("\u1000\u103b\u1031\u102c\u103a \u101c\u102d\u102f\u1000\u103a \u1015\u102b\u104b")?.action)
        assertEquals(PlaybackAction.PAUSE, PlaybackIntentParser.parse("\u101b\u1015\u103a\u1015\u102b\u104b")?.action)
        assertEquals(PlaybackAction.PAUSE, PlaybackIntentParser.parse("\u101b\u1015\u103a\u101c\u102d\u102f\u1000\u103a\u1015\u102b\u104b")?.action)
        assertEquals(PlaybackAction.VOLUME_DOWN, PlaybackIntentParser.parse("\u1021\u101e\u1036\u1010\u102d\u102f\u1038\u1015\u1031\u1038\u1015\u102b\u104b")?.action)
        assertEquals(PlaybackAction.RESUME, PlaybackIntentParser.parse("\u1015\u103c\u1014\u103a\u1016\u103d\u1004\u1037\u103a\u1015\u102b\u104b")?.action)
        assertNull(PlaybackIntentParser.parse("play next to you"))
    }}
