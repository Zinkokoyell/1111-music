package com.zerowaste.music.domain.tier2

import org.junit.Assert.assertEquals
import org.junit.Test

class BurmesePhoneticTransliteratorTest {

    @Test
    fun transliteratesASinPyayParSay() {
        assertEquals(
            "a sin pyay par say",
            BurmesePhoneticTransliterator.transliterate("အဆင်ပြေပါစေ")
        )
    }

    @Test
    fun transliteratesAPawYanMyar() {
        assertEquals(
            "a paw yan myar",
            BurmesePhoneticTransliterator.transliterate("အပေါ်ယံများ")
        )
    }

    @Test
    fun transliteratesMyoGyi() {
        assertEquals(
            "myo gyi",
            BurmesePhoneticTransliterator.transliterate("မျိုးကြီး")
        )
    }

    @Test
    fun preservesAsciiInMixedInput() {
        assertEquals(
            "play myo gyi",
            BurmesePhoneticTransliterator.transliterate("Play မျိုးကြီး")
        )
    }
}
