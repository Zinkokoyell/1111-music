package com.zerowaste.music.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

class VoiceCommandRecognizer(context: Context) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val mutableState = MutableStateFlow<VoiceUiState>(VoiceUiState.Idle)
    val state: StateFlow<VoiceUiState> = mutableState.asStateFlow()
    private val mutableRmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = mutableRmsLevel.asStateFlow()
    private val mutablePartialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = mutablePartialTranscript.asStateFlow()
    private var recognizer: SpeechRecognizer? = null
    private var languageTag: String = ""
    private var pendingStart: Runnable? = null
    private var uiPreviewMode = false

    fun startListening(languageTag: String): StateFlow<VoiceUiState> {
        handler.post {
            mutablePartialTranscript.value = ""
            if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                mutableState.value = VoiceUiState.Error("Speech recognition is unavailable on this device.")
                return@post
            }
            destroyOnMain()
            uiPreviewMode = consumeUiPreviewRequest()
            this.languageTag = languageTag
            mutableRmsLevel.value = 0f
            val ttsTailActive = TtsFeedbackSpeaker.stopAllForCapture()
            val begin = Runnable {
                pendingStart = null
                try {
                    if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                        mutableState.value = VoiceUiState.Error("Speech recognition is unavailable on this device.")
                        return@Runnable
                    }
                    val speechRecognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
                    recognizer = speechRecognizer
                    speechRecognizer.setRecognitionListener(listener)
                    mutablePartialTranscript.value = ""
                    mutableState.value = VoiceUiState.Listening("")
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
                        putExtra(
                            RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                            COMPLETE_SILENCE_LENGTH_MS
                        )
                        putExtra(
                            RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                            POSSIBLY_COMPLETE_SILENCE_LENGTH_MS
                        )
                    }
                    speechRecognizer.startListening(intent)
                } catch (exception: Exception) {
                    mutableState.value = VoiceUiState.Error(exception.localizedMessage ?: "Unable to start speech recognition.")
                    destroyOnMain()
                }
            }
            if (ttsTailActive) {
                pendingStart = begin
                handler.postDelayed(begin, TTS_TAIL_SETTLE_MS)
            } else {
                begin.run()
            }
        }
        return state
    }

    fun stopListening() = handler.post {
        mutablePartialTranscript.value = ""
        recognizer?.stopListening()
    }
    fun cancel() = handler.post {
        destroyOnMain()
        mutableRmsLevel.value = 0f
        mutablePartialTranscript.value = ""
        mutableState.value = VoiceUiState.Idle
    }
    fun destroy() = handler.post { destroyOnMain() }

    private fun destroyOnMain() {
        uiPreviewMode = false
        pendingStart?.let { handler.removeCallbacks(it) }
        pendingStart = null
        val current = recognizer
        recognizer = null
        if (current != null) {
            try {
                current.cancel()
            } catch (exception: IllegalStateException) {
                Log.w(TAG, "Unable to cancel speech recognition during cleanup", exception)
            }
            try {
                current.destroy()
            } catch (exception: IllegalStateException) {
                Log.w(TAG, "Unable to destroy speech recognizer", exception)
            }
        }
    }

    fun dismissError(message: String) {
        handler.post {
            if (mutableState.value == VoiceUiState.Error(message)) {
                mutableState.value = VoiceUiState.Idle
            }
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            Log.d(TAG, "Ready for speech")
            mutableRmsLevel.value = 0f
            mutableState.value = VoiceUiState.Listening("")
        }
        override fun onBeginningOfSpeech() {
            Log.d(TAG, "Speech began")
        }
        override fun onRmsChanged(rmsdB: Float) {
            val currentState = mutableState.value
            if (currentState is VoiceUiState.Listening) {
                val rmsLevel = normalizeRmsDb(rmsdB)
                mutableRmsLevel.value = rmsLevel
                if (kotlin.math.abs(rmsLevel - currentState.rmsLevel) >= RMS_UPDATE_THRESHOLD) {
                    mutableState.value = currentState.copy(rmsLevel = rmsLevel)
                }
            }
        }
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() {
            Log.d(TAG, "Speech ended")
        }
        override fun onError(error: Int) {
            Log.d(TAG, "Recognition error: $error")
            mutableRmsLevel.value = 0f
            mutablePartialTranscript.value = ""
            mutableState.value = VoiceUiState.Error(errorMessage(error, languageTag))
            destroyOnMain()
        }
        override fun onResults(results: Bundle?) {
            Log.d(TAG, "Final results received")
            val transcript = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            val preview = uiPreviewMode
            mutableRmsLevel.value = 0f
            mutablePartialTranscript.value = ""
            when {
                transcript.isBlank() -> mutableState.value = VoiceUiState.Error("No speech was recognized.")
                preview -> {
                    mutableUiPreviewTranscript.value = transcript
                    mutableState.value = VoiceUiState.Idle
                }
                else -> mutableState.value = VoiceUiState.Result(transcript)
            }
            destroyOnMain()
        }
        override fun onPartialResults(partialResults: Bundle?) {
            Log.d(TAG, "Partial results received")
            val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            mutablePartialTranscript.value = partial
            val rmsLevel = (mutableState.value as? VoiceUiState.Listening)?.rmsLevel ?: 0f
            mutableState.value = VoiceUiState.Listening(partial, rmsLevel)
        }
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun errorMessage(error: Int, languageTag: String): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "Audio recording failed."
        SpeechRecognizer.ERROR_CLIENT -> "Speech recognition was interrupted."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
        SpeechRecognizer.ERROR_NETWORK -> "Network error during speech recognition."
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition timed out waiting for network."
        SpeechRecognizer.ERROR_NO_MATCH -> "No speech matched. Please try again."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognition is busy. Please try again."
        SpeechRecognizer.ERROR_SERVER -> "Speech recognition service failed."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech was heard. Please try again."
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "Too many voice requests. Please try again shortly."
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "Speech recognition service disconnected. Please try again."
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> if (languageTag.isMyanmarLocale()) {
            "Burmese voice needs internet. Switch to en-US or type."
        } else {
            "Voice language unavailable offline. Check internet or type."
        }
        SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT -> "Unable to check voice language support. Check internet or type."
        else -> "Speech recognition failed (error $error)."
    }

    companion object {
        private const val TAG = "VoiceCommandRecognizer"
        const val COMPLETE_SILENCE_LENGTH_MS = 3_000L
        const val POSSIBLY_COMPLETE_SILENCE_LENGTH_MS = 2_200L
        private const val RMS_UPDATE_THRESHOLD = 0.05f
        private const val TTS_TAIL_SETTLE_MS = 400L
        private const val UI_PREVIEW_REQUEST_TTL_MS = 2_000L

        private val mutableUiPreviewTranscript = MutableStateFlow<String?>(null)
        val uiPreviewTranscript: StateFlow<String?> = mutableUiPreviewTranscript.asStateFlow()

        @Volatile
        private var uiPreviewRequestedAt = 0L

        fun requestUiPreview() {
            uiPreviewRequestedAt = SystemClock.elapsedRealtime()
        }

        fun consumeUiPreview() {
            mutableUiPreviewTranscript.value = null
        }

        private fun consumeUiPreviewRequest(): Boolean {
            val requestedAt = uiPreviewRequestedAt
            uiPreviewRequestedAt = 0L
            return requestedAt != 0L && SystemClock.elapsedRealtime() - requestedAt <= UI_PREVIEW_REQUEST_TTL_MS
        }
    }
}

private fun String.isMyanmarLocale(): Boolean {
    val locale = Locale.forLanguageTag(replace('_', '-'))
    return locale.language.equals("my", ignoreCase = true) &&
        locale.country.equals("MM", ignoreCase = true)
}

fun normalizeRmsDb(rmsdB: Float): Float = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
