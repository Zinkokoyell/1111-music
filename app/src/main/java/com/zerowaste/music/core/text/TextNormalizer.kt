package com.zerowaste.music.core.text

import java.text.Normalizer
import java.util.Locale

object TextNormalizer {
    fun normalize(raw: String): String =
        Normalizer.normalize(raw, Normalizer.Form.NFC)
            .trim()
            .replace(Regex("\\s+"), " ")
            .replace(Regex("[\\u104A\\u104B.!?,…]+"), "")
            .trim()
            .lowercase(Locale.ROOT)
}
