package com.zerowaste.music.domain.tier2

import java.util.Locale

object BurmesePhoneticTransliterator {

    private const val VIRAMA = '\u1039'
    private const val ASAT = '\u103A'
    private const val YA_PIN = '\u103B'
    private const val YA_YIT = '\u103C'
    private const val WA_HSWE = '\u103D'
    private const val HA_HTO = '\u103E'
    private const val ANUSVARA = '\u1036'
    private const val DOT_BELOW = '\u1037'
    private const val VISARGA = '\u1038'
    private const val AA_TALL = '\u102B'
    private const val AA = '\u102C'
    private const val I = '\u102D'
    private const val II = '\u102E'
    private const val U = '\u102F'
    private const val UU = '\u1030'
    private const val E = '\u1031'
    private const val AI = '\u1032'

    private val consonants = mapOf(
        '\u1000' to "k",
        '\u1001' to "kh",
        '\u1002' to "g",
        '\u1003' to "g",
        '\u1004' to "ng",
        '\u1005' to "s",
        '\u1006' to "s",
        '\u1007' to "z",
        '\u1008' to "z",
        '\u1009' to "ny",
        '\u100A' to "ny",
        '\u100B' to "t",
        '\u100C' to "ht",
        '\u100D' to "d",
        '\u100E' to "d",
        '\u100F' to "n",
        '\u1010' to "t",
        '\u1011' to "ht",
        '\u1012' to "d",
        '\u1013' to "d",
        '\u1014' to "n",
        '\u1015' to "p",
        '\u1016' to "ph",
        '\u1017' to "b",
        '\u1018' to "b",
        '\u1019' to "m",
        '\u101A' to "y",
        '\u101B' to "y",
        '\u101C' to "l",
        '\u101D' to "w",
        '\u101E' to "th",
        '\u101F' to "h",
        '\u1020' to "l",
        '\u1021' to "",
        '\u103F' to "th"
    )

    private val independentVowels = mapOf(
        '\u1023' to "i",
        '\u1024' to "i",
        '\u1025' to "u",
        '\u1026' to "oo",
        '\u1027' to "ay",
        '\u1029' to "aw",
        '\u102A' to "aw"
    )

    private fun isConsonant(ch: Char): Boolean = ch in consonants
    private fun isIndependentVowel(ch: Char): Boolean = ch in independentVowels
    private fun isMedial(ch: Char): Boolean = ch in '\u103B'..'\u103E'
    private fun isVowelOrTone(ch: Char): Boolean =
        ch in '\u102B'..'\u1038'

    fun transliterate(input: String): String {
        if (input.isBlank()) return ""
        val tokens = mutableListOf<String>()
        val asciiBuffer = StringBuilder()

        fun flushAscii() {
            if (asciiBuffer.isNotEmpty()) {
                tokens += asciiBuffer.toString().lowercase(Locale.ROOT)
                asciiBuffer.clear()
            }
        }

        var i = 0
        val len = input.length
        while (i < len) {
            val ch = input[i]
            if (isIndependentVowel(ch)) {
                flushAscii()
                tokens += independentVowels.getValue(ch)
                i++
                continue
            }
            if (!isConsonant(ch)) {
                if (ch.isWhitespace()) {
                    flushAscii()
                } else if (ch !in '\u1000'..'\u109F') {
                    asciiBuffer.append(ch)
                }
                i++
                continue
            }

            flushAscii()
            val onsetChar = ch
            i++

            // Stacked consonant via virama
            while (i + 1 < len && input[i] == VIRAMA && isConsonant(input[i + 1])) {
                i += 2
            }

            // Medials
            var hasYa = false
            var hasYaYit = false
            var hasWa = false
            var hasHa = false
            while (i < len && isMedial(input[i])) {
                when (input[i]) {
                    YA_PIN -> hasYa = true
                    YA_YIT -> {
                        hasYa = true
                        hasYaYit = true
                    }
                    WA_HSWE -> hasWa = true
                    HA_HTO -> hasHa = true
                }
                i++
            }

            // Vowel signs
            var hasAa = false
            var hasI = false
            var hasIi = false
            var hasU = false
            var hasUu = false
            var hasE = false
            var hasAi = false
            var hasAnusvara = false
            var hasAsatAfterVowel = false

            while (i < len && (isVowelOrTone(input[i]) || input[i] == ASAT)) {
                when (input[i]) {
                    AA_TALL, AA -> hasAa = true
                    I -> hasI = true
                    II -> hasIi = true
                    U -> hasU = true
                    UU -> hasUu = true
                    E -> hasE = true
                    AI -> hasAi = true
                    ANUSVARA -> hasAnusvara = true
                    ASAT -> hasAsatAfterVowel = true
                    DOT_BELOW, VISARGA -> Unit
                }
                i++
            }

            // Optional coda consonant + asat (e.g., င်, န်, မ်, က်, တ်, ပ်, စ်, ယ်, ဉ်, ည်)
            var codaChar: Char? = null
            if (i + 1 < len && isConsonant(input[i]) && input[i + 1] == ASAT) {
                codaChar = input[i]
                i += 2
                while (i < len && (input[i] == DOT_BELOW || input[i] == VISARGA)) {
                    i++
                }
            }

            val onset = resolveOnset(onsetChar, hasYa, hasYaYit, hasWa, hasHa, hasIi)
            val rime = resolveRime(
                hasAa = hasAa,
                hasI = hasI,
                hasIi = hasIi,
                hasU = hasU,
                hasUu = hasUu,
                hasE = hasE,
                hasAi = hasAi,
                hasAnusvara = hasAnusvara,
                hasAsatAfterVowel = hasAsatAfterVowel,
                hasWa = hasWa,
                codaChar = codaChar
            )
            val syllable = (onset + rime).ifEmpty { "a" }
            tokens += syllable
        }
        flushAscii()
        return tokens.joinToString(" ").replace(Regex("\\s+"), " ").trim()
    }

