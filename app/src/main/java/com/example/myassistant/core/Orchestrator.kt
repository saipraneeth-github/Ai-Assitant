package com.example.myassistant.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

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
) {
    private val _state = MutableStateFlow(AssistantState.IDLE)
    val state: StateFlow<AssistantState> = _state

    private val _events = MutableSharedFlow<AssistantEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<AssistantEvent> = _events

    private var job: Job? = null
    private var pending: PendingAction? = null

    /** Trigger button: starts a turn, or cancels if one is already running. */
    fun onTrigger() {
        if (job?.isActive == true) cancel() else job = scope.launch { runConversation() }
    }

    fun cancel() {
        job?.cancel()
        stt.cancel()
        tts.stop()
        pending = null
        _state.value = AssistantState.IDLE
    }

    private suspend fun runConversation() {
        try {
            audio?.prepare()   // route to a Bluetooth headset if present (may request permission)
            var again = true
            while (again) {
                _state.value = AssistantState.LISTENING
                when (val result = stt.listen()) {
                    is SttResult.Failure -> {
                        if (result.reason == SttFailure.NO_PERMISSION) {
                            _events.emit(AssistantEvent.PermissionNeeded("android.permission.RECORD_AUDIO"))
                        }
                        speak(failureMessage(result.reason))
                        pending = null
                        again = false
                    }
                    is SttResult.Text -> {
                        _events.emit(AssistantEvent.Heard(result.text))
                        _state.value = AssistantState.THINKING
                        val toResume = pending.also { pending = null }
                        val response = router.handle(ctx, Utterance(result.text), toResume)
                        pending = response.pending
                        _events.emit(AssistantEvent.Responded(response))
                        response.needsPermission?.let { _events.emit(AssistantEvent.PermissionNeeded(it)) }
                        // A streaming skill already spoke during run(); skip a blank spoken (D12).
                        if (response.spoken.isNotBlank()) speak(response.spoken)
                        again = pending != null
                    }
                }
            }
        } catch (e: PermissionNeeded) {
            // Only audio.prepare() throws this here (Bluetooth routing); ask via the UI.
            pending = null
            _events.emit(AssistantEvent.PermissionNeeded(e.permission))
            speak(Spoken.needPermission("use your Bluetooth headset"))
        } finally {
            audio?.release()
            _state.value = AssistantState.IDLE
        }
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
}
