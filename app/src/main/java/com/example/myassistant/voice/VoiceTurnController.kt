package com.example.myassistant.voice

import com.example.myassistant.core.SpeechRequest
import com.example.myassistant.core.SttFailure
import com.example.myassistant.core.SttResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal enum class VoiceCaptureMode { TAP, LIVE }
internal enum class VoiceTurnPhase { IDLE, CAPTURING, DECODING, FINAL, FAILED, CANCELLED }
internal data class VoiceTurnSnapshot(val turnId: Long?, val phase: VoiceTurnPhase)
internal data class VoiceTurnRequest(val turnId: Long, val mode: VoiceCaptureMode, val speech: SpeechRequest)

/** A transferred private 32 ms mono PCM frame. Mic providers must not reuse its array. */
internal data class VoicePcmFrame(val samples: ShortArray, val rms: Float = 0f, val gated: Boolean = false)

internal fun interface VoicePcmSource {
    /** The mic must be closed by the time this call returns, including on cancellation. */
    suspend fun capture(mode: VoiceCaptureMode, onFrame: suspend (VoicePcmFrame) -> Boolean)
}

internal fun interface LocalVoiceTurnDecoder {
    suspend fun decode(
        request: VoiceTurnRequest,
        samples16k: ShortArray,
        onPartial: suspend (String) -> Unit,
    ): String?
}

/**
 * One local utterance owner from arming the recorder to accepting one final result.
 * This boundary never opens a provider, stores audio, or dispatches a partial.
 */
