package com.zerowaste.music.player.dsp

import kotlin.math.max

enum class EqMode(val label: String) {
    BASS_BOOSTED("Bass Boosted"),
    INSTRUMENT_SPECIAL("Instrument Special"),
    ROCK("Rock"),
    CUSTOM("Custom")
}

object EqPreset {
    const val BAND_COUNT = 16
    const val MIN_GAIN_DB = -12f
    const val MAX_GAIN_DB = 12f
    const val MIN_CUSTOM_PREAMP_DB = -9f

    val frequenciesHz: FloatArray = floatArrayOf(
        32f, 48f, 64f, 96f, 125f, 180f, 250f, 350f,
        500f, 750f, 1000f, 2000f, 4000f, 6000f, 8000f, 16000f
    )

    val frequencyLabels: List<String> = listOf(
        "32", "48", "64", "96", "125", "180", "250", "350",
        "500", "750", "1k", "2k", "4k", "6k", "8k", "16k"
    )

    val BASS_BOOSTED_BANDS: List<Float> = listOf(
        5.5f, 6.5f, 6.0f, 4.5f, 3.0f, 1.0f, -1.0f, -1.5f,
        -0.5f, 0.0f, 0.5f, 0.8f, 1.2f, 1.0f, 0.8f, 0.5f
    )

    val INSTRUMENT_SPECIAL_BANDS: List<Float> = listOf(
        -1.0f, -0.5f, 0.0f, 0.5f, 1.0f, 1.5f, 1.5f, 1.0f,
        0.8f, 1.5f, 2.2f, 2.8f, 3.2f, 3.5f, 3.0f, 2.5f
    )

    val ROCK_BANDS: List<Float> = listOf(
        2.0f, 3.5f, 4.5f, 4.0f, 2.5f, 0.5f, -1.5f, -2.0f,
        -1.5f, 0.0f, 1.0f, 2.5f, 3.5f, 4.0f, 3.0f, 2.5f
    )

    val FLAT_BANDS: List<Float> = List(BAND_COUNT) { 0f }

    fun presetBands(mode: EqMode): List<Float>? = when (mode) {
        EqMode.BASS_BOOSTED -> BASS_BOOSTED_BANDS
        EqMode.INSTRUMENT_SPECIAL -> INSTRUMENT_SPECIAL_BANDS
        EqMode.ROCK -> ROCK_BANDS
        EqMode.CUSTOM -> null
    }

    fun preampDbFor(mode: EqMode, bandsDb: List<Float>): Float = when (mode) {
        EqMode.BASS_BOOSTED -> -4.5f
        EqMode.INSTRUMENT_SPECIAL -> -2.5f
        EqMode.ROCK -> -3.5f
        EqMode.CUSTOM -> (-max(0f, bandsDb.maxOrNull() ?: 0f) * 0.7f)
            .coerceAtLeast(MIN_CUSTOM_PREAMP_DB)
    }

    fun clampGain(gainDb: Float): Float = gainDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
}
