package com.zerowaste.music.core.text

import org.junit.Assert.assertEquals
import org.junit.Test

class TextNormalizerTest {
    @Test
    fun normalizesWhitespaceCaseAndUnicode() {
        assertEquals("café မြန်မာ", TextNormalizer.normalize("  Cafe\u0301\t မြန်မာ  "))
    }

    @Test
    fun preservesBurmeseScript() {
        assertEquals("မြန်မာသီချင်း", TextNormalizer.normalize(" မြန်မာသီချင်း "))
    }
    @Test
    fun stripsMyanmarSentencePunctuationWithoutRemovingCombiningMarks() {
        assertEquals("\u1000\u103b\u1031\u102c\u103a", TextNormalizer.normalize("\u1000\u103b\u1031\u102c\u103a\u104b"))
        assertEquals("\u1000\u103b\u1031\u102c\u103a", TextNormalizer.normalize("\u1000\u103b\u1031\u102c\u103a\u104a"))
    }}
