package com.example.myassistant.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

enum class AssistantState { IDLE, LISTENING, THINKING, SPEAKING }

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
) {
    private val _state = MutableStateFlow(AssistantState.IDLE)
    val state: StateFlow<AssistantState> = _state

    private val _events = MutableSharedFlow<AssistantEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<AssistantEvent> = _events

    private var job: Job? = null
    private var pending: PendingAction? = null
    private var confirmationStarted: TimeMark? = null
    private var permissionAction: PermissionAction? = null

    private data class PermissionAction(
        val permission: String,
        val requestedAt: TimeMark,
        val run: suspend () -> AssistantResponse,
    )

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

    fun cancel() {
        job?.cancel()
        stt.cancel()
        tts.stop()
        clearPending()
        permissionAction = null
        _state.value = AssistantState.IDLE
    }

    fun onText(text: String) {
        val previous = job
        if (previous?.isActive == true || text.isBlank()) return
        permissionAction = null
        job = scope.launch {
            try {
                previous?.join()
                respond(text, voice = false)
            } finally {
                _state.value = AssistantState.IDLE
            }
        }
    }

    fun onPermissionResult(permission: String, granted: Boolean) {
        val action = permissionAction?.takeIf { it.permission == permission }
        if (action == null) {
            if (granted && permission != "android.permission.CALL_PHONE") onTrigger()
            return
        }
        permissionAction = null
        val previous = job
        job = scope.launch {
            previous?.join()
            try {
                _state.value = AssistantState.THINKING
                val response = when {
                    !granted -> AssistantResponse("Phone permission was not granted. The call was cancelled.")
                    action.requestedAt.elapsedNow() >= 45.seconds ->
                        AssistantResponse("Phone permission enabled. Ask me to call again.")
                    else -> action.run()
                }
                _events.emit(AssistantEvent.Responded(response))
                if (response.spoken.isNotBlank()) speak(response.spoken)
            } finally {
                _state.value = AssistantState.IDLE
            }
        }
    }

    private suspend fun runConversation() {
        try {
            audio?.prepare()   // route to a Bluetooth headset if present (may request permission)
            var again = true
            var retriedConfirmation = false
            while (again) {
                if (confirmationExpired()) clearPending()
                _state.value = AssistantState.LISTENING
                when (val result = stt.listen()) {
                    is SttResult.Failure -> {
                        if (pending is Confirm && !confirmationExpired() && result.reason in retryableSpeechFailures) {
                            if (!retriedConfirmation) {
                                retriedConfirmation = true
                                promptConfirmation("I didn't catch that. Say yes to confirm or no to cancel.")
                                continue
                            }
                            promptConfirmation("Tap Talk to resume confirmation, or wait for it to expire.")
                            break
                        }
                        if (result.reason == SttFailure.NO_PERMISSION) {
                            _events.emit(AssistantEvent.PermissionNeeded("android.permission.RECORD_AUDIO"))
                        }
                        speak(failureMessage(result.reason))
                        clearPending()
                        again = false
                    }
                    is SttResult.Text -> {
                        again = respond(result.text, voice = true)
                    }
                }
            }
        } catch (e: PermissionNeeded) {
            // Only audio.prepare() throws this here (Bluetooth routing); ask via the UI.
            clearPending()
            _events.emit(AssistantEvent.PermissionNeeded(e.permission))
            speak(Spoken.needPermission("use your Bluetooth headset"))
        } finally {
            audio?.release()
            _state.value = AssistantState.IDLE
        }
    }

    private suspend fun respond(text: String, voice: Boolean): Boolean {
        _events.emit(AssistantEvent.Heard(text))
        _state.value = AssistantState.THINKING
        if (confirmationExpired()) clearPending()
        val toResume = pending.also { pending = null }
        val response = router.handle(ctx, Utterance(text), toResume)
        pending = response.pending
        confirmationStarted = when {
            pending !is Confirm -> null
            toResume is Confirm -> confirmationStarted
            else -> clock.markNow()
        }
        _events.emit(AssistantEvent.Responded(response))
        response.needsPermission?.let { permission ->
            permissionAction = response.afterPermissionGranted?.let { PermissionAction(permission, clock.markNow(), it) }
            _events.emit(AssistantEvent.PermissionNeeded(permission))
        }
        if (voice && response.spoken.isNotBlank()) speak(response.spoken)
        return pending != null && response.needsPermission == null
    }

    private fun confirmationExpired() = confirmationStarted?.elapsedNow()?.let { it >= 45.seconds } == true

    private fun clearPending() {
        pending = null
        confirmationStarted = null
    }

    private suspend fun promptConfirmation(text: String) {
        _events.emit(AssistantEvent.Responded(AssistantResponse(text)))
        speak(text)
    }

    private suspend fun speak(text: String) {
        _state.value = AssistantState.SPEAKING
        tts.speak(text)
    }

    private fun failureMessage(reason: SttFailure) = when (reason) {
        SttFailure.NO_PERMISSION -> Spoken.NEED_MIC
        SttFailure.NO_MATCH, SttFailure.TIMEOUT -> Spoken.DIDNT_CATCH
        SttFailure.BUSY -> Spoken.BUSY
        SttFailure.NETWORK -> Spoken.NETWORK
        SttFailure.UNAVAILABLE -> Spoken.STT_UNAVAILABLE
        SttFailure.OTHER -> Spoken.DIDNT_CATCH
    }

    private companion object {
        val retryableSpeechFailures = setOf(SttFailure.NO_MATCH, SttFailure.TIMEOUT, SttFailure.BUSY)
    }
}
