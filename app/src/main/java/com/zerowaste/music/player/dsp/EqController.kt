package com.zerowaste.music.player.dsp

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class EqController private constructor(
    private val store: EqSettingsStore?
) {
    val audioProcessor = SixteenBandEqAudioProcessor()

    private val _uiState = MutableStateFlow(store?.load() ?: EqUiState())
    val uiState: StateFlow<EqUiState> = _uiState.asStateFlow()

    init {
        syncProcessor(_uiState.value)
    }

    fun setEnabled(enabled: Boolean) {
        updateState(_uiState.value.copy(enabled = enabled))
    }

    fun selectMode(mode: EqMode) {
        val current = _uiState.value
        val nextMode = if (mode != EqMode.CUSTOM && current.mode == mode) {
            EqMode.CUSTOM
        } else {
            mode
        }
        updateState(current.copy(mode = nextMode))
    }

    fun setCustomBandGain(index: Int, gainDb: Float) {
        if (index !in 0 until EqPreset.BAND_COUNT) return

        val current = _uiState.value
        val updated = current.activeBandsDb.toMutableList()
        updated[index] = EqPreset.clampGain(gainDb)
        updateState(current.copy(mode = EqMode.CUSTOM, customBandsDb = updated))
    }

    fun resetFlat() {
        updateState(
            _uiState.value.copy(
                mode = EqMode.CUSTOM,
                customBandsDb = EqPreset.FLAT_BANDS
            )
        )
    }

    private fun updateState(next: EqUiState) {
        _uiState.value = next
        syncProcessor(next)
        store?.save(next)
    }

    private fun syncProcessor(state: EqUiState) {
        audioProcessor.updateParams(
            enabled = state.enabled,
            preampDb = state.preampDb,
            bandsDb = state.activeBandsDb
        )
    }

    companion object {
        @Volatile
        private var instance: EqController? = null

        fun getInstance(context: Context): EqController {
            return instance ?: synchronized(this) {
                instance ?: EqController(EqSettingsStore(context.applicationContext)).also {
                    instance = it
                }
            }
        }

        internal fun createForTest(): EqController = EqController(store = null)
    }
}
