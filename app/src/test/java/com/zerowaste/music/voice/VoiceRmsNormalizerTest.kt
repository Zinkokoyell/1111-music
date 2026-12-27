package com.zerowaste.music.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceRmsNormalizerTest {
    @Test
    fun normalizeRmsDbClampsAndScalesExpectedValues() {
        assertEquals(0f, normalizeRmsDb(-5f), 0f)
        assertEquals(0.5f, normalizeRmsDb(4f), 0f)
        assertEquals(1f, normalizeRmsDb(15f), 0f)
    }
}
