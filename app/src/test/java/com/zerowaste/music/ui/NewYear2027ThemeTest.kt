package com.zerowaste.music.ui

import java.time.LocalDate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NewYear2027ThemeTest {
    @Test
    fun dateGate_boundaryDates() {
        assertFalse(isNewYear2027Window(LocalDate.of(2026, 12, 27)))
        assertTrue(isNewYear2027Window(LocalDate.of(2026, 12, 28)))
        assertTrue(isNewYear2027Window(LocalDate.of(2027, 1, 5)))
        assertFalse(isNewYear2027Window(LocalDate.of(2027, 1, 6)))
    }
}
