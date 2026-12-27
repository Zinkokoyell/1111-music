package com.zerowaste.music.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

class TtsFeedbackSpeaker(context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var initialized = false
    @Volatile private var speaking = false
    @Volatile private var lastSpokenAt = 0L

    init {
        instances.add(this)
        engine = TextToSpeech(context.applicationContext) { status ->
            initialized = status == TextToSpeech.SUCCESS
            if (initialized) runCatching {
                engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { speaking = true }
                    override fun onDone(utteranceId: String?) { speaking = false }
                    @Suppress("OVERRIDE_DEPRECATION")
                    override fun onError(utteranceId: String?) { speaking = false }
                    override fun onStop(utteranceId: String?, interrupted: Boolean) { speaking = false }
                })
            }
        }
    }

    fun speak(text: String, languageTag: String) {
        if (!initialized || text.isBlank()) return
        val tts = engine ?: return
        val requested = Locale.forLanguageTag(languageTag)
        val locale = if (tts.isLanguageAvailable(requested) >= TextToSpeech.LANG_AVAILABLE) requested
        else Locale.forLanguageTag("en-US")
        if (tts.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) tts.language = locale
        speaking = true
        lastSpokenAt = SystemClock.uptimeMillis()
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "voice-feedback")
    }

    fun stop() {
        speaking = false
        engine?.stop()
    }

    fun shutdown() {
        instances.remove(this)
        stop()
        lastSpokenAt = 0L
        engine?.shutdown()
        engine = null
        initialized = false
    }

    companion object {
        private const val TTS_TAIL_GUARD_MS = 400L
        private val instances = CopyOnWriteArrayList<TtsFeedbackSpeaker>()

        // Stops any in-flight TTS and reports whether the mic should wait for the audio tail to drain.
        fun stopAllForCapture(): Boolean {
            val now = SystemClock.uptimeMillis()
            var tailActive = false
            for (speaker in instances) {
                if (speaker.speaking || now - speaker.lastSpokenAt in 0..TTS_TAIL_GUARD_MS) tailActive = true
                speaker.speaking = false
                speaker.lastSpokenAt = 0L
                speaker.mainHandler.post { runCatching { speaker.engine?.stop() } }
            }
            return tailActive
        }
    }
}
