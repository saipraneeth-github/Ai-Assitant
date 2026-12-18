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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Split-screen two-speaker AI interpreter state machine.
 * Uses on-device Gemma directly—never blocks on Android language pack checks, lets users switch
 * or swap languages anytime, displays translations immediately, supports replay and optional
 * continuous auto-turn handoff, and speaks when TTS is available.
 */
class InterpreterSession(
    private val listen: suspend (InterpreterLanguage, (String) -> Unit, (Float) -> Unit) -> SttResult,
    private val speak: suspend (String, InterpreterLanguage) -> Boolean,
    private val translator: LocalTranslator,
    private val scope: CoroutineScope,
    private val voiceAvailable: suspend (InterpreterLanguage) -> Boolean = { true },
    private val cancelListening: () -> Unit = {},
    private val stopSpeaking: () -> Unit = {},
    initialPair: LanguagePair = LanguagePair(InterpreterLanguage.TELUGU, InterpreterLanguage.ENGLISH),
    private val autoTurnDelayMs: Long = 450L,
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
    private val _translationProgress = MutableStateFlow("")
    val translationProgress: StateFlow<String> = _translationProgress
    private val _turns = MutableStateFlow<List<Turn>>(emptyList())
    val turns: StateFlow<List<Turn>> = _turns
    // The log can contain multiple language pairs. Only the current result belongs on the panels.
    private val _displayedTurn = MutableStateFlow<Turn?>(null)
    val displayedTurn: StateFlow<Turn?> = _displayedTurn
    data class Draft(val speaker: InterpreterLanguage, val text: String)
    private val _draft = MutableStateFlow<Draft?>(null)
    val draft: StateFlow<Draft?> = _draft
    private val _partial = MutableStateFlow("")
    val partial: StateFlow<String> = _partial
    private val _voiceLevel = MutableStateFlow(0f)
    val voiceLevel: StateFlow<Float> = _voiceLevel
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message
    private val _activeSpeaker = MutableStateFlow<InterpreterLanguage?>(null)
    val activeSpeaker: StateFlow<InterpreterLanguage?> = _activeSpeaker
    private val _autoTurn = MutableStateFlow(false)
    val autoTurn: StateFlow<Boolean> = _autoTurn

    private var job: Job? = null
    private var lastSpeaker: InterpreterLanguage? = null

    fun setAutoTurn(enabled: Boolean) {
        _autoTurn.value = enabled
    }

    fun toggleAutoTurn() {
        _autoTurn.value = !_autoTurn.value
    }

    fun setTopLanguage(lang: InterpreterLanguage) {
        val current = pair
        if (lang == current.b) swapLanguages() else changePair(LanguagePair(lang, current.b))
    }

    fun setBottomLanguage(lang: InterpreterLanguage) {
        val current = pair
        if (lang == current.a) swapLanguages() else changePair(LanguagePair(current.a, lang))
    }

    fun swapLanguages() = changePair(LanguagePair(pair.b, pair.a))

    private fun changePair(next: LanguagePair) {
        if (_phase.value != Phase.IDLE || pair == next) return
        lastSpeaker = null
        _displayedTurn.value = null
        _message.value = null
        _draft.value = null
        _pair.value = next
    }

    private fun canStart(speaker: InterpreterLanguage): Boolean =
        _phase.value == Phase.IDLE && (speaker == pair.a || speaker == pair.b)

    // A fast failure may return synchronously on Main.immediate. Publish ownership first.
    private fun startOwned(block: suspend () -> Unit) {
        val next = scope.launch(start = CoroutineStart.LAZY) { block() }
        job = next
        next.start()
    }

    fun startTurn(speaker: InterpreterLanguage): Boolean {
        if (!canStart(speaker)) return false
        lastSpeaker = speaker
        return launchTurn(speaker, typed = null)
    }

    fun typeInstead(speaker: InterpreterLanguage, text: String): Boolean {
        if (!canStart(speaker) || text.isBlank()) return false
        lastSpeaker = speaker
        return launchTurn(speaker, typed = text.trim())
    }

    /** Replays a previous translation aloud in its target language without re-translating. */
    fun replay(turn: Turn): Boolean {
        if (_phase.value != Phase.IDLE || turn.translated.isBlank() || _turns.value.none { it === turn }) return false
        _message.value = null
        _activeSpeaker.value = turn.target
        _phase.value = Phase.SPEAKING
        startOwned {
            val replayJob = coroutineContext[Job]
            try {
                play(turn)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (job === replayJob) _message.value = "Couldn't replay audio right now."
            } finally {
                if (job === replayJob) {
                    _phase.value = Phase.IDLE
                    _activeSpeaker.value = null
                }
            }
        }
        return true
    }

    private suspend fun play(turn: Turn): Boolean {
        val target = turn.target
        val available = voiceAvailable(target)
        coroutineContext.ensureActive()
        if (!available) {
            _message.value = "Text translated. No offline voice for ${target.label}. Install a playback voice to hear it."
            return false
        }
        val played = speak(turn.translated, target)
        coroutineContext.ensureActive()
        if (!played) {
            _message.value = "${target.label} playback failed. The text is available. Tap Replay to try again."
            return false
        }
        return true
    }

    fun retry(): Boolean {
        val speaker = lastSpeaker ?: return false
        return startTurn(speaker)
    }

    private var pausedDraft: Draft? = null

    /** Do not spend the model deadline while Android suspends this activity. */
    fun background() {
        val current = _phase.value
        if (current == Phase.IDLE) return
        val interrupted = if (current == Phase.TRANSLATING) _draft.value else null
        _autoTurn.value = false
        stop()
        pausedDraft = interrupted
    }

    fun foreground() {
        val draft = pausedDraft ?: return
        pausedDraft = null
        if (draft !== _draft.value || !canStart(draft.speaker)) return
        // Only resume local text generation, never the microphone or playback.
        launchTurn(draft.speaker, draft.text, silent = true)
    }

    fun stop() {
        pausedDraft = null
        val previous = job
        job = null
        previous?.cancel()
        cancelListening()
        stopSpeaking()
        _phase.value = Phase.IDLE
        _activeSpeaker.value = null
        _partial.value = ""
        _voiceLevel.value = 0f
    }

    fun clear() {
        pausedDraft = null
        if (job?.isActive == true) stop()
        _draft.value = null
        _turns.value = emptyList()
        _displayedTurn.value = null
        lastSpeaker = null
        _message.value = null
    }

    fun dispose() {
        _autoTurn.value = false
        clear()
    }

    fun dismissMessage() {
        _message.value = null
    }

    private fun launchTurn(speaker: InterpreterLanguage, typed: String?, silent: Boolean = false): Boolean {
        pausedDraft = null
        _draft.value = null
        _displayedTurn.value = null
        _message.value = null
        _partial.value = ""
        _voiceLevel.value = 0f
        _activeSpeaker.value = speaker
        _phase.value = if (typed == null) Phase.LISTENING else Phase.TRANSLATING
        startOwned { runTurn(speaker, typed, silent) }
        return true
    }

    private suspend fun runTurn(initialSpeaker: InterpreterLanguage, initialTyped: String?, silent: Boolean) {
        val turnJob = coroutineContext[Job]
        var speaker = initialSpeaker
        var typed = initialTyped
        try {
            while (true) {
                _activeSpeaker.value = speaker
                _partial.value = ""
                _voiceLevel.value = 0f
                _phase.value = if (typed == null) Phase.LISTENING else Phase.TRANSLATING
                val source = if (typed != null) {
                    typed
                } else {
                    val result = listen(
                        speaker,
                        { if (job === turnJob && _phase.value == Phase.LISTENING) _partial.value = it },
                        { if (job === turnJob && _phase.value == Phase.LISTENING) _voiceLevel.value = it },
                    )
                    coroutineContext.ensureActive()
                    _voiceLevel.value = 0f
                    when (result) {
                        is SttResult.Text -> {
                            val transcript = result.text.trim()
                            if (transcript.isNotEmpty() && !matchesSpokenLanguage(transcript, speaker)) {
                                _draft.value = Draft(speaker, transcript)
                                _message.value = "Couldn't confirm " + speaker.label +
                                    " speech. Check the offline recognition pack or tap Type."
                                return
                            }
                            transcript
                        }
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
                // Private, editable source; never enter the log or Replay until translation succeeds.
                _draft.value = Draft(speaker, source)
                _partial.value = source
                _translationProgress.value = ""
                _phase.value = Phase.TRANSLATING
                val target = _pair.value.other(speaker)
                val translation = translator.translate(source, speaker, target) { index, total ->
                    _translationProgress.value = if (total > 1) "$index/$total" else ""
                }
                coroutineContext.ensureActive()
                when (translation) {
                    is Translation.Ok -> {
                        _draft.value = null
                        val turn = Turn(speaker, target, source, translation.text)
                        _turns.value = _turns.value + turn
                        _partial.value = ""
                        _displayedTurn.value = turn
                        if (silent) {
                            _message.value = "Translation finished. Tap Replay to hear it."
                            return
                        }
                        _activeSpeaker.value = target
                        _phase.value = Phase.SPEAKING
                        if (!play(turn)) return
                        // Continue hands-free with the opposite speaker only for spoken turns when Auto is enabled.
                        if (typed == null && _autoTurn.value) {
                            if (autoTurnDelayMs > 0L) delay(autoTurnDelayMs)
                            if (!_autoTurn.value) return
                            speaker = target
                            lastSpeaker = speaker
                            typed = null
                            continue
                        }
                        return
                    }
                    Translation.Timeout -> {
                        _message.value = "Gemma took too long. Edit the source or retry."
                        return
                    }
                    Translation.WrongLanguage -> {
                        val part = _translationProgress.value.takeIf { it.isNotEmpty() }?.let { " (part $it)" }.orEmpty()
                        _message.value = "Couldn't verify the ${target.label} translation$part. Your full text is here. Edit it or retry."
                        return
                    }
                    Translation.Empty -> {
                        _message.value = "Couldn't translate that phrase. Try speaking clearly or typing."
                        return
                    }
                    Translation.ModelMissing -> {
                        _message.value = "Local Gemma model isn't installed yet. Check the Model tab."
                        return
                    }
                    Translation.Failed -> {
                        _message.value = "Translation failed. Check the Model tab and retry."
                        return
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (job === turnJob) _message.value = "Interpreter unavailable. Try again or type your message."
        } finally {
            if (job === turnJob) {
                _phase.value = Phase.IDLE
                _activeSpeaker.value = null
                _partial.value = ""
                _voiceLevel.value = 0f
            }
        }
    }

    // Dedicated Telugu and Odia ASR return native script. Allow code-mixed names and
    // numbers, but never relabel a wholly unrelated English sentence as Indic speech.
    // Typed transliteration deliberately bypasses this check.
    private fun matchesSpokenLanguage(text: String, language: InterpreterLanguage): Boolean {
        val script = when (language) {
            InterpreterLanguage.TELUGU -> '\u0C00'..'\u0C7F'
            InterpreterLanguage.ODIA -> '\u0B00'..'\u0B7F'
            else -> return true
        }
        return text.any { it in script && it.isLetter() } || (text.none(Char::isLetter) && text.any(Char::isDigit))
    }

    private fun sttFailure(reason: SttFailure, language: InterpreterLanguage) {
        _message.value = when (reason) {
            SttFailure.NO_PERMISSION -> "Microphone permission is needed. Allow it in Settings."
            SttFailure.NO_MATCH, SttFailure.TIMEOUT ->
                "No complete ${language.label} transcript. Retry with the mic or type it."
            SttFailure.BUSY -> "Microphone is busy. Wait a second and tap again."
            SttFailure.UNAVAILABLE, SttFailure.NETWORK ->
                "No offline ${language.label} recognition. Install a matching speech pack for this app or tap Type instead."
            SttFailure.OTHER ->
                "Couldn't capture speech right now. Type instead using the keyboard icon."
        }
    }
}

internal fun formatInterpreterTranscript(turns: List<InterpreterSession.Turn>): String = buildString {
    val pairs = turns.map { setOf(it.speaker, it.target) }.distinct()
    if (pairs.size == 1) {
        val first = turns.first()
        appendLine("Interpreter (${first.speaker.label} <-> ${first.target.label})")
    } else {
        appendLine("Interpreter (multiple language pairs)")
    }
    turns.forEach { turn ->
        appendLine("${turn.speaker.label}: ${turn.source}")
        appendLine("${turn.target.label}: ${turn.translated}")
    }
}.trim()
