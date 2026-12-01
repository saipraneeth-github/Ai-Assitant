package com.example.myassistant.ui

import com.example.myassistant.core.SttFailure
import com.example.myassistant.core.SttResult
import com.example.myassistant.llm.InterpreterLanguage
import com.example.myassistant.llm.LanguagePair
import com.example.myassistant.llm.LocalTranslator
import com.example.myassistant.llm.Translation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

/**
 * The interpreter's turn state machine (T-079), kept free of Android types so it is unit-testable.
 * Strictly serializes capture → translation → playback: the microphone can never be listening
 * while the phone is speaking, and a second speaker cannot start until the current turn ends.
 * Turns live in RAM only — [clear] and [dispose] discard them; nothing is written to Room or logs.
 */
class InterpreterSession(
    private val listen: suspend (InterpreterLanguage, (String) -> Unit) -> SttResult,
    private val speak: suspend (String, InterpreterLanguage) -> Unit,
    private val translator: LocalTranslator,
    private val scope: CoroutineScope,
    private val cancelListening: () -> Unit = {},
    private val stopSpeaking: () -> Unit = {},
    private val voiceAvailable: suspend (InterpreterLanguage) -> Boolean = { true },
    val pair: LanguagePair = LanguagePair(InterpreterLanguage.TELUGU, InterpreterLanguage.ENGLISH),
) {
    enum class Phase { IDLE, LISTENING, TRANSLATING, SPEAKING }

    data class Turn(val speaker: InterpreterLanguage, val source: String, val translated: String)

    private val _phase = MutableStateFlow(Phase.IDLE)
    val phase: StateFlow<Phase> = _phase
    private val _turns = MutableStateFlow<List<Turn>>(emptyList())
    val turns: StateFlow<List<Turn>> = _turns
    private val _partial = MutableStateFlow("")
    val partial: StateFlow<String> = _partial
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message
    private val _activeSpeaker = MutableStateFlow<InterpreterLanguage?>(null)
    val activeSpeaker: StateFlow<InterpreterLanguage?> = _activeSpeaker

    private var job: Job? = null
    private var lastSpeaker: InterpreterLanguage? = null

    /** Starts a capture turn for [speaker]; false when a turn is already running (serialization). */
    fun startTurn(speaker: InterpreterLanguage): Boolean {
        if (_phase.value != Phase.IDLE) return false
        lastSpeaker = speaker
        return launchTurn(speaker, typed = null)
    }

    /** "Type instead" fallback when offline STT is unavailable for a language. */
    fun typeInstead(speaker: InterpreterLanguage, text: String): Boolean {
        if (_phase.value != Phase.IDLE || text.isBlank()) return false
        lastSpeaker = speaker
        return launchTurn(speaker, typed = text.trim())
    }

    /** Re-listens for the same speaker after a misheard line. */
    fun retry(): Boolean {
        val speaker = lastSpeaker ?: return false
        return startTurn(speaker)
    }

    /** Stop aborts STT, generation, and TTS cleanly and re-enables both speaker buttons. */
    fun stop() {
        job?.cancel()
        job = null
        cancelListening()
        stopSpeaking()
        _phase.value = Phase.IDLE
        _activeSpeaker.value = null
        _partial.value = ""
    }

    /** Session-only privacy: discards every transcript turn. Nothing was ever persisted. */
    fun clear() {
        _turns.value = emptyList()
        _message.value = null
    }

    fun dispose() {
        stop()
        clear()
    }

    fun dismissMessage() {
        _message.value = null
    }

    private fun launchTurn(speaker: InterpreterLanguage, typed: String?): Boolean {
        _message.value = null
        _partial.value = ""
        _activeSpeaker.value = speaker
        _phase.value = if (typed == null) Phase.LISTENING else Phase.TRANSLATING
        job = scope.launch { runTurn(speaker, typed) }
        return true
    }

    private suspend fun runTurn(speaker: InterpreterLanguage, typed: String?) {
        val turnJob = coroutineContext[Job]
        try {
            val source = if (typed != null) {
                typed
            } else {
                val result = listen(speaker) { _partial.value = it }
                when (result) {
                    is SttResult.Text -> result.text.trim()
                    is SttResult.Failure -> {
                        sttFailure(result.reason, speaker)
                        return
                    }
                }
            }
            if (source.isEmpty()) {
                _message.value = "I didn't catch that. Tap Retry and speak again."
                return
            }
            _phase.value = Phase.TRANSLATING
            val target = pair.other(speaker)
            when (val translation = translator.translate(source, speaker, target)) {
                is Translation.Ok -> {
                    if (!voiceAvailable(target)) {
                        _message.value = "Install the ${target.label} offline voice in Android settings " +
                            "(Settings → System → Languages → Text-to-speech) to hear it. The text is shown below."
                        _turns.value = _turns.value + Turn(speaker, source, translation.text)
                        return
                    }
                    _phase.value = Phase.SPEAKING
                    speak(translation.text, target)
                    _turns.value = _turns.value + Turn(speaker, source, translation.text)
                }
                Translation.Timeout -> _message.value = "Translation timed out. Tap Retry."
                Translation.Empty -> _message.value = "I couldn't translate that. Tap Retry."
                Translation.ModelMissing -> _message.value =
                    "Install the local model in Settings → Local model to use the interpreter."
                Translation.Failed -> _message.value = "Translation failed. Tap Retry."
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            // Only the still-current turn resets the state; a stale turn must not clobber a new one.
            if (job === turnJob || job == null) {
                _phase.value = Phase.IDLE
                _activeSpeaker.value = null
                _partial.value = ""
            }
        }
    }

    private fun sttFailure(reason: SttFailure, speaker: InterpreterLanguage) {
        _message.value = when (reason) {
            SttFailure.NO_PERMISSION -> "Microphone permission is needed. Allow it, then tap the speaker button again."
            SttFailure.UNAVAILABLE -> "Offline speech recognition isn't available for ${speaker.label}. " +
                "Install the language in Android settings, or use Type instead."
            SttFailure.NO_MATCH, SttFailure.TIMEOUT -> "I didn't catch that. Tap Retry and speak again."
            SttFailure.BUSY -> "The microphone is busy. Wait a moment, then tap Retry."
            SttFailure.NETWORK -> "The interpreter works offline only. Check that the ${speaker.label} offline " +
                "speech pack is installed, or use Type instead."
            SttFailure.OTHER -> "Speech recognition failed. Tap Retry, or use Type instead."
        }
    }
}
