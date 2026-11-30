package com.example.myassistant.data

import com.example.myassistant.BuildConfig

/**
 * API keys, injected from local.properties → BuildConfig at build time (T-003).
 * Never hardcode keys here. Empty string means "not configured".
 */
object Secrets {
    val geminiApiKey: String get() = BuildConfig.GEMINI_API_KEY

    /** Programmable Search JSON API key (T-057); pair with [searchEngineId]. */
    val searchApiKey: String get() = BuildConfig.SEARCH_API_KEY

    /** Programmable Search engine id ("cx") from programmablesearchengine.google.com (T-057). */
    val searchEngineId: String get() = BuildConfig.SEARCH_ENGINE_ID

    /** Brave Search subscription token (T-057 fallback when Programmable Search is unavailable). */
    val braveApiKey: String get() = BuildConfig.BRAVE_API_KEY

    val hasGeminiKey: Boolean get() = geminiApiKey.isNotBlank()
    val hasSearchKey: Boolean get() = searchApiKey.isNotBlank()
    val hasProgrammableSearch: Boolean get() = searchApiKey.isNotBlank() && searchEngineId.isNotBlank()
    val hasBraveKey: Boolean get() = braveApiKey.isNotBlank()
}
