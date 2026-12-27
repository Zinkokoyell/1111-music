package com.zerowaste.music.domain.tier1

import org.junit.Assert.assertTrue
import org.junit.Test

class TrackFuzzyScorerTest {
    private val track = TrackSearchRecord(
        id = 1,
        title = "Myo Gyi",
        artist = "Sample Artist",
        normalizedTitle = "myo gyi",
        normalizedArtist = "sample artist",
        aliasKeywords = ""
    )

    @Test
    fun recognizesTranscribedTitleTypo() {
        val score = TrackFuzzyScorer.score("myo gyee", track)
        assertTrue("Expected fuzzy score >= 0.85, got ${score.confidence}", score.confidence >= 0.85)
    }

    @Test
    fun matchesSpaceLessBurmeseSubstring() {
        val burmeseTrack = track.copy(
            title = "မိုးအေးအေးလေးနဲ့",
            normalizedTitle = "မိုးအေးအေးလေးနဲ့"
        )
        val score = TrackFuzzyScorer.score("အေးအေးလေး", burmeseTrack)
        assertTrue(score.confidence >= 0.85)
    }

    @Test
    fun moodAndExtraTokensCannotReachAutomaticPlayThreshold() {
        val matchingTitle = track.copy(
            title = "မိုးအေးအေးလေး",
            normalizedTitle = "မိုးအေးအေးလေး"
        )
        val score = TrackFuzzyScorer.score("မိုးအေးအေးလေးနဲ့ သီချင်း", matchingTitle)
        assertTrue("Mood match must stay below 0.85, got ${score.confidence}", score.confidence < 0.85)
    }
    @Test
    fun stripsMetadataNoiseFromTitleForMatching() {
        val satisfaction = track.copy(title = "(I Can't Get No) Satisfaction (Mono)", normalizedTitle = "(i can't get no) satisfaction (mono)")
        val score = TrackFuzzyScorer.score("Satisfaction", satisfaction)
        assertTrue("Expected metadata-cleaned score >= 0.85, got ${score.confidence}", score.confidence >= 0.85)
    }

    @Test
    fun BurmeseMoodRequestForUnrelatedTrackStaysBelowThreshold() {
        val moe = track.copy(title = "Moe", normalizedTitle = "moe")
        val score = TrackFuzzyScorer.score("\u1019\u102d\u102f\u1038\u1021\u1031\u1038\u1021\u1031\u1038\u101c\u1031\u1038\u1014\u1032\u1037 \u101e\u102e\u1001\u103b\u1004\u103a\u1038\u104b", moe)
        assertTrue("Mood query must stay below 0.85, got ${score.confidence}", score.confidence < 0.85)
    }}
