package com.zerowaste.music.data.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnlineQueryParserTest {
    @Test
    fun extractsEnglishYoutubeQueryAndStripsPunctuation() {
        assertEquals("Never Gonna Give You Up", OnlineQueryParser.extractExplicitOnlineQuery("YouTube Never Gonna Give You Up!"))
        assertEquals("jazz", OnlineQueryParser.extractExplicitOnlineQuery("online jazz."))
    }

    @Test
    fun extractsBurmeseQueryAndStripsBurmesePunctuation() {
        assertEquals("မိုး", OnlineQueryParser.extractExplicitOnlineQuery("youtube မိုး။"))
    }

    @Test
    fun extractsPlayYoutubeQuery() {
        assertEquals("lofi beats", OnlineQueryParser.extractExplicitOnlineQuery("play youtube lofi beats"))
    }

    @Test
    fun returnsNullForBarePrefixesAndLocalQueries() {
        assertNull(OnlineQueryParser.extractExplicitOnlineQuery("youtube"))
        assertNull(OnlineQueryParser.extractExplicitOnlineQuery("online"))
        assertNull(OnlineQueryParser.extractExplicitOnlineQuery("play Blind"))
        assertNull(OnlineQueryParser.extractExplicitOnlineQuery("rock songs"))
    }

    @Test
    fun cleanDisplayTitleStripsNoiseAndMatchingArtistPrefix() {
        assertEquals(
            "Soft Spot",
            OnlineQueryParser.cleanDisplayTitle("keshi - Soft Spot (Official Music Video)", "keshi")
        )
        assertEquals(
            "Soft Spot (Acoustic)",
            OnlineQueryParser.cleanDisplayTitle("keshi - Soft Spot (Acoustic) Official Audio", "keshi")
        )
        assertEquals(
            "keshi - Soft Spot",
            OnlineQueryParser.cleanDisplayTitle("keshi - Soft Spot (Lyrics)", "Rap Samurai")
        )
        assertEquals(
            "Soft Spot",
            OnlineQueryParser.cleanDisplayTitle("JMSN - Soft Spot (Official Video)", "JMSN")
        )
        assertEquals(
            "Song (feat. Artist)",
            OnlineQueryParser.cleanDisplayTitle("Song (feat. Artist) [Official MV] (4K)")
        )
        assertEquals(
            "(Official Music Video)",
            OnlineQueryParser.cleanDisplayTitle("(Official Music Video)")
        )
        assertEquals(
            "Official Audio",
            OnlineQueryParser.cleanDisplayTitle("Official Audio", "Artist")
        )
    }
}
