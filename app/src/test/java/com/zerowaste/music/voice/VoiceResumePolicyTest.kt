package com.zerowaste.music.voice

import com.zerowaste.music.domain.tier1.PlaybackAction
import com.zerowaste.music.domain.tier1.Tier1Result
import com.zerowaste.music.domain.tier1.TrackSearchRecord
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceResumePolicyTest {
    @Test fun doesNotResumeWhenPlaybackWasStoppedBeforeListening() {
        assertFalse(VoiceResumePolicy.shouldResumeAfterVoice(false, null, true))
    }

    @Test fun resumesAfterErrorOrCancelWhenPreviouslyPlaying() {
        assertTrue(VoiceResumePolicy.shouldResumeAfterVoice(true, null, true))
    }

    @Test fun resumesAfterSemanticFallback() {
        assertTrue(VoiceResumePolicy.shouldResumeAfterVoice(true, Tier1Result.NeedsSemanticFallback("x", null, 0.0), false))
    }

    @Test fun resumesAfterVolumeChanges() {
        listOf(PlaybackAction.VOLUME_UP, PlaybackAction.VOLUME_DOWN).forEach { action ->
            assertTrue(VoiceResumePolicy.shouldResumeAfterVoice(true, Tier1Result.PlaybackIntent(action, "test"), false))
        }
    }

    @Test fun doesNotResumeAfterPlaybackCommandsOrTrackSelection() {
        listOf(PlaybackAction.PAUSE, PlaybackAction.STOP, PlaybackAction.NEXT, PlaybackAction.PREVIOUS, PlaybackAction.PLAY, PlaybackAction.RESUME).forEach { action ->
            assertFalse(VoiceResumePolicy.shouldResumeAfterVoice(true, Tier1Result.PlaybackIntent(action, "test"), false))
        }
        val track = TrackSearchRecord(1, "title", "artist", "title", "artist", "")
        assertFalse(VoiceResumePolicy.shouldResumeAfterVoice(true, Tier1Result.PlayTrack(track, 1.0, "test"), false))
        assertFalse(VoiceResumePolicy.shouldResumeAfterVoice(true, null, false))
    }
}
