package com.zerowaste.music.voice

sealed interface VoiceUiState {
    data object Idle : VoiceUiState
    data class Listening(val partialText: String, val rmsLevel: Float = 0f) : VoiceUiState
    data class Result(val transcript: String) : VoiceUiState
    data class Error(val message: String) : VoiceUiState
}
