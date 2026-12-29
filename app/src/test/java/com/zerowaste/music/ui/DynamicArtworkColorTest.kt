package com.zerowaste.music.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicArtworkColorTest {
    private val TOL = 0.01f

    private fun value(c: Color): Float = maxOf(c.red, c.green, c.blue)
    private fun saturation(c: Color): Float {
        val mx = maxOf(c.red, c.green, c.blue)
        val mn = minOf(c.red, c.green, c.blue)
        return if (mx > 0f) (mx - mn) / mx else 0f
    }
    private fun argb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun fallbackUsesNeutralDarkSlate() {
        val fallback = DynamicArtworkColors.Fallback
        assertTrue(fallback.isFallback)
        assertEquals(DynamicArtworkColors.FallbackDark, fallback.dominant)
        assertEquals(DynamicArtworkColors.FallbackVibrant, fallback.vibrant)
        assertEquals(DynamicArtworkColors.FallbackMuted, fallback.muted)
        assertEquals(fallback, DynamicArtworkColors.extract(IntArray(0)))
    }

    @Test
    fun toneMapOrbPreservesSaturationAndValueBounds() {
        val neon = DynamicArtworkColors.toneMapOrb(Color(0xFF00FF66))
        assertTrue(saturation(neon) in (0.50f - TOL)..(0.88f + TOL))
        assertTrue(value(neon) in (0.30f - TOL)..(0.48f + TOL))

        val pastel = DynamicArtworkColors.toneMapOrb(Color(0xFFFFD0DC))
        assertTrue(saturation(pastel) in (0.50f - TOL)..(0.88f + TOL))
        assertTrue(value(pastel) in (0.30f - TOL)..(0.48f + TOL))
    }

    @Test
    fun extractIgnoresWhiteAndPrefersRichChromaticBins() {
        val white = argb(252, 252, 252)
        val coral = argb(250, 95, 110)
        val aqua = argb(30, 195, 210)
        val beige = argb(215, 200, 180)
        val pixels = IntArray(200) {
            when {
                it < 120 -> white
                it < 150 -> beige
                it < 180 -> coral
                else -> aqua
            }
        }
        val palette = DynamicArtworkColors.extract(pixels)
        assertFalse(palette.isFallback)
        assertTrue(saturation(palette.dominant) in (0.50f - TOL)..(0.88f + TOL))
        assertTrue(value(palette.dominant) in (0.30f - TOL)..(0.48f + TOL))
        assertTrue(saturation(palette.vibrant) in (0.50f - TOL)..(0.88f + TOL))
        assertTrue(value(palette.vibrant) in (0.30f - TOL)..(0.48f + TOL))
        assertTrue(saturation(palette.muted) >= 0.35f - TOL)
        assertTrue(value(palette.muted) in (0.08f - TOL)..(0.14f + TOL))
        val hueGap = DynamicArtworkColors.hueDistance(
            DynamicArtworkColors.hueOf(palette.dominant),
            DynamicArtworkColors.hueOf(palette.vibrant)
        )
        assertTrue(hueGap >= 35f - TOL)
    }

    @Test
    fun extractMonochromaticUsesAnalogousSecondary() {
        val blue = argb(30, 80, 230)
        val pixels = IntArray(100) { blue }
        val palette = DynamicArtworkColors.extract(pixels)
        assertFalse(palette.isFallback)
        val hueGap = DynamicArtworkColors.hueDistance(
            DynamicArtworkColors.hueOf(palette.dominant),
            DynamicArtworkColors.hueOf(palette.vibrant)
        )
        assertTrue(hueGap >= 35f - TOL)
    }

    @Test
    fun extractHandlesBlackAndWhiteAndTransparentCovers() {
        val white = IntArray(100) { argb(255, 255, 255) }
        assertEquals(DynamicArtworkColors.Fallback, DynamicArtworkColors.extract(white))

        val mostlyGray = IntArray(100) { if (it < 2) argb(255, 0, 0) else argb(128, 128, 128) }
        assertEquals(DynamicArtworkColors.Fallback, DynamicArtworkColors.extract(mostlyGray))

        val transparent = IntArray(16) { 0x00FFFFFF }
        assertEquals(DynamicArtworkColors.Fallback, DynamicArtworkColors.extract(transparent))
    }
}
