package com.example.myassistant.core

import java.util.Locale

data class SpeechPreferences(
    val languageTag: String = "",
    val voiceId: String = "",
    val rate: Float = 1f,
    val stitchDictation: Boolean = false,
    val localVoicePreview: Boolean = false,
) {
    fun locale(deviceLocale: Locale = Locale.getDefault()): Locale =
        if (languageTag in LANGUAGE_TAGS) Locale.forLanguageTag(languageTag) else deviceLocale

    fun normalized(): SpeechPreferences {
        val tag = languageTag.takeIf { it.isEmpty() || it in LANGUAGE_TAGS }
        return copy(
            languageTag = tag.orEmpty(),
            voiceId = if (tag == null) "" else voiceId,
            rate = if (rate.isFinite()) rate.coerceIn(MIN_RATE, MAX_RATE) else 1f,
        )
    }

    companion object {
        val LANGUAGE_TAGS = listOf("en-IN", "en-GB", "en-US", "hi-IN", "te-IN", "or-IN")
        const val MIN_RATE = 0.6f
        const val MAX_RATE = 1.5f
    }
}