    private fun resolveOnset(
        onsetChar: Char,
        hasYa: Boolean,
        hasYaYit: Boolean,
        hasWa: Boolean,
        hasHa: Boolean,
        hasIi: Boolean
    ): String {
        val base = when {
            onsetChar == '\u1001' && hasYa -> "ch"
            onsetChar == '\u1000' && hasYaYit && hasIi -> "gy"
            onsetChar == '\u1002' && hasYa -> "gy"
            onsetChar == '\u101B' && hasHa -> "sh"
            onsetChar == '\u101E' && hasHa -> "th"
            hasHa && onsetChar in setOf('\u1004', '\u100A', '\u1014', '\u1019', '\u101C', '\u101D') ->
                "h" + consonants.getValue(onsetChar)
            else -> {
                val c = consonants[onsetChar].orEmpty()
                if (hasYa) "${c}y" else c
            }
        }
        return if (hasWa && onsetChar != '\u101D') "${base}w" else base
    }

    private fun resolveRime(
        hasAa: Boolean,
        hasI: Boolean,
        hasIi: Boolean,
        hasU: Boolean,
        hasUu: Boolean,
        hasE: Boolean,
        hasAi: Boolean,
        hasAnusvara: Boolean,
        hasAsatAfterVowel: Boolean,
        hasWa: Boolean,
        codaChar: Char?
    ): String {
        if (codaChar != null) {
            return resolveCodaRime(codaChar, hasAa, hasI, hasU, hasE, hasWa)
        }
        return when {
            hasE && hasAa -> "aw" // both ော and ော်
            hasI && hasU && hasAnusvara -> "one"
            hasI && hasU -> "o"
            hasAnusvara -> "an"
            hasE -> "ay"
            hasAi -> "e"
            hasAa -> "ar"
            hasI || hasIi -> "i"
            hasU || hasUu -> "u"
            hasAsatAfterVowel -> ""
            else -> "a"
        }
    }

    private fun resolveCodaRime(
        coda: Char,
        hasAa: Boolean,
        hasI: Boolean,
        hasU: Boolean,
        hasE: Boolean,
        hasWa: Boolean
    ): String = when {
        // ောင် / ောက်
        hasE && hasAa && coda == '\u1004' -> "aung"
        hasE && hasAa && coda == '\u1000' -> "auk"
        // ိုင် / ိုက်
        hasI && hasU && coda == '\u1004' -> "aing"
        hasI && hasU && coda == '\u1000' -> "ike"
        // ိန် / ိမ် / ိတ် / ိပ်
        hasI && (coda == '\u1014' || coda == '\u1019') -> "ein"
        hasI && (coda == '\u1010' || coda == '\u1015') -> "eik"
        // ုန် / ုမ် / ုတ် / ုပ်
        hasU && (coda == '\u1014' || coda == '\u1019') -> "one"
        hasU && (coda == '\u1010' || coda == '\u1015') -> "ote"
        // ွင် / ွန် / ွတ်
        hasWa && coda == '\u1004' -> "in"
        hasWa && (coda == '\u1014' || coda == '\u1019') -> "un"
        hasWa && (coda == '\u1010' || coda == '\u1015') -> "ut"
        // Inherent vowel + coda
        coda == '\u1004' || coda == '\u1009' -> "in"
        coda == '\u100A' -> "i"
        coda == '\u1014' || coda == '\u1019' -> "an"
        coda == '\u1010' || coda == '\u1015' -> "at"
        coda == '\u1000' -> "et"
        coda == '\u1005' -> "it"
        coda == '\u101A' -> "al"
        else -> ""
    }
}
