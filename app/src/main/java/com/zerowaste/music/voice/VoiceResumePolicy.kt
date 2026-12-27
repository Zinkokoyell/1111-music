package com.zerowaste.music.voice

import com.zerowaste.music.domain.tier1.PlaybackAction
import com.zerowaste.music.domain.tier1.Tier1Result

object VoiceResumePolicy {
    fun shouldResumeAfterVoice(
        wasPlayingBeforeListen: Boolean,
        result: Tier1Result?,
        hadErrorOrCancel: Boolean
    ): Boolean {
        if (!wasPlayingBeforeListen) return false
        if (hadErrorOrCancel) return true
        return when (result) {
            is Tier1Result.NeedsSemanticFallback -> true
            is Tier1Result.PlaybackIntent -> result.action == PlaybackAction.VOLUME_UP ||
                result.action == PlaybackAction.VOLUME_DOWN
            is Tier1Result.PlayTrack, null -> false
        }
    }
}
