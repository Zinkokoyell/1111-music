package com.zerowaste.music.voice

import android.content.Context
import android.content.SharedPreferences

class VoiceSettingsStore(context: Context) {
    private val preferences: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    var languageTag: String
        get() = preferences.getString(KEY_LANGUAGE_TAG, DEFAULT_LANGUAGE_TAG)
            ?.takeIf { it == BURMESE_LANGUAGE_TAG || it == ENGLISH_LANGUAGE_TAG }
            ?: DEFAULT_LANGUAGE_TAG
        set(value) {
            require(value == BURMESE_LANGUAGE_TAG || value == ENGLISH_LANGUAGE_TAG)
            preferences.edit().putString(KEY_LANGUAGE_TAG, value).apply()
        }

    var ttsEnabled: Boolean
        get() = preferences.getBoolean(KEY_TTS_ENABLED, false)
        set(value) {
            preferences.edit().putBoolean(KEY_TTS_ENABLED, value).apply()
        }

    companion object {
        const val DEFAULT_LANGUAGE_TAG = "my-MM"
        const val BURMESE_LANGUAGE_TAG = "my-MM"
        const val ENGLISH_LANGUAGE_TAG = "en-US"

        private const val PREFERENCES_NAME = "voice_settings"
        private const val KEY_LANGUAGE_TAG = "language_tag"
        private const val KEY_TTS_ENABLED = "tts_enabled"
    }
}
