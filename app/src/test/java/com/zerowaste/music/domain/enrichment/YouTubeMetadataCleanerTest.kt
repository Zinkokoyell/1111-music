package com.zerowaste.music.domain.enrichment

import org.junit.Assert.assertEquals
import org.junit.Test

class YouTubeMetadataCleanerTest {

    @Test
    fun cleansTwiceFancyFromLabelUploader() {
        val cleaned = YouTubeMetadataCleaner.clean("TWICE \"FANCY\" M/V", "JYP Entertainment")
        assertEquals("FANCY", cleaned.title)
        assertEquals("TWICE", cleaned.artist)
    }

    @Test
    fun stripsTopicSuffixFromUploader() {
        val cleaned = YouTubeMetadataCleaner.clean("FANCY M/V", "TWICE - Topic")
        assertEquals("FANCY", cleaned.title)
        assertEquals("TWICE", cleaned.artist)
    }

    @Test
    fun cleansBracketedNoiseAndArtistTitle() {
        val cleaned = YouTubeMetadataCleaner.clean("[MV] IU - Blueming (Official Video) [4K]", "1theK")
        assertEquals("Blueming", cleaned.title)
        assertEquals("IU", cleaned.artist)
    }

    @Test
    fun cleansBracketedNoiseWhenUploaderIsArtist() {
        val cleaned = YouTubeMetadataCleaner.clean("[MV] IU - Blueming (Official Video) [4K]", "IU")
        assertEquals("Blueming", cleaned.title)
        assertEquals("IU", cleaned.artist)
    }

    @Test
    fun keepsHyphenatedTitleWhenUploaderIsArtist() {
        val cleaned = YouTubeMetadataCleaner.clean("Rainy-Day (Official Audio)", "My Artist")
        assertEquals("Rainy-Day", cleaned.title)
        assertEquals("My Artist", cleaned.artist)
    }

    @Test
    fun cleansBurmeseArtistTitleAndPreservesHyphenInsideTitle() {
        val cleaned = YouTubeMetadataCleaner.clean(
            "ဟိန်းစိုး - ချစ်သူ - Remix (Official Music Video)",
            "Myanmar Music Channel"
        )
        assertEquals("ချစ်သူ - Remix", cleaned.title)
        assertEquals("ဟိန်းစိုး", cleaned.artist)
    }

    @Test
    fun extractsQuotedTitleForAggregatorUploader() {
        val cleaned = YouTubeMetadataCleaner.clean("TWICE \"FANCY\" (Color Coded Lyrics)", "1theK")
        assertEquals("FANCY", cleaned.title)
        assertEquals("TWICE", cleaned.artist)
    }

    @Test
    fun handlesBlankValuesSafely() {
        val cleaned = YouTubeMetadataCleaner.clean("  ", null)
        assertEquals("", cleaned.title)
        assertEquals("", cleaned.artist)
    }
}
