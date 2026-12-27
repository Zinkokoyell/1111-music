package com.zerowaste.music.voice

import com.zerowaste.music.domain.tier3.OrchestratorOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SyncedVoiceEvent(
    val transcript: String,
    val outcome: OrchestratorOutcome,
    val timestampMs: Long
)

object VoiceCommandSyncBus {
    private val mutableEvents = MutableStateFlow<SyncedVoiceEvent?>(null)
    val events: StateFlow<SyncedVoiceEvent?> = mutableEvents.asStateFlow()

    fun publish(transcript: String, outcome: OrchestratorOutcome, timestampMs: Long) {
        mutableEvents.value = SyncedVoiceEvent(transcript, outcome, timestampMs)
    }
}
