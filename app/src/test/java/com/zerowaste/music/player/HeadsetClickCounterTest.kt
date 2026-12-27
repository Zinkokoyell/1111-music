package com.zerowaste.music.player

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadsetClickCounterTest {
    @Test
    fun oneClickResolvesToPlayPause() {
        val counter = HeadsetClickCounter()

        assertEquals(HeadsetClickAction.PENDING, counter.registerClick(0L))
        assertEquals(HeadsetClickAction.PLAY_PAUSE, counter.resolvePendingClicks())
    }

    @Test
    fun twoClicksResolveToNextTrack() {
        val counter = HeadsetClickCounter()

        assertEquals(HeadsetClickAction.PENDING, counter.registerClick(0L))
        assertEquals(HeadsetClickAction.PENDING, counter.registerClick(500L))
        assertEquals(HeadsetClickAction.NEXT_TRACK, counter.resolvePendingClicks())
    }

    @Test
    fun threeClicksWithinWindowTriggerVoice() {
        val counter = HeadsetClickCounter()

        assertEquals(HeadsetClickAction.PENDING, counter.registerClick(0L))
        assertEquals(HeadsetClickAction.PENDING, counter.registerClick(320L))
        assertEquals(HeadsetClickAction.TRIPLE_CLICK, counter.registerClick(670L))
        assertEquals(HeadsetClickAction.PENDING, counter.resolvePendingClicks())
    }

    @Test
    fun timeoutResetsThePendingClickCount() {
        val counter = HeadsetClickCounter()

        assertEquals(HeadsetClickAction.PENDING, counter.registerClick(0L))
        assertEquals(HeadsetClickAction.PENDING, counter.registerClick(501L))
        assertEquals(HeadsetClickAction.PLAY_PAUSE, counter.resolvePendingClicks())

        assertEquals(HeadsetClickAction.PENDING, counter.registerClick(1_000L))
        assertEquals(HeadsetClickAction.PENDING, counter.registerClick(1_501L))
        assertEquals(HeadsetClickAction.PLAY_PAUSE, counter.resolvePendingClicks())
    }

    @Test
    fun supportsHeadsetAndMediaPlayPauseKeysOnly() {
        assertTrue(HeadsetClickCounter.isSupportedMediaKey(KeyEvent.KEYCODE_HEADSETHOOK))
        assertTrue(HeadsetClickCounter.isSupportedMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertFalse(HeadsetClickCounter.isSupportedMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT))
    }
}