internal class VoiceTurnController(
    private val source: VoicePcmSource,
    private val vadFactory: () -> VadFrameScorer,
    private val decoder: LocalVoiceTurnDecoder,
    private val conditionQuietTaps: Boolean = false,
) {
    private class Active(
        val request: VoiceTurnRequest,
        val job: Job,
        val finishRequested: CompletableDeferred<Unit>,
    ) {
        var lastPartial: String? = null
    }

    private data class Decoded(val text: String?)

    private val lock = Any()
    private var active: Active? = null
    private var nextTurn = 0L
    private val _state = MutableStateFlow(VoiceTurnSnapshot(null, VoiceTurnPhase.IDLE))
    val state: StateFlow<VoiceTurnSnapshot> = _state.asStateFlow()

    suspend fun listen(
        mode: VoiceCaptureMode,
        request: SpeechRequest,
        onPartial: (String) -> Unit = {},
        onLevel: (Float) -> Unit = {},
        finishSignal: CompletableDeferred<Unit> = CompletableDeferred(),
    ): SttResult = coroutineScope {
        if (request.confirmation) return@coroutineScope SttResult.Failure(SttFailure.UNAVAILABLE)
        val turn = synchronized(lock) {
            if (active != null) null else {
                Active(
                    VoiceTurnRequest(++nextTurn, mode, request.copy(preferOffline = true)),
                    coroutineContext.job,
                    finishSignal,
                ).also {
                    active = it
                    _state.value = VoiceTurnSnapshot(it.request.turnId, VoiceTurnPhase.CAPTURING)
                }
            }
        } ?: return@coroutineScope SttResult.Failure(SttFailure.BUSY)
        val observerContext = coroutineContext.minusKey(Job)
        var scorer: VadFrameScorer? = null
        var segmenter: VadSegmenter? = null
        var ownedPcm: ShortArray? = null
        try {
            if (turn.finishRequested.isCompleted) return@coroutineScope failure(turn, SttFailure.NO_MATCH)
            val startTimeout = request.startTimeoutMs.coerceIn(96, 10_000)
            val maxUtterance = request.maxUtteranceMs.coerceIn(384, 30_000)
            val silence = request.silenceDurationMs.coerceIn(96, 3_000)
            val tap = conditionQuietTaps && mode == VoiceCaptureMode.TAP
            val vad = withContext(Dispatchers.IO) {
                vadFactory().also { scorer = it }.let {
                    VadSegmenter(
                        scorer = it,
                        silenceDurationMs = silence,
                        startTimeoutMs = startTimeout,
                        maxUtteranceMs = maxUtterance,
                        preRollFrames = if (tap && it.isSileroOnnx) 24 else 12,
                    ).also { segmenter = it }
                }
            }
            // Never amplify the energy-only fallback, live mode or gated playback.
            val gain = if (tap && scorer?.isSileroOnnx == true) QuietTapGain() else null
            var endpointReached = false
            var startExpired = false
            val capturedWithinWindow = withTimeoutOrNull((startTimeout + maxUtterance + 1_000).toLong()) {
                val capture = async(start = CoroutineStart.LAZY) {
                    source.capture(mode) process@{ frame ->
                        currentCoroutineContext().ensureActive()
                        if (endpointReached || !isIn(turn, VoiceTurnPhase.CAPTURING)) return@process false
                        require(frame.samples.size == FRAME_SAMPLES) { "Voice frame must be 32 ms at 16 kHz" }
                        if (tap && gain == null && !frame.gated) AudioCaptureManager.boostLowLevelSpeech(frame.samples)
                        withContext(observerContext) {
                            publishWhile(turn, VoiceTurnPhase.CAPTURING) {
                                onLevel(if (frame.gated) 0f else frame.rms.coerceIn(0f, 1f))
                            }
                        }

                        val detection = if (gain != null && !frame.gated) frame.samples.copyOf().also(gain::apply)
                            else frame.samples
                        val result = try {
                            vad.process(detection, frame.gated, retainedFrame = frame.samples)
                        } finally {
                            if (detection !== frame.samples) detection.fill(0)
                        }
                        when (val decision = result) {
                            VadSegmenter.Decision.StartTimeout -> {
                                startExpired = true
                                endpointReached = true
                            }
                            is VadSegmenter.Decision.SpeechEnd -> {
                                ownedPcm = decision.utterancePcm
                                endpointReached = true
                            }
                            else -> Unit
                        }
                        !endpointReached
                    }
                }
                select<Unit> {
                    turn.finishRequested.onAwait { capture.cancelAndJoin() }
                    capture.onAwait { }
                }
                true
            } == true
            coroutineContext.ensureActive()
            if (ownedPcm == null && !endpointReached) ownedPcm = vad.forceCommit()
            val pcm = ownedPcm ?: return@coroutineScope failure(
                turn, if (startExpired || !capturedWithinWindow) SttFailure.TIMEOUT else SttFailure.NO_MATCH,
            )
            if (!transition(turn, VoiceTurnPhase.CAPTURING, VoiceTurnPhase.DECODING)) {
                throw CancellationException("Voice turn no longer captures")
            }
            withContext(observerContext) {
                publishWhile(turn, VoiceTurnPhase.DECODING) { onLevel(0f) }
            }
            // Cooperative timeout: do not detach or forcibly kill native inference. A late final
            // must be discarded, and the controller keeps ownership until that backend returns.
            val decoded = withTimeoutOrNull(DECODE_TIMEOUT_MS) {
                gain?.prepareDecode(pcm)
                val decodingJob = currentCoroutineContext().job
                Decoded(decoder.decode(turn.request, pcm) { partial ->
                    // A callback may arrive late or from another dispatcher.
                    if (decodingJob.isActive && partial.isNotBlank() && isIn(turn, VoiceTurnPhase.DECODING)) {
                        withContext(observerContext) {
                            publishWhile(turn, VoiceTurnPhase.DECODING) {
                                if (turn.lastPartial != partial) {
                                    turn.lastPartial = partial
                                    onPartial(partial)
                                }
                            }
                        }
                    }
                })
            } ?: return@coroutineScope failure(turn, SttFailure.TIMEOUT)
            val text = decoded.text?.trim()?.takeIf { it.isNotEmpty() }
                ?: return@coroutineScope failure(turn, SttFailure.NO_MATCH)
            coroutineContext.ensureActive()
            if (!transition(turn, VoiceTurnPhase.DECODING, VoiceTurnPhase.FINAL)) {
                throw CancellationException("Voice turn no longer decodes")
            }
            SttResult.Text(text)
        } catch (e: CancellationException) {
            synchronized(lock) {
                if (active === turn) _state.value = VoiceTurnSnapshot(turn.request.turnId, VoiceTurnPhase.CANCELLED)
            }
            throw e
        } catch (_: SecurityException) {
            failure(turn, SttFailure.NO_PERMISSION)
        } catch (_: Exception) {
            failure(turn, SttFailure.OTHER)
        } catch (_: LinkageError) {
            failure(turn, SttFailure.UNAVAILABLE)
        } finally {
            try {
                ownedPcm?.fill(0)
                // Do not combine dispatchers with NonCancellable: returning to the cancelled
                // listening dispatcher could throw before the old turn releases ownership.
                withContext(NonCancellable) {
                    withContext(Dispatchers.IO) {
                        runCatching { segmenter?.reset() }
                        runCatching { scorer?.close() }
                    }
                }
            } finally {
                synchronized(lock) {
                    if (active === turn) {
                        active = null
                        onLevel(0f)
                    }
                }
            }
        }
    }

    fun finishListening() = synchronized(lock) {
        active?.takeIf { _state.value.phase == VoiceTurnPhase.CAPTURING }?.finishRequested?.complete(Unit)
        Unit
    }

    fun cancel() {
        val turn = synchronized(lock) {
            active?.also {
                _state.value = VoiceTurnSnapshot(it.request.turnId, VoiceTurnPhase.CANCELLED)
            }
        }
        turn?.job?.cancel()
    }

    private fun isIn(turn: Active, phase: VoiceTurnPhase): Boolean = synchronized(lock) {
        active === turn && _state.value.phase == phase
    }

    private fun publishWhile(turn: Active, phase: VoiceTurnPhase, publish: () -> Unit) = synchronized(lock) {
        if (active === turn && _state.value.phase == phase && turn.job.isActive) publish()
    }

    private fun transition(turn: Active, from: VoiceTurnPhase, to: VoiceTurnPhase): Boolean = synchronized(lock) {
        if (active !== turn || _state.value.phase != from || !turn.job.isActive) return false
        _state.value = VoiceTurnSnapshot(turn.request.turnId, to)
        true
    }

    private fun failure(turn: Active, reason: SttFailure): SttResult.Failure = synchronized(lock) {
        if (active !== turn || _state.value.phase == VoiceTurnPhase.CANCELLED || !turn.job.isActive) {
            throw CancellationException("Voice turn cancelled")
        }
        _state.value = VoiceTurnSnapshot(turn.request.turnId, VoiceTurnPhase.FAILED)
        SttResult.Failure(reason)
    }

    companion object {
        const val FRAME_SAMPLES = 512
        private const val DECODE_TIMEOUT_MS = 15_000L
    }
}
