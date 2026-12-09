package com.example.myassistant.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.data.ActionLogEntity
import com.example.myassistant.data.NoteEntity
import com.example.myassistant.llm.LocalTranslator
import com.example.myassistant.service.VoiceForegroundService
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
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
        preloadIfInstalled()
    }

    fun preloadIfInstalled() {
        if (modelInstalled) {
            container.modelManager.preload()
        }
    }

    /** Persists the current bilingual interpreter session into the local Room Notes database. */
    fun saveTranscriptToNotes(onResult: (Boolean) -> Unit) {
        val snapshot = session.turns.value
        if (snapshot.isEmpty()) {
            onResult(false)
            return
        }
        val formatted = buildString {
            appendLine("Interpreter (${session.pair.a.label} <-> ${session.pair.b.label})")
            snapshot.forEach { turn ->
                appendLine("${turn.speaker.label}: ${turn.source}")
                appendLine("${turn.target.label}: ${turn.translated}")
            }
        }.trim()
        viewModelScope.launch {
            val ok = try {
                withContext(Dispatchers.IO) {
                    container.database.withTransaction {
                        val rowId = container.database.noteDao().insert(
                            NoteEntity(text = formatted, createdAt = System.currentTimeMillis()),
                        )
                        container.database.actionLogDao().insert(
                            ActionLogEntity(
                                opType = ActionLogEntity.OP_CREATE_NOTE,
                                timestampMs = System.currentTimeMillis(),
                                outcome = ActionLogEntity.OUTCOME_SUCCESS,
                                targetTable = ActionLogEntity.TABLE_NOTES,
                                targetRowId = rowId,
                            ),
                        )
                    }
                }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            onResult(ok)
        }
    }

    override fun onCleared() {
        session.dispose()
    }
}
