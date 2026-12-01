package com.example.myassistant.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.llm.LocalTranslator
import java.util.Locale

/**
 * Two-person offline interpreter (T-079). Wraps [InterpreterSession] with the app's real STT,
 * TTS, and local model. Turns are RAM-only: leaving the screen stops audio and [onCleared]
 * discards the whole transcript. Nothing is written to Room, files, or logs.
 */
class InterpreterViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as MyAssistantApp).container

    private val translator = LocalTranslator(
        llm = container.modelManager.llm,
        isModelInstalled = { container.modelManager.isInstalled(container.modelManager.active) },
    )

    val session = InterpreterSession(
        listen = { language, onPartial ->
            container.stt.listenIn(Locale.forLanguageTag(language.tag), onPartial)
        },
        speak = { text, language ->
            container.voicePlayback.speakIn(text, Locale.forLanguageTag(language.tag))
        },
        translator = translator,
        scope = viewModelScope,
        cancelListening = container.stt::cancel,
        stopSpeaking = container.tts::stop,
        voiceAvailable = { language ->
            container.voicePlayback.offlineVoices(Locale.forLanguageTag(language.tag)).isNotEmpty()
        },
    )

    val modelInstalled: Boolean
        get() = container.modelManager.isInstalled(container.modelManager.active)

    override fun onCleared() {
        session.dispose()
    }
}
