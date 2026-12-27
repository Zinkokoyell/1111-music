package com.zerowaste.music.player.dsp

import android.content.Context

class EqSettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): EqUiState {
        val enabled = prefs.getBoolean(KEY_ENABLED, false)
        val mode = prefs.getString(KEY_MODE, null)
            ?.let { runCatching { EqMode.valueOf(it) }.getOrNull() }
            ?: EqMode.CUSTOM
        val storedBands = prefs.getString(KEY_CUSTOM_BANDS, null)
            ?.split(',')
            ?.mapNotNull { it.toFloatOrNull() }
            ?.takeIf { it.size == EqPreset.BAND_COUNT }
            ?.map(EqPreset::clampGain)
            ?: EqPreset.FLAT_BANDS
        return EqUiState(
            enabled = enabled,
            mode = mode,
            customBandsDb = storedBands
        )
    }

    fun save(state: EqUiState) {
        val serializedBands = state.customBandsDb
            .take(EqPreset.BAND_COUNT)
            .let { list ->
                if (list.size == EqPreset.BAND_COUNT) list else EqPreset.FLAT_BANDS
            }
            .joinToString(",")
        prefs.edit()
            .putBoolean(KEY_ENABLED, state.enabled)
            .putString(KEY_MODE, state.mode.name)
            .putString(KEY_CUSTOM_BANDS, serializedBands)
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "eq_settings"
        const val KEY_ENABLED = "enabled"
        const val KEY_MODE = "mode"
        const val KEY_CUSTOM_BANDS = "custom_bands_db"
    }
}
