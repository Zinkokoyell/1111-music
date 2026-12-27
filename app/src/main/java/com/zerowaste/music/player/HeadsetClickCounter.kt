package com.zerowaste.music.player

import android.view.KeyEvent

enum class HeadsetClickAction {
    PENDING,
    PLAY_PAUSE,
    NEXT_TRACK,
    TRIPLE_CLICK
}

class HeadsetClickCounter {
    private var clickCount = 0
    private var lastClickTimestampMs: Long? = null

    fun registerClick(timestampMs: Long): HeadsetClickAction {
        val lastClick = lastClickTimestampMs
        if (lastClick != null &&
            (timestampMs < lastClick || timestampMs - lastClick > CLICK_WINDOW_MS)
        ) {
            reset()
        }

        clickCount++
        lastClickTimestampMs = timestampMs
        if (clickCount < REQUIRED_CLICKS) return HeadsetClickAction.PENDING

        reset()
        return HeadsetClickAction.TRIPLE_CLICK
    }

    fun resolvePendingClicks(): HeadsetClickAction {
        val action = when (clickCount) {
            1 -> HeadsetClickAction.PLAY_PAUSE
            2 -> HeadsetClickAction.NEXT_TRACK
            else -> HeadsetClickAction.PENDING
        }
        reset()
        return action
    }

    fun reset() {
        clickCount = 0
        lastClickTimestampMs = null
    }

    companion object {
        private const val CLICK_WINDOW_MS = 500L
        const val REQUIRED_CLICKS = 3

        fun isSupportedMediaKey(keyCode: Int): Boolean =
            keyCode == KeyEvent.KEYCODE_HEADSETHOOK ||
                keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
    }
}
