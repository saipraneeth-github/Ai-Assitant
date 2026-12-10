package com.example.myassistant.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

enum class AssistantState { IDLE, LISTENING, THINKING, SPEAKING }

data class ApprovalPrompt(val id: Long, val preview: String, private val deadline: TimeMark) {
    val remainingMs: Long get() = (-deadline.elapsedNow()).inWholeMilliseconds.coerceAtLeast(0)
}

sealed interface AssistantEvent {
    data class Heard(val text: String) : AssistantEvent
    data class Responded(val response: AssistantResponse) : AssistantEvent
    data class PermissionNeeded(val permission: String) : AssistantEvent
}

class Orchestrator(
    private val stt: SttEngine,
    private val tts: TtsEngine,
    private val router: SkillRouter,
    private val ctx: SkillContext,
    private val scope: CoroutineScope,
    private val audio: AudioSession? = null,
    private val clock: TimeSource = TimeSource.Monotonic,
    private val continuousVoice: suspend () -> Boolean = { false },
    private val userDisplayName: suspend () -> String = { "" },
    private val bargeInMonitor: (suspend ((Float) -> Unit) -> Boolean)? = null,
) {
    private val _state = MutableStateFlow(AssistantState.IDLE)
    val state: StateFlow<AssistantState> = _state
    internal var onVoicePhase: (VoicePhase) -> Unit = {}
    private val _approval = MutableStateFlow<ApprovalPrompt?>(null)
    val approval: StateFlow<ApprovalPrompt?> = _approval
    private val _liveTranscript = MutableStateFlow("")
    val liveTranscript: StateFlow<String> = _liveTranscript
    private val _voiceLevel = MutableStateFlow(0f)
    val voiceLevel: StateFlow<Float> = _voiceLevel
    private val _streamingResponse = MutableStateFlow("")
    val streamingResponse: StateFlow<String> = _streamingResponse
    private val _liveVoiceActive = MutableStateFlow(false)
    val liveVoiceActive: StateFlow<Boolean> = _liveVoiceActive
    private val _bargeInTriggered = MutableStateFlow(false)
    val bargeInTriggered: StateFlow<Boolean> = _bargeInTriggered

    private val _events = MutableSharedFlow<AssistantEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<AssistantEvent> = _events

    private var job: Job? = null
    private var pending: PendingAction? = null
    private data class Confirmation(val preview: String, val started: TimeMark)
    private var confirmation: Confirmation? = null
    private var approvalExpiry: Job? = null
    private var nextApprovalId = 0L
    private var permissionAction: PermissionAction? = null

    private data class PermissionAction(
        val permission: String,
        val requestedAt: TimeMark,
        val run: suspend () -> AssistantResponse,
    )

    fun updateStreamingResponse(text: String) {
        _streamingResponse.value = text
    }

    /** Trigger button: starts a turn, or cancels if one is already running. */
    fun onTrigger() {
        permissionAction = null
        val previous = job
        if (previous?.isActive == true) {
            cancel()
        } else {
            job = scope.launch {
                previous?.join()
                runConversation()
            }
        }
    }

    internal fun onWakeWord(): Job? {
        if (job?.isCompleted == false || _state.value != AssistantState.IDLE || _approval.value != null) return null
        permissionAction = null
        return scope.launch {
            val name = runCatching { userDisplayName().trim() }.getOrDefault("")
            val greeting = if (name.isNotEmpty()) "Hey $name. What's on your mind? Listening." else "What's on your mind? Listening."
            runConversation(greeting = greeting, wakeTriggered = true)
        }.also { job = it }
    }

    /** A system assistant invocation starts a fresh turn after the greeting finishes. */
    fun onSystemAssist() {
        val previous = job
        cancel()
        job = scope.launch {
            previous?.join()
            val name = runCatching { userDisplayName().trim() }.getOrDefault("")
            runConversation(greeting = if (name.isNotEmpty()) "Hello $name" else "Hello")
        }
    }

    /** The screen's Talk button can interrupt playback and listen for the current reply. */
    fun onTalk() {
        val previous = job
        if (_state.value != AssistantState.SPEAKING || previous?.isActive != true) {
            onTrigger()
            return
        }
        previous.cancel()
        tts.stop()
        job = scope.launch {
            previous.join()
            runConversation()
        }
    }

    /** Starts full-duplex Live Voice mode with continuous listening and TTS barge-in. */
    fun startLiveVoice() {
        permissionAction = null
        val previous = job
        if (previous?.isActive == true) {
            previous.cancel()
            stt.cancel()
            tts.stop()
        }
        job = scope.launch {
            previous?.join()
            runConversation(liveMode = true)
        }
    }

    /** Ends full-duplex Live Voice mode immediately. */
    fun stopLiveVoice() {
        cancel()
    }

    /** Ends listening early and submits whatever speech was captured so far. */
    fun onFinishSpeaking() {
        if (_state.value == AssistantState.LISTENING) stt.finishListening()
    }

    fun cancel() {
        job?.cancel()
        stt.cancel()
        tts.stop()
        clearPending()
        permissionAction = null
        _liveTranscript.value = ""
        _voiceLevel.value = 0f
        _streamingResponse.value = ""
        _liveVoiceActive.value = false
        _bargeInTriggered.value = false
        _state.value = AssistantState.IDLE
    }

    fun onText(text: String) {
        if (text.isBlank()) return
        _approval.value?.let {
            submitConfirmation(it.id, text)
            return
        }
        val previous = job
        if (previous?.isActive == true) {
            // Allow typing to interrupt TTS playback or active listening cleanly instead of dropping input.
            when (_state.value) {
                AssistantState.SPEAKING -> {
                    previous.cancel()
                    tts.stop()
                }
                AssistantState.LISTENING -> {
                    previous.cancel()
                    stt.cancel()
                    tts.stop()
                }
                else -> return
            }
        }
        permissionAction = null
        job = scope.launch {
            try {
                previous?.join()
                respond(text, voice = false)
            } finally {
                _streamingResponse.value = ""
                _state.value = AssistantState.IDLE
                onVoicePhase(VoicePhase.IDLE_WAKEWORD)
            }
        }
    }

    fun onApproval(id: Long, approved: Boolean) = submitConfirmation(id, if (approved) "yes" else "no")

    private fun submitConfirmation(id: Long, reply: String) {
        if (_approval.value?.id != id || pending !is Confirm) return
        if (confirmationExpired()) {
            clearPending()
            return
        }
        val wasLive = _liveVoiceActive.value
        hideApproval()
        val previous = job
        previous?.cancel()
        if (previous?.isCompleted == false) {
            stt.cancel()
            tts.stop()
        }
        job = scope.launch {
            var keepLive = false
            try {
                previous?.join()
                if (confirmationExpired()) {
                    clearPending()
                } else if (wasLive) {
                    _liveVoiceActive.value = true
                    keepLive = respond(reply, voice = true, keepOpen = true, liveMode = true)
                    if (keepLive) runConversation(liveMode = true)
                } else {
                    respond(reply, voice = false)
                }
            } finally {
                if (!keepLive) {
                    _liveVoiceActive.value = false
                    _bargeInTriggered.value = false
                    _streamingResponse.value = ""
                    _state.value = AssistantState.IDLE
                    onVoicePhase(VoicePhase.IDLE_WAKEWORD)
                }
            }
        }
    }

    fun onPermissionResult(permission: String, granted: Boolean) {
        val action = permissionAction?.takeIf { it.permission == permission }
        if (action == null) {
            if (granted && permission == "android.permission.RECORD_AUDIO") onTrigger()
            return
        }
        permissionAction = null
        val previous = job
        job = scope.launch {
            previous?.join()
            try {
                _state.value = AssistantState.THINKING
                onVoicePhase(VoicePhase.PROCESSING)
                val response = when {
                    !granted -> AssistantResponse(if (permission == "android.permission.CALL_PHONE")
                        "Phone permission was not granted. The call was cancelled." else "That permission was not granted.")
                    action.requestedAt.elapsedNow() >= 45.seconds ->
                        AssistantResponse(if (permission == "android.permission.CALL_PHONE")
                            "Phone permission enabled. Ask me to call again." else "Permission enabled. Please ask again.")
                    else -> {
                        onVoicePhase(VoicePhase.EXECUTING)
                        try {
                            action.run()
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: PermissionNeeded) {
                            AssistantResponse(Spoken.needPermission("complete that request"), needsPermission = e.permission)
                        } catch (_: Exception) {
                            AssistantResponse(Spoken.failed("that request"))
                        }
                    }
                }
                publishResponse(response)
                if (response.spoken.isNotBlank()) speak(response.spoken)
            } finally {
                _streamingResponse.value = ""
                _state.value = AssistantState.IDLE
                onVoicePhase(VoicePhase.IDLE_WAKEWORD)
            }
        }
    }

    private suspend fun runConversation(
        greeting: String? = null,
        wakeTriggered: Boolean = false,
        liveMode: Boolean = false,
    ) {
        if (liveMode) {
            _liveVoiceActive.value = true
            _bargeInTriggered.value = false
        }
        try {
            if (greeting != null) {
                _events.emit(AssistantEvent.Responded(AssistantResponse(greeting)))
                speak(greeting, allowBargeIn = liveMode)
            }
            var again = true
            var retriedConfirmation = false
            var retriedPending = false
            var completedTurns = 0
            var consecutiveLiveTimeouts = 0
            var wakeCommand = wakeTriggered
            var retriedWakeCommand = false
            val keepListening = liveMode || continuousVoice()
            while (again) {
                if (confirmationExpired()) clearPending()
                if (completedTurns > 0) delay(if (_bargeInTriggered.value) 60L else 200L)
                _bargeInTriggered.value = false
                onVoicePhase(VoicePhase.LISTENING_STT)
                val isConfirming = pending is Confirm
                val afterWake = wakeCommand && !isConfirming
                wakeCommand = false
                val result = try {
                    // Keep the wake microphone route so capture can start as soon as "Listening" ends.
                    if (!afterWake) audio?.prepare()
                    _state.value = AssistantState.LISTENING
                    when {
                        isConfirming -> stt.listenForConfirmation()
                        afterWake -> withContext(WakeCommandCapture) { listenWithTranscript() }
                        else -> listenWithTranscript()
                    }
                } finally {
                    if (!afterWake) audio?.release()
                }
                if (isConfirming && confirmationExpired()) {
                    clearPending()
                    speakPrompt("That confirmation expired. Ask again to start over.")
                    break
                }
                when (result) {
                    is SttResult.Failure -> {
                        if (afterWake && (result.reason == SttFailure.NO_MATCH || result.reason == SttFailure.TIMEOUT)) {
                            if (!retriedWakeCommand) {
                                retriedWakeCommand = true
                                wakeCommand = true
                                speakPrompt("Please say that again. Listening.")
                                continue
                            }
                            speakPrompt("I didn't catch a command. Say Hey Echo to try again.")
                            clearPending()
                            break
                        }
                        if (pending is Confirm && !confirmationExpired()) {
                            // Never auto-cancel an active confirmation card on STT failure/timeout:
                            // retry voice once, then leave the on-screen Confirm/Cancel buttons active!
                            if (!retriedConfirmation && result.reason in retryableSpeechFailures) {
                                retriedConfirmation = true
                                speakPrompt("Say yes to confirm, no to cancel, or tap a button on screen.")
                                continue
                            }
                            again = false
                            break
                        }
                        if (pending != null && !retriedPending && result.reason in retryableSpeechFailures) {
                            retriedPending = true
                            speakPrompt("I didn't catch that. Please say it again.")
                            continue
                        }
                        if (liveMode && pending == null &&
                            result.reason in setOf(SttFailure.NO_MATCH, SttFailure.TIMEOUT) &&
                            consecutiveLiveTimeouts < 1
                        ) {
                            consecutiveLiveTimeouts++
                            continue
                        }
                        if (keepListening && (completedTurns > 0 || liveMode) && pending == null &&
                            result.reason in setOf(SttFailure.NO_MATCH, SttFailure.TIMEOUT, SttFailure.BUSY, SttFailure.OTHER)
                        ) {
                            // User finished talking or recognizer yielded after a follow-up turn; exit voice mode quietly.
                            again = false
                            break
                        }
                        if (result.reason == SttFailure.NO_PERMISSION) {
                            _events.emit(AssistantEvent.PermissionNeeded("android.permission.RECORD_AUDIO"))
                        }
                        speakPrompt(failureMessage(result.reason))
                        clearPending()
                        again = false
                    }
                    is SttResult.Text -> {
                        retriedPending = false
                        consecutiveLiveTimeouts = 0
                        if (isNonSpeechNoise(result.text, confirming = isConfirming)) {
                            if (liveMode) continue
                            // Ignore wind/music STT hallucination tags like (Music), (whistling), (crickets chirping)
                            // and exit voice mode quietly so background noise never traps the user in a loop.
                            again = false
                            break
                        }
                        val normalizedEnd = Utterance(result.text).text
                        if (keepListening && (completedTurns > 0 || liveMode) && pending == null &&
                            normalizedEnd in voiceStopPhrases
                        ) {
                            speakPrompt("Okay.")
                            again = false
                        } else {
                            again = respond(result.text, voice = true, keepOpen = keepListening, liveMode = liveMode)
                            completedTurns++
                        }
                    }
                }
            }
        } catch (e: PermissionNeeded) {
            clearPending()
            _events.emit(AssistantEvent.PermissionNeeded(e.permission))
            speak(Spoken.needPermission("use your Bluetooth headset"))
        } finally {
            _voiceLevel.value = 0f
            _streamingResponse.value = ""
            _liveVoiceActive.value = false
            _bargeInTriggered.value = false
            _state.value = AssistantState.IDLE
            onVoicePhase(VoicePhase.IDLE_WAKEWORD)
        }
    }

    private suspend fun listenWithTranscript(): SttResult {
        var listening = true
        return try {
            stt.listen(
                onPartial = { if (listening) _liveTranscript.value = it },
                onRmsChanged = { if (listening) _voiceLevel.value = it },
            )
        } finally {
            listening = false
            _liveTranscript.value = ""
            _voiceLevel.value = 0f
        }
    }

    private suspend fun respond(
        text: String,
        voice: Boolean,
        keepOpen: Boolean = false,
        liveMode: Boolean = false,
    ): Boolean {
        val utterance = Utterance(text)
        val expired = confirmationExpired()
        val toResume = pending.takeUnless { expired }
        val previousConfirmation = confirmation.takeUnless { expired }
        clearPending()
        _streamingResponse.value = ""
        _state.value = AssistantState.THINKING
        onVoicePhase(VoicePhase.PROCESSING)
        _events.emit(AssistantEvent.Heard(text))
        val response = try {
            router.handle(ctx, utterance, toResume) { onVoicePhase(VoicePhase.EXECUTING) }
        } finally {
            _streamingResponse.value = ""
        }
        val unclear = toResume is Confirm && !YesNo.isYes(utterance.text) && !YesNo.isNo(utterance.text)
        publishResponse(response, previousConfirmation.takeIf { unclear })
        if (voice && response.spoken.isNotBlank()) speak(response.spoken, allowBargeIn = liveMode)
        val stayOpen = voice && keepOpen && !shouldYieldMicAfterResponse(response)
        return (pending != null || stayOpen) && response.needsPermission == null
    }

    private suspend fun publishResponse(response: AssistantResponse, existingApproval: Confirmation? = null) {
        pending = response.pending
        if (pending is Confirm) showApproval(existingApproval ?: Confirmation(response.display, clock.markNow()))
        _events.emit(AssistantEvent.Responded(response))
        response.needsPermission?.let { permission ->
            permissionAction = response.afterPermissionGranted?.let { PermissionAction(permission, clock.markNow(), it) }
            _events.emit(AssistantEvent.PermissionNeeded(permission))
        }
    }

    private fun showApproval(details: Confirmation) {
        confirmation = details
        val remaining = 45.seconds - details.started.elapsedNow()
        if (remaining <= kotlin.time.Duration.ZERO) return
        val prompt = ApprovalPrompt(++nextApprovalId, details.preview, details.started + 45.seconds)
        _approval.value = prompt
        approvalExpiry = scope.launch {
            delay(remaining)
            if (_approval.value?.id == prompt.id) _approval.value = null
        }
    }

    private fun confirmationExpired() = confirmation?.started?.elapsedNow()?.let { it >= 45.seconds } == true

    private fun hideApproval() {
        approvalExpiry?.cancel()
        approvalExpiry = null
        _approval.value = null
    }

    private fun clearPending() {
        pending = null
        confirmation = null
        hideApproval()
    }

    private suspend fun speakPrompt(text: String) {
        _events.emit(AssistantEvent.Responded(AssistantResponse(text)))
        speak(text)
    }

    private suspend fun speak(text: String, allowBargeIn: Boolean = false) {
        _state.value = AssistantState.SPEAKING
        onVoicePhase(VoicePhase.SPEAKING)
        val monitor = bargeInMonitor
        if (!allowBargeIn || monitor == null) {
            tts.speak(text)
            return
        }
        coroutineScope {
            val ttsJob = launch { tts.speakForLive(text) }
            val monitorJob = launch {
                // Allow TTS playback to start cleanly on loudspeaker before opening AEC barge-in capture.
                delay(450L)
                val interrupted = monitor { level -> _voiceLevel.value = level }
                if (interrupted && ttsJob.isActive) {
                    _bargeInTriggered.value = true
                    tts.stop()
                    ttsJob.cancel()
                }
            }
            try {
                ttsJob.join()
            } finally {
                monitorJob.cancel()
                withContext(NonCancellable) { monitorJob.join() }
                _voiceLevel.value = 0f
            }
        }
    }

    private fun failureMessage(reason: SttFailure) = when (reason) {
        SttFailure.NO_PERMISSION -> Spoken.NEED_MIC
        SttFailure.NO_MATCH, SttFailure.TIMEOUT -> Spoken.DIDNT_CATCH
        SttFailure.BUSY -> Spoken.BUSY
        SttFailure.NETWORK -> Spoken.NETWORK
        SttFailure.UNAVAILABLE -> Spoken.STT_UNAVAILABLE
        SttFailure.OTHER -> Spoken.DIDNT_CATCH
    }

    companion object {
        val retryableSpeechFailures = setOf(SttFailure.NO_MATCH, SttFailure.TIMEOUT, SttFailure.BUSY, SttFailure.OTHER)
        private val nonSpeechTagRegex = Regex("""^(?:\([^)]{1,40}\)|\[[^\]]{1,40}\]|\*[^*]{1,40}\*|<[^>]{1,40}>|[♪♫\s.,!?-]+)+$""")

        internal fun isNonSpeechNoise(raw: String, confirming: Boolean = false): Boolean {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return true
            if (nonSpeechTagRegex.matches(trimmed)) return true
            val stripped = trimmed
                .replace(Regex("""\([^)]{1,40}\)"""), " ")
                .replace(Regex("""\[[^\]]{1,40}\]"""), " ")
                .replace(Regex("""[♪♫]"""), " ")
                .trim()
            if (stripped.isEmpty()) return true
            if (!confirming && stripped.length == 1 && !stripped[0].isDigit()) return true
            return false
        }

        private fun shouldYieldMicAfterResponse(response: AssistantResponse): Boolean {
            val d = response.display.trim().lowercase()
            return d.startsWith("music is playing") ||
                d.startsWith("playing ") ||
                d.startsWith("starting navigation") ||
                d.startsWith("opening ") ||
                d.startsWith("calling ")
        }

        val voiceStopPhrases = setOf(
            "stop listening", "that's all", "thats all", "goodbye", "bye",
            "close voice chat", "done talking", "end live", "stop live", "exit live",
        )
    }
}
