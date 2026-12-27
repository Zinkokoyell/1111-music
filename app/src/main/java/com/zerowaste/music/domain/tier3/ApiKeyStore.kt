package com.zerowaste.music.domain.tier3

import android.content.Context
import android.content.SharedPreferences

class ApiKeyStore(
    private val prefs: SharedPreferences,
    private val proxyUrl: String = com.zerowaste.music.BuildConfig.TIER3_PROXY_URL,
    private val proxyToken: String = com.zerowaste.music.BuildConfig.TIER3_PROXY_TOKEN
) {
    constructor(context: Context) : this(
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    fun getPersonalKey(): String = prefs.getString(KEY_GEMINI_API_KEY, null)?.trim().orEmpty()

    fun getApiKey(): String = getPersonalKey()

    fun saveApiKey(rawKey: String) {
        val trimmed = rawKey.trim()
        prefs.edit().apply {
            if (trimmed.isEmpty()) {
                remove(KEY_GEMINI_API_KEY)
            } else {
                putString(KEY_GEMINI_API_KEY, trimmed)
            }
        }.apply()
    }

    fun hasPersonalKey(): Boolean = getPersonalKey().isNotEmpty()

    fun hasProxyConfigured(): Boolean = proxyUrl.isNotBlank()

    fun isProxyConfigured(): Boolean = hasProxyConfigured()

    fun isTier3Available(): Boolean = hasPersonalKey() || hasProxyConfigured()

    fun hasApiKey(): Boolean = isTier3Available()

    fun isUsingCustomKey(): Boolean =
        !prefs.getString(KEY_GEMINI_API_KEY, null).isNullOrBlank()

    companion object {
        private const val PREFS_NAME = "zerowaste_tier3_prefs"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
    }
}
