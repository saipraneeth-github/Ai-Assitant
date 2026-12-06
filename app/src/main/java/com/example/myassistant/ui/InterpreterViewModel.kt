package com.example.myassistant.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.llm.LocalTranslator
import com.example.myassistant.service.VoiceForegroundService
import java.util.Locale
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Two-speaker split-screen AI interpreter powered directly by local Gemma.
 * Preloads Gemma on open so translations start promptly without requiring Android language packs.
 */
class InterpreterViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as MyAssistantApp).container

    private val translator = LocalTranslator(
        llm = container.modelManager.llm,
        isModelInstalled = { container.modelManager.isInstalled(container.modelManager.active) },
    )

    val session = InterpreterSession(
        listen = { language, onPartial, onRms ->
            val locale = Locale.forLanguageTag(language.tag)
            container.stt.listenIn(locale, onPartial, onRms)
        },
        speak = { text, language ->
            val locale = Locale.forLanguageTag(language.tag)
            val played = container.indicVoicePlayback.isInstalled(locale.language) && VoiceForegroundService.withPlayback {
                container.stt.onTtsStart()
                try {
                    container.indicVoicePlayback.speak(text, locale.language)
                } finally {
                    withContext(NonCancellable) { container.stt.onTtsComplete() }
                }
            }
            if (!played) {
                container.voicePlayback.speakIn(text, locale)
            }
        },
        translator = translator,
        scope = viewModelScope,
        voiceAvailable = { language ->
            val locale = Locale.forLanguageTag(language.tag)
            container.indicVoicePlayback.isInstalled(locale.language) ||
                container.voicePlayback.offlineVoices(locale).isNotEmpty()
        },
        cancelListening = { container.stt.cancel() },
        stopSpeaking = { container.voicePlayback.stop() },
    )

    val modelInstalled: Boolean
        get() = container.modelManager.isInstalled(container.modelManager.active)

    init {
        if (modelInstalled) {
            container.modelManager.preload()
        }
    }

    override fun onCleared() {
        session.dispose()
    }
}
