package com.example.myassistant.core

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Marks automatic Live listening, not an approval or mic opened during playback. */
internal object LiveVoiceCapture : AbstractCoroutineContextElement(Key) {
    object Key : CoroutineContext.Key<LiveVoiceCapture>
}

enum class SttFailure { NO_PERMISSION, NO_MATCH, TIMEOUT, BUSY, NETWORK, UNAVAILABLE, OTHER }

sealed interface SttResult {
    data class Text(val text: String) : SttResult
    data class Failure(val reason: SttFailure) : SttResult
}

internal enum class CaptureStage { PREPARING, READY, PROCESSING }

/** Scoped to the active recognition call, including handoffs between recognizers. */
internal class CaptureCue(private val publish: (CaptureStage) -> Unit) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<CaptureCue>
    private var stage = CaptureStage.PREPARING

    fun update(next: CaptureStage) {
        if (stage != next) {
            stage = next
            publish(next)
        }
    }

    fun frame(samples: Int, gated: Boolean) {
        if (samples > 0 && !gated) update(CaptureStage.READY)
    }
}

interface SttEngine {
    /** Suspends until one utterance is recognized or it fails. Cancelling the coroutine stops listening. */
    suspend fun listen(): SttResult

    /** Partial text is for display only. Callbacks are delivered in the listening coroutine's context. */
    suspend fun listen(onPartial: (String) -> Unit): SttResult = listen()

    /**
     * Streams both live partial text and normalized microphone energy (0f..1f) so the UI can render
     * a voice-reactive AI orb/waveform. Default delegates to [listen(onPartial)] for test stubs.
     */
    suspend fun listen(onPartial: (String) -> Unit, onRmsChanged: (Float) -> Unit): SttResult =
        listen(onPartial)

    /** Optional short yes/no recognition path. Implementations may use the ordinary listener. */
    suspend fun listenForConfirmation(): SttResult = listen()

    /** Ends listening early and commits whatever speech has been heard so far. */
    fun finishListening() = Unit

    fun cancel()
}

interface TtsEngine {
    /** Suspends until speech finishes (or fails). Must not throw. */
    suspend fun speak(text: String)
    /** Speaks using VOICE_COMMUNICATION audio usage when available so hardware AEC cancels speaker echo. */
    suspend fun speakForLive(text: String) = speak(text)
    fun stop()
}

/**
 * Routes audio for one capture (e.g. to a Bluetooth headset). The Orchestrator calls
 * [prepare] before listening and [release] before dispatch and playback. [prepare] may throw
 * [PermissionNeeded] to request BLUETOOTH_CONNECT lazily; without a headset it is a no-op.
 */
interface AudioSession {
    suspend fun prepare()
    fun release()
}
