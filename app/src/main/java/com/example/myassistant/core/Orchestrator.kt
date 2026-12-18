package com.example.myassistant.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

enum class AssistantState { IDLE, LISTENING, THINKING, SPEAKING }

data class ApprovalPrompt(val id: Long, val preview: String, private val deadline: TimeMark) {
    val remainingMs: Long get() = (-deadline.elapsedNow()).inWholeMilliseconds.coerceAtLeast(0)
}

/** Latest eligible spoken turn. Kept in memory; it is not a stored chat edit. */
data class TranscriptCorrection internal constructor(val id: Long, val text: String)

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
    private val bargeInMonitor: (suspend ((Float) -> Unit, suspend () -> Boolean) -> ShortArray?)? = null,
    private val decodeInterruption: (suspend (ShortArray) -> SttResult?)? = null,
    private val allowOverlappingLiveCapture: suspend () -> Boolean = { true },
) {
    private val _state = MutableStateFlow(AssistantState.IDLE)
    val state: StateFlow<AssistantState> = _state
    internal var onVoicePhase: (VoicePhase) -> Unit = {}
    internal val indianEnglish = IndianEnglishSpeech()
    internal var useIndianEnglish: suspend () -> Boolean = { false }
    private val _approval = MutableStateFlow<ApprovalPrompt?>(null)
    val approval: StateFlow<ApprovalPrompt?> = _approval
    private val _liveTranscript = MutableStateFlow("")
    val liveTranscript: StateFlow<String> = _liveTranscript
    private val _captureError = MutableStateFlow<String?>(null)
    internal val captureError: StateFlow<String?> = _captureError
    private val _captureStage = MutableStateFlow(CaptureStage.PREPARING)
    internal val captureStage: StateFlow<CaptureStage> = _captureStage
    private val _voiceLevel = MutableStateFlow(0f)
    val voiceLevel: StateFlow<Float> = _voiceLevel
    private val _streamingResponse = MutableStateFlow("")
    val streamingResponse: StateFlow<String> = _streamingResponse
    private val _liveVoiceActive = MutableStateFlow(false)
    val liveVoiceActive: StateFlow<Boolean> = _liveVoiceActive
    private val _bargeInTriggered = MutableStateFlow(false)
    val bargeInTriggered: StateFlow<Boolean> = _bargeInTriggered

    private val _transcriptCorrection = MutableStateFlow<TranscriptCorrection?>(null)
    val transcriptCorrection: StateFlow<TranscriptCorrection?> = _transcriptCorrection
    private var nextTranscriptCorrectionId = 0L

    private val _events = MutableSharedFlow<AssistantEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<AssistantEvent> = _events

    private var job: Job? = null
    private var pending: PendingAction? = null
    private data class Confirmation(val preview: String, val started: TimeMark)
    private var confirmation: Confirmation? = null
    private var approvalExpiry: Job? = null
    private var nextApprovalId = 0L
    private var retriedApprovalId: Long? = null
    private var permissionAction: PermissionAction? = null
    private data class MicRequest(val owner: Job, val started: TimeMark, val live: Boolean)
    private var micRequest: MicRequest? = null
    private var interruptedSpeech: ShortArray? = null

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
        val previous = job
        if (reportVoiceCleanupInProgress(previous)) return
        permissionAction = null
        if (previous?.isActive == true) {
            cancel()
        } else {
            job = scope.launch { runConversation() }
        }
    }

    /** Do not silently queue a microphone start behind a cancelled native decode. */
    private fun reportVoiceCleanupInProgress(previous: Job?): Boolean {
        if (previous == null || !previous.isCancelled || previous.isCompleted) return false
        _events.tryEmit(AssistantEvent.Responded(AssistantResponse(Spoken.BUSY)))
        return true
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
        // The outgoing turn clears Live in finally. Snapshot its mode before cancelling it.
        val resumeLive = _liveVoiceActive.value
        previous.cancel()
        tts.stop()
        job = scope.launch {
            previous.join()
            runConversation(liveMode = resumeLive)
        }
    }

    /** Starts full-duplex Live Voice mode with continuous listening and TTS barge-in. */
    fun startLiveVoice() {
        val previous = job
        if (reportVoiceCleanupInProgress(previous)) return
        permissionAction = null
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
        cancelVoice(preserveCorrection = true)
    }

    /** Explicitly pausing Live Voice is the only edit path that stops an active mic turn. */
    fun beginTranscriptCorrection(id: Long): TranscriptCorrection? {
        val offered = currentCorrection(id) ?: return null
        if (_liveVoiceActive.value) {
            if (_state.value == AssistantState.THINKING) return null
            cancelVoice(preserveCorrection = true)
        } else if (_state.value != AssistantState.IDLE) return null
        return offered
    }

    /** Runs a new request, never a correction to history, pending approval, or permission. */
    fun submitTranscriptCorrection(id: Long, text: String): Boolean {
        if (text.isBlank() || _state.value != AssistantState.IDLE || _liveVoiceActive.value || job?.isActive == true ||
            currentCorrection(id) == null
        ) return false
        currentCorrection(id)?.let { indianEnglish.learn(it.text, text) }
        _transcriptCorrection.value = null
        onText(text)
        return true
    }

    private fun currentCorrection(id: Long): TranscriptCorrection? =
        _transcriptCorrection.value?.takeIf {
            it.id == id && pending == null && _approval.value == null && permissionAction == null
        }

    /** Ends listening early and submits whatever speech was captured so far. */
    fun onFinishSpeaking() {
        if (_state.value == AssistantState.LISTENING) stt.finishListening()
    }

    fun cancel() = cancelVoice()

    private fun cancelVoice(preserveCorrection: Boolean = false) {
        micRequest = null
        if (!preserveCorrection) _transcriptCorrection.value = null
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

    internal fun onQuickUndo(actionId: Long) {
        if (actionId <= 0 || job?.isActive == true || pending != null || permissionAction != null ||
            _state.value != AssistantState.IDLE) return
        _transcriptCorrection.value = null
        job = scope.launch {
            try {
                _state.value = AssistantState.THINKING
                _events.emit(AssistantEvent.Heard("Undo this save"))
                val response = try {
                    router.quickUndo(ctx, actionId)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    AssistantResponse("I couldn't undo that action.")
                }
                publishResponse(response)
            } finally {
                _state.value = AssistantState.IDLE
            }
        }
    }

    fun onText(text: String) {
        if (text.isBlank()) return
        _transcriptCorrection.value = null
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
        val claimed = confirmation ?: return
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
                if (confirmation !== claimed || pending !is Confirm) return@launch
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
            if (permission != MIC_PERMISSION) return
            val request = micRequest ?: return
            micRequest = null
            // An Android dialog can outlive its chat, or close while the rationale is still spoken.
            if (!granted || request.owner !== job || request.owner.isCancelled ||
                request.started.elapsedNow() >= 45.seconds) return
            if (request.owner.isActive) {
                request.owner.cancel()
                tts.stop()
            }
            job = scope.launch {
                request.owner.join()
                if (request.started.elapsedNow() < 45.seconds) {
                    runConversation(liveMode = request.live, resumedAfterGrant = true)
                }
            }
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
        resumedAfterGrant: Boolean = false,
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
            var retriedPending = false
            var completedTurns = 0
            var consecutiveLiveTimeouts = 0
            var wakeCommand = wakeTriggered
            var retriedWakeCommand = false
            val keepListening = liveMode || continuousVoice()
            while (again) {
                val isApprovalTurn = pending is Confirm
                if (confirmationExpired()) {
                    clearPending()
                    if (completedTurns > 0) {
                        speakPrompt("That confirmation expired. Ask again to start over.")
                        break
                    }
                }
                if (isApprovalTurn) interruptedSpeech?.fill(0)
                val interruption = interruptedSpeech.takeUnless { isApprovalTurn }
                interruptedSpeech = null
                if (completedTurns > 0 && interruption == null && !_bargeInTriggered.value) delay(200L)
                _bargeInTriggered.value = false
                onVoicePhase(VoicePhase.LISTENING_STT)
                // Bind this recording to one visible card, even if a tap races a late final.
                val approvalId = if (pending is Confirm) _approval.value?.id ?: break else null
                val isConfirming = approvalId != null
                val afterWake = wakeCommand && !isConfirming
                wakeCommand = false
                var needsAudioRelease = false
                val capturedResult = try {
                    _captureStage.value = CaptureStage.PREPARING
                    _state.value = AssistantState.LISTENING
                    // Interruption is already recorded. Only prepare another microphone session if
                    // a continuous recording could not be decoded (e.g., no local ASR pack).
                    val captured = interruption?.let {
                        try {
                            decodeInterruption?.invoke(it)
                        } finally {
                            it.fill(0)
                        }
                    }
                    if (captured is SttResult.Text) {
                        captured
                    } else {
                        if (!afterWake) {
                            needsAudioRelease = true
                            audio?.prepare()
                        }
                        withContext(CaptureCue { _captureStage.value = it }) {
                            when {
                                isConfirming -> stt.listenForConfirmation()
                                afterWake -> withContext(WakeCommandCapture) { listenWithTranscript() }
                                liveMode -> withContext(LiveVoiceCapture) { listenWithTranscript() }
                                else -> listenWithTranscript()
                            }
                        }
                    }
                } finally {
                    if (needsAudioRelease) audio?.release()
                }
                currentCoroutineContext().ensureActive()
                if (approvalId != null) {
                    if (confirmationExpired()) {
                        clearPending()
                        speakPrompt("That confirmation expired. Ask again to start over.")
                        break
                    }
                    if (_approval.value?.id != approvalId || pending !is Confirm) break
                }
                val result = if (isConfirming && capturedResult is SttResult.Text &&
                    isNonSpeechNoise(capturedResult.text, confirming = true)
                ) SttResult.Failure(SttFailure.NO_MATCH) else capturedResult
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
                        if (approvalId != null) {
                            // Only a missed reply earns a spoken retry. Never silently reopen a
                            // busy/denied mic, replace the card or extend the approval deadline.
                            if (retriedApprovalId != approvalId &&
                                result.reason in setOf(SttFailure.NO_MATCH, SttFailure.TIMEOUT, SttFailure.OTHER)
                            ) {
                                retriedApprovalId = approvalId
                                speakPrompt("Say yes to confirm, no to cancel, or tap a button on screen.")
                                continue
                            }
                            val reason = when (result.reason) {
                                SttFailure.NO_PERMISSION -> "For voice, allow microphone access in app settings."
                                SttFailure.BUSY -> "The microphone is busy."
                                SttFailure.UNAVAILABLE -> "Speech recognition isn't available."
                                SttFailure.NETWORK -> Spoken.NETWORK
                                else -> Spoken.DIDNT_CATCH
                            }
                            speakPrompt("$reason Tap Confirm or Cancel on screen.")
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
                            result.reason in setOf(SttFailure.NO_MATCH, SttFailure.TIMEOUT)
                        ) {
                            // User finished talking or recognizer yielded after a follow-up turn; exit voice mode quietly.
                            again = false
                            break
                        }
                        if (result.reason == SttFailure.NO_PERMISSION) {
                            _transcriptCorrection.value = null
                            if (!resumedAfterGrant || completedTurns > 0) {
                                micRequest = MicRequest(currentCoroutineContext().job, clock.markNow(), liveMode)
                                _events.emit(AssistantEvent.PermissionNeeded(MIC_PERMISSION))
                            }
                        }
                        val message = failureMessage(result.reason)
                        _captureError.value = message
                        try {
                            speakPrompt(message)
                        } finally {
                            _captureError.value = null
                        }
                        clearPending()
                        again = false
                    }
                    is SttResult.Text -> {
                        retriedPending = false
                        if (isNonSpeechNoise(result.text, confirming = isConfirming)) {
                            if (liveMode && consecutiveLiveTimeouts < 1) {
                                consecutiveLiveTimeouts++
                                continue
                            }
                            // Ignore wind/music STT hallucination tags like (Music), (whistling), (crickets chirping)
                            // and exit voice mode quietly so background noise never traps the user in a loop.
                            again = false
                            break
                        }
                        consecutiveLiveTimeouts = 0
                        val command = if (pending == null && !isConfirming) {
                            val heard = voiceCommand(result.text)
                            if (useIndianEnglish()) indianEnglish.repair(heard) else heard
                        } else result.text
                        val normalizedEnd = Utterance(command).text
                        if (keepListening && (completedTurns > 0 || liveMode) && pending == null &&
                            normalizedEnd in voiceStopPhrases
                        ) {
                            speakPrompt("Okay.")
                            again = false
                        } else {
                            again = respond(command, voice = true, keepOpen = keepListening, liveMode = liveMode, fromMic = true)
                            completedTurns++
                        }
                    }
                }
            }
        } catch (e: PermissionNeeded) {
            clearPending()
            _transcriptCorrection.value = null
            _events.emit(AssistantEvent.PermissionNeeded(e.permission))
            speak(Spoken.needPermission("use your Bluetooth headset"))
        } finally {
            _voiceLevel.value = 0f
            _streamingResponse.value = ""
            _liveVoiceActive.value = false
            _bargeInTriggered.value = false
            interruptedSpeech?.fill(0)
            interruptedSpeech = null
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
        fromMic: Boolean = false,
    ): Boolean {
        _transcriptCorrection.value = null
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
        if (fromMic && toResume == null && !expired && response.pending == null &&
            response.needsPermission == null
        ) {
            _transcriptCorrection.value = TranscriptCorrection(++nextTranscriptCorrectionId, text)
        }
        if (voice && response.spoken.isNotBlank()) speak(response.spoken, allowBargeIn = liveMode)
        val stayOpen = voice && keepOpen && !shouldYieldMicAfterResponse(response)
        return (pending != null || stayOpen) && response.needsPermission == null
    }

    private suspend fun publishResponse(response: AssistantResponse, existingApproval: Confirmation? = null) {
        pending = response.pending
        if (pending is Confirm) showApproval(existingApproval ?: Confirmation(response.display, clock.markNow()))
        _events.emit(AssistantEvent.Responded(response))
        response.needsPermission?.let { permission ->
            _transcriptCorrection.value = null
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
        retriedApprovalId = null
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
        // Never recognize an approval from audio that overlaps a spoken approval prompt.
        // Keep the existing post-prompt hands-free confirmation and on-screen buttons.
        if (!allowBargeIn || pending is Confirm || monitor == null || decodeInterruption == null ||
            !allowOverlappingLiveCapture()
        ) {
            tts.speak(text)
            return
        }
        coroutineScope {
            val accepted = AtomicBoolean(false)
            val ttsJob = launch { tts.speakForLive(text) }
            val monitorJob = async {
                monitor({ level -> _voiceLevel.value = level }) onInterrupt@{
                    if (!ttsJob.isActive) return@onInterrupt false
                    accepted.set(true)
                    _bargeInTriggered.value = true
                    tts.stop()
                    ttsJob.cancel()
                    true
                }
            }
            try {
                ttsJob.join()
                if (accepted.get()) interruptedSpeech = monitorJob.await()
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
        private const val MIC_PERMISSION = "android.permission.RECORD_AUDIO"
        val retryableSpeechFailures = setOf(SttFailure.NO_MATCH, SttFailure.TIMEOUT, SttFailure.BUSY, SttFailure.OTHER)
        private val nonSpeechTagRegex = Regex("""^(?:\([^)]{1,40}\)|\[[^\]]{1,40}\]|\*[^*]{1,40}\*|<[^>]{1,40}>|[♪♫\s.,!?-]+)+$""")

        // Only repair an isolated microphone greeting. Never rewrite typed HRV questions,
        // quoted text, contact names or pending confirmations.
        private val misheardGreeting = Regex("""(?:(?:hey|hi|hello) +)?h[ .-]*r[ .-]*v""")
        private val addressed = Regex("""^(?:hey|hello|hi)\s+jarvis\b[\s,.:!?]+""", RegexOption.IGNORE_CASE)
        internal fun voiceCommand(raw: String): String {
            val clean = Utterance(raw).text
            if (clean == "jarvis" || misheardGreeting.matches(clean)) return "Hey Jarvis"
            val trimmed = raw.trim()
            return CricketQuery.voice(addressed.replaceFirst(trimmed, "").ifBlank { raw })
        }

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
