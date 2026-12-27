package com.zerowaste.music.domain.tier2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BurmeseMoodExpanderTest {
    @Test
    fun detectsBurmeseAndEnglishBroadMoodQueries() {
        assertTrue(BurmeseMoodExpander.isBroadMoodOrPlaylistQuery("မိုးအေးအေးလေးနဲ့ သီချင်းများ"))
        assertTrue(BurmeseMoodExpander.isBroadMoodOrPlaylistQuery("အသဲကွဲ သီချင်း"))
        assertTrue(BurmeseMoodExpander.isBroadMoodOrPlaylistQuery("ကားစီးရင်းနားထောင်ဖို့"))
        assertTrue(BurmeseMoodExpander.isBroadMoodOrPlaylistQuery("chill driving mix"))
        assertTrue(BurmeseMoodExpander.isBroadMoodOrPlaylistQuery("sad workout playlist"))
    }

    @Test
    fun doesNotFlagSpecificSingleTrackQueryAsBroadPlaylist() {
        assertFalse(BurmeseMoodExpander.isBroadMoodOrPlaylistQuery("Aung Yin"))
        assertFalse(BurmeseMoodExpander.isBroadMoodOrPlaylistQuery("မင်းအတွက်"))
        assertFalse(BurmeseMoodExpander.isBroadMoodOrPlaylistQuery(""))
    }

    @Test
    fun expandsBurmeseMoodWordsWithEnglishSemanticHints() {
        val expanded = BurmeseMoodExpander.expandForEmbedding("မိုးအေးအေးလေးနဲ့ အသဲကွဲ")
        assertTrue(expanded.contains("မိုးအေးအေးလေးနဲ့ အသဲကွဲ"))
        assertTrue(expanded.contains("rainy"))
        assertTrue(expanded.contains("heartbreak"))
        assertTrue(expanded.contains("sad"))
    }

    @Test
    fun expandsBurmeseSadAndHeartbreakVocabulary() {
        val expectedHints = "sad heartbreak emotional acoustic melancholic slow sorrow"
        val sadQueries = listOf(
            "ဝမ်းနည်းစရာသီချင်းများ",
            "အသဲကွဲ သီချင်း",
            "လွမ်းနေတယ်",
            "ငိုချင်တယ်",
            "ကြေကွဲ",
            "နာကျင်ရတဲ့သီချင်း",
            "စိတ်ညစ်နေလို့"
        )
        for (query in sadQueries) {
            assertTrue(BurmeseMoodExpander.isBroadMoodOrPlaylistQuery(query))
            val expanded = BurmeseMoodExpander.expandForEmbedding(query)
            assertTrue("Expected expanded '$expanded' to contain '$expectedHints'", expanded.contains(expectedHints))
        }
    }

    @Test
    fun leavesNonMoodQueryUnchanged() {
        assertEquals("Lay Phyu", BurmeseMoodExpander.expandForEmbedding("Lay Phyu"))
        assertEquals("", BurmeseMoodExpander.expandForEmbedding("   "))
    }
}
