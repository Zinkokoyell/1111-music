package com.zerowaste.music.player.dsp

data class EqUiState(
    val enabled: Boolean = false,
    val mode: EqMode = EqMode.CUSTOM,
    val customBandsDb: List<Float> = EqPreset.FLAT_BANDS
) {
    val activeBandsDb: List<Float>
        get() = EqPreset.presetBands(mode) ?: customBandsDb

    val preampDb: Float
        get() = EqPreset.preampDbFor(mode, activeBandsDb)
}
