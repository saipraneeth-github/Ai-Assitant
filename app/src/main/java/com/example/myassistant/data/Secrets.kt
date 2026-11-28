package com.example.myassistant.data

import com.example.myassistant.BuildConfig

/**
 * API keys, injected from local.properties → BuildConfig at build time (T-003).
 * Never hardcode keys here. Empty string means "not configured".
 */
object Secrets {
    val geminiApiKey: String get() = BuildConfig.GEMINI_API_KEY
    val searchApiKey: String get() = BuildConfig.SEARCH_API_KEY

    val hasGeminiKey: Boolean get() = geminiApiKey.isNotBlank()
    val hasSearchKey: Boolean get() = searchApiKey.isNotBlank()
}
