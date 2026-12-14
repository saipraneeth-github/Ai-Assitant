package com.example.myassistant.voice

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withTimeoutOrNull

/** Audio consent is independent of internet/web lookup preferences. */
internal enum class OnlineSpeechMode { OFFLINE, WEB_ONLY, CLOUD }
internal enum class OnlineSpeechPhase { PRE_WAKE, COMMAND, CONFIRMATION }

internal data class OnlineSpeechGrant(val turnId: Long)

internal data class OnlineSpeechTurn(
    val turnId: Long,
    val mode: OnlineSpeechMode,
    val phase: OnlineSpeechPhase,
    val cloudGrant: OnlineSpeechGrant? = null,
)

internal enum class SpeechResultSource { LOCAL, CLOUD, LOCAL_FALLBACK }

internal sealed interface OnlineSpeechOutcome {
    /** Only this outcome may be submitted to the command router. Partials are display-only. */
    data class Final(val turnId: Long, val text: String, val source: SpeechResultSource) : OnlineSpeechOutcome
    data object Unavailable : OnlineSpeechOutcome
    data object Discarded : OnlineSpeechOutcome
}

/** A reviewed adapter must translate its retryable transport failures to this type. */
internal class OnlineSpeechDisconnected : Exception()

/**
 * Phase-one adapter contract only. No real transport is registered.
 * A connection accepts ordered signed PCM16 mono at 16 kHz, with at most one frame in flight.
 * Consume or copy a frame before returning; do not keep the given array. Any adapter-owned buffers
 * must be bounded and wiped at close. Implement suspend calls cooperatively and close promptly;
 * open must clean up partially opened connections if it fails or is cancelled. No automatic retry.
 */
internal fun interface OnlineSpeechTransport {
    suspend fun open(turnId: Long): Connection

    interface Connection {
        suspend fun sendFrame(samples: ShortArray): String?
        suspend fun finish(): String?
        fun close()
    }
}

/**
 * A dry-run submission seam for post-wake PCM. One instance owns one monotonically increasing turn
 * sequence. Callers transfer exclusive ownership of [decode]'s PCM, containing only this turn;
 * this adapter never touches mic/pre-roll, carries no conversation or private model context, and
 * zeroes that PCM before returning. It cannot retroactively recall audio already sent.
 */
internal class OnlineSpeechSession(
    private val transport: OnlineSpeechTransport,
    private val localDecode: suspend (OnlineSpeechTurn, ShortArray) -> String?,
    private val deadlineMs: Long = 12_000L,
) {
    init { require(deadlineMs in 1L..12_000L) }

    private val lock = Any()
    private var lastTurnId = 0L
    private var active: ActiveTurn? = null

    private class ActiveTurn(val turnId: Long, val job: Job) {
        var stopped = false // Accessed only while lock is held.
    }

    private class Stopped : CancellationException("Speech turn stopped")

    suspend fun decode(
        request: OnlineSpeechTurn,
        capturedPcm: ShortArray,
        onPartial: suspend (String) -> Unit = {},
    ): OnlineSpeechOutcome {
        var owned: ActiveTurn? = null
        try {
            return coroutineScope {
                val turn = ActiveTurn(request.turnId, coroutineContext.job)
                synchronized(lock) {
                    if (active != null || request.turnId <= lastTurnId) return@coroutineScope OnlineSpeechOutcome.Discarded
                    active = turn
                    lastTurnId = request.turnId
                    owned = turn
                }

                val outcome = when {
                    request.phase == OnlineSpeechPhase.PRE_WAKE -> OnlineSpeechOutcome.Discarded
                    capturedPcm.size !in 1..MAX_SAMPLES -> OnlineSpeechOutcome.Discarded
                    consentAllowsCloud(request) -> {
                        val cloud = try {
                            withTimeoutOrNull(deadlineMs) { decodeCloud(turn, capturedPcm, onPartial) }
                        } catch (_: OnlineSpeechDisconnected) {
                            null
                        }
                        ensureActive(turn)
                        if (cloud != null) OnlineSpeechOutcome.Final(turn.turnId, cloud, SpeechResultSource.CLOUD)
                        else decodeLocal(turn, request, capturedPcm, SpeechResultSource.LOCAL_FALLBACK)
                    }
                    else -> decodeLocal(turn, request, capturedPcm, SpeechResultSource.LOCAL)
                }

                ensureActive(turn)
                synchronized(lock) {
                    if (turn.stopped) OnlineSpeechOutcome.Discarded
                    else {
                        active = null
                        outcome
                    }
                }
            }
        } catch (_: Stopped) {
            // A session stop is a discarded turn; cancellation by the caller still propagates.
            currentCoroutineContext().ensureActive()
            return OnlineSpeechOutcome.Discarded
        } finally {
            capturedPcm.fill(0)
            synchronized(lock) { if (owned != null && active === owned) active = null }
        }
    }

    fun stop(turnId: Long) {
        val job = synchronized(lock) {
            val turn = active?.takeIf { it.turnId == turnId } ?: return
            turn.stopped = true
            turn.job
        }
        job.cancel(Stopped())
    }

    private suspend fun decodeCloud(
        turn: ActiveTurn,
        pcm: ShortArray,
        onPartial: suspend (String) -> Unit,
    ): String? {
        ensureActive(turn)
        val connection = transport.open(turn.turnId)
        try {
            var lastPartial: String? = null
            for (offset in pcm.indices step FRAME_SAMPLES) {
                ensureActive(turn)
                val frame = pcm.copyOfRange(offset, minOf(offset + FRAME_SAMPLES, pcm.size))
                val partial = try {
                    clean(connection.sendFrame(frame))
                } finally {
                    frame.fill(0)
                }
                ensureActive(turn)
                if (partial != null && partial != lastPartial) {
                    onPartial(partial)
                    lastPartial = partial
                }
            }
            ensureActive(turn)
            return clean(connection.finish())
        } finally {
            connection.close()
        }
    }

    private suspend fun decodeLocal(
        turn: ActiveTurn,
        request: OnlineSpeechTurn,
        pcm: ShortArray,
        source: SpeechResultSource,
    ): OnlineSpeechOutcome {
        ensureActive(turn)
        val text = withTimeoutOrNull(deadlineMs) { clean(localDecode(request, pcm)) }
        ensureActive(turn)
        return text?.let { OnlineSpeechOutcome.Final(turn.turnId, it, source) } ?: OnlineSpeechOutcome.Unavailable
    }

    private suspend fun ensureActive(turn: ActiveTurn) {
        currentCoroutineContext().ensureActive()
        if (synchronized(lock) { turn.stopped }) throw Stopped()
    }

    private fun consentAllowsCloud(request: OnlineSpeechTurn): Boolean =
        request.mode == OnlineSpeechMode.CLOUD &&
            request.phase == OnlineSpeechPhase.COMMAND &&
            request.cloudGrant?.turnId == request.turnId

    private fun clean(text: String?): String? =
        text?.take(MAX_TRANSCRIPT_CHARS)?.trim()?.takeIf { it.isNotBlank() && it.none(Char::isISOControl) }

    companion object {
        const val FRAME_SAMPLES = 320 // 20 ms at 16 kHz.
        const val MAX_SAMPLES = 16_000 * 20
        private const val MAX_TRANSCRIPT_CHARS = 2_000
    }
}
