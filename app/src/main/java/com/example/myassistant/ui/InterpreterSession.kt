package com.example.myassistant.ui

import com.example.myassistant.core.SttFailure
import com.example.myassistant.core.SttResult
import com.example.myassistant.llm.InterpreterLanguage
import com.example.myassistant.llm.LanguagePair
import com.example.myassistant.llm.LocalTranslator
import com.example.myassistant.llm.Translation
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Split-screen two-speaker AI interpreter state machine.
 * Uses on-device Gemma directly—never blocks on Android language pack checks, lets users switch
 * or swap languages anytime, displays translations immediately, and speaks when TTS is available.
 */
class InterpreterSession(
    private val listen: suspend (InterpreterLanguage, (String) -> Unit, (Float) -> Unit) -> SttResult,
    private val speak: suspend (String, InterpreterLanguage) -> Unit,
    private val translator: LocalTranslator,
    private val scope: CoroutineScope,
    private val voiceAvailable: suspend (InterpreterLanguage) -> Boolean = { true },
    private val cancelListening: () -> Unit = {},
    private val stopSpeaking: () -> Unit = {},
    initialPair: LanguagePair = LanguagePair(InterpreterLanguage.TELUGU, InterpreterLanguage.ENGLISH),
) {
    enum class Phase { IDLE, LISTENING, TRANSLATING, SPEAKING }

    data class Turn(
        val speaker: InterpreterLanguage,
        val target: InterpreterLanguage,
        val source: String,
        val translated: String,
    )

    private val _pair = MutableStateFlow(initialPair)
    val pairFlow: StateFlow<LanguagePair> = _pair
    val pair: LanguagePair get() = _pair.value

    private val _phase = MutableStateFlow(Phase.IDLE)
    val phase: StateFlow<Phase> = _phase
    private val _turns = MutableStateFlow<List<Turn>>(emptyList())
    val turns: StateFlow<List<Turn>> = _turns
    private val _partial = MutableStateFlow("")
    val partial: StateFlow<String> = _partial
    private val _voiceLevel = MutableStateFlow(0f)
    val voiceLevel: StateFlow<Float> = _voiceLevel
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message
    private val _activeSpeaker = MutableStateFlow<InterpreterLanguage?>(null)
    val activeSpeaker: StateFlow<InterpreterLanguage?> = _activeSpeaker

    private var job: Job? = null
    private var lastSpeaker: InterpreterLanguage? = null

    fun setTopLanguage(lang: InterpreterLanguage) {
        if (_phase.value != Phase.IDLE) return
        val current = _pair.value
        _pair.value = if (lang == current.b) LanguagePair(lang, current.a) else LanguagePair(lang, current.b)
    }

    fun setBottomLanguage(lang: InterpreterLanguage) {
        if (_phase.value != Phase.IDLE) return
        val current = _pair.value
        _pair.value = if (lang == current.a) LanguagePair(current.b, lang) else LanguagePair(current.a, lang)
    }

    fun swapLanguages() {
        if (_phase.value != Phase.IDLE) return
        val current = _pair.value
        _pair.value = LanguagePair(current.b, current.a)
    }

    fun startTurn(speaker: InterpreterLanguage): Boolean {
        if (_phase.value != Phase.IDLE) return false
        lastSpeaker = speaker
        return launchTurn(speaker, typed = null)
    }

    fun typeInstead(speaker: InterpreterLanguage, text: String): Boolean {
        if (_phase.value != Phase.IDLE || text.isBlank()) return false
        lastSpeaker = speaker
        return launchTurn(speaker, typed = text.trim())
    }

    fun retry(): Boolean {
        val speaker = lastSpeaker ?: return false
        return startTurn(speaker)
    }

    fun stop() {
        job?.cancel()
        job = null
        cancelListening()
        stopSpeaking()
        _phase.value = Phase.IDLE
        _activeSpeaker.value = null
        _partial.value = ""
        _voiceLevel.value = 0f
    }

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
        _voiceLevel.value = 0f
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
                val result = listen(speaker, { _partial.value = it }, { _voiceLevel.value = it })
                _voiceLevel.value = 0f
                when (result) {
                    is SttResult.Text -> result.text.trim()
                    is SttResult.Failure -> {
                        sttFailure(result.reason, speaker)
                        return
                    }
                }
            }
            if (source.isEmpty()) {
                _message.value = "Didn't catch that. Tap the mic to try again."
                return
            }
            _phase.value = Phase.TRANSLATING
            val target = _pair.value.other(speaker)
            when (val translation = translator.translate(source, speaker, target)) {
                is Translation.Ok -> {
                    _turns.value = _turns.value + Turn(speaker, target, source, translation.text)
                    _phase.value = Phase.SPEAKING
                    if (voiceAvailable(target)) speak(translation.text, target)
                    else _message.value = "No offline voice for ${target.label}. You can read the translation above."
                }
                Translation.Timeout -> _message.value = "Gemma took too long to translate. Tap mic to retry."
                Translation.Empty -> _message.value = "Couldn't translate that phrase. Try speaking clearly or typing."
                Translation.ModelMissing -> _message.value =
                    "Local Gemma model isn't installed yet. Check the Model tab."
                Translation.Failed -> _message.value = "Translation failed. Check the Model tab and retry."
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _message.value = "Interpreter unavailable. Try again or type your message."
        } finally {
            if (job === turnJob || job == null) {
                _phase.value = Phase.IDLE
                _activeSpeaker.value = null
                _partial.value = ""
                _voiceLevel.value = 0f
            }
        }
    }

    private fun sttFailure(reason: SttFailure, language: InterpreterLanguage) {
        _message.value = when (reason) {
            SttFailure.NO_PERMISSION -> "Microphone permission is needed. Allow it in Settings."
            SttFailure.NO_MATCH, SttFailure.TIMEOUT ->
                "No complete ${language.label} transcript. Retry with the mic or type it."
            SttFailure.BUSY -> "Microphone is busy. Wait a second and tap again."
            SttFailure.UNAVAILABLE, SttFailure.NETWORK ->
                "Offline speech recognition for ${language.label} is unavailable. Type instead using the keyboard icon."
            SttFailure.OTHER ->
                "Couldn't capture speech right now. Type instead using the keyboard icon."
        }
    }
}
