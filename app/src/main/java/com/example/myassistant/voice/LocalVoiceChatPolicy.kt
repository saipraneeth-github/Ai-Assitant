package com.example.myassistant.voice

import com.example.myassistant.core.SpeechPreferences
import com.example.myassistant.core.SpeechRequest
import java.util.Locale

internal enum class LocalVoiceChatModel { ENGLISH_GENERAL, INDIC_DEDICATED }

/**
 * Choose the opt-in recorder path before touching the mic. This does not consult web settings,
 * provider availability or guesses about what the user said. The chosen tag stays on the turn.
 */
internal object LocalVoiceChatPolicy {
    // Leave room for a mid-sentence breath. Confirmations use their own short timeout.
    const val PAUSE_MS = 2_080

    fun modelFor(languageTag: String): LocalVoiceChatModel? =
        when (Locale.forLanguageTag(languageTag).language) {
            "en" -> LocalVoiceChatModel.ENGLISH_GENERAL
            "te", "or", "hi" -> LocalVoiceChatModel.INDIC_DEDICATED
            else -> null
        }

    fun requestFor(
        preferences: SpeechPreferences,
        locale: Locale,
        isInstalled: (String, LocalVoiceChatModel) -> Boolean,
    ): SpeechRequest? {
        if (!preferences.localVoicePreview || preferences.stitchDictation) return null
        val tag = locale.toLanguageTag()
        val model = modelFor(tag) ?: return null
        if (!isInstalled(tag, model)) return null
        return SpeechRequest(
            languageCode = tag,
            preferOffline = true,
            silenceDurationMs = PAUSE_MS,
            startTimeoutMs = 9_000,
            maxUtteranceMs = 25_000,
        )
    }
}
