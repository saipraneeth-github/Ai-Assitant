package com.example.myassistant.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.llm.LocalTranslator
import java.util.Locale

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
            container.stt.listenIn(Locale.forLanguageTag(language.tag), onPartial, onRms)
        },
        speak = { text, language ->
            container.voicePlayback.speakIn(text, Locale.forLanguageTag(language.tag))
        },
        translator = translator,
        scope = viewModelScope,
        voiceAvailable = { language -> container.voicePlayback.offlineVoices(Locale.forLanguageTag(language.tag)).isNotEmpty() },
        cancelListening = container.stt::cancel,
        stopSpeaking = container.tts::stop,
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
