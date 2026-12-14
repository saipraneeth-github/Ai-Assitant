package com.example.myassistant.voice

import com.example.myassistant.core.CaptureCue
import com.example.myassistant.core.CaptureStage
import com.example.myassistant.core.SttFailure
import com.example.myassistant.core.SttResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

internal sealed interface RecognitionEvent {
    data object Ready : RecognitionEvent
    data object SpeechStarted : RecognitionEvent
    data class Rms(val level: Float) : RecognitionEvent
    data class Partial(val text: String) : RecognitionEvent
    data class Final(val text: String) : RecognitionEvent
    data class Error(
        val reason: SttFailure,
        val retryable: Boolean = false,
        val setupFailure: Boolean = false,
    ) : RecognitionEvent
}

/** A failure reason alone never proves that another microphone can be opened. */
internal data class RecognitionAttempt(val result: SttResult, val setupFailed: Boolean = false)

/** Combines finalized command segments. Only an explicit Use transcript can submit partial speech. */
internal class SpeechSession(
    private val stitch: Boolean = true,
    private val recognize: (confirmation: Boolean) -> Flow<RecognitionEvent>,
) {
    private val finishRequested = CompletableDeferred<Unit>()
    private var visible = ""

    fun finishNow() {
        finishRequested.complete(Unit)
    }

    suspend fun listen(
        confirmation: Boolean,
        onPartial: (String) -> Unit = {},
        onRmsChanged: (Float) -> Unit = {},
    ): SttResult = listenAttempt(confirmation, onPartial, onRmsChanged).result

    suspend fun listenAttempt(
        confirmation: Boolean,
        onPartial: (String) -> Unit = {},
        onRmsChanged: (Float) -> Unit = {},
    ): RecognitionAttempt = try {
        withTimeoutOrNull(if (confirmation) 5_000L else 30_000L) {
            collectTurn(confirmation, onPartial, onRmsChanged)
        } ?: RecognitionAttempt(SttResult.Failure(SttFailure.TIMEOUT))
    } finally {
        onRmsChanged(0f)
    }

    private suspend fun collectTurn(
        confirmation: Boolean,
        onPartial: (String) -> Unit,
        onRmsChanged: (Float) -> Unit,
    ): RecognitionAttempt {
        var finalized = ""
        var retries = 0
        while (true) {
            val segment = collectSegment(
                confirmation = confirmation,
                continuation = finalized.isNotEmpty(),
                onPartial = { partial ->
                    visible = join(finalized, partial)
                    onPartial(visible)
                },
                onRmsChanged = onRmsChanged,
            )
            if (segment == null) {
                return RecognitionAttempt(
                    if (visible.isEmpty()) SttResult.Failure(SttFailure.NO_MATCH) else SttResult.Text(visible),
                )
            }
            when (val event = segment.event) {
                is RecognitionEvent.Final -> {
                    val text = event.text.trim()
                    if (text.isEmpty()) return RecognitionAttempt(SttResult.Failure(SttFailure.NO_MATCH))
                    finalized = join(finalized, text)
                    if (confirmation) return RecognitionAttempt(SttResult.Text(finalized))
                    visible = finalized
                    onPartial(finalized)
                    if (!stitch) return RecognitionAttempt(SttResult.Text(finalized))
                    retries = 0
                    delay(60L)
                    if (finishRequested.isCompleted) return RecognitionAttempt(SttResult.Text(visible))
                }
                is RecognitionEvent.Error -> {
                    // Revocation invalidates the entire turn, even a finalized dictation prefix.
                    if (event.reason == SttFailure.NO_PERMISSION) {
                        visible = ""
                        onPartial("")
                        return RecognitionAttempt(SttResult.Failure(event.reason))
                    }
                    // A failed optional continuation must never restart the whole utterance.
                    if (finalized.isNotEmpty()) return RecognitionAttempt(SttResult.Text(finalized))
                    val setupFailed = event.setupFailure && !segment.captureObserved &&
                        !finishRequested.isCompleted &&
                        event.reason in setOf(SttFailure.UNAVAILABLE, SttFailure.BUSY, SttFailure.OTHER)
                    if (!setupFailed || !event.retryable || retries >= 2) {
                        return RecognitionAttempt(SttResult.Failure(event.reason), setupFailed)
                    }
                    delay(300L * ++retries)
                }
                else -> error("Expected a terminal recognition event")
            }
        }
    }

    private data class Segment(val event: RecognitionEvent, val captureObserved: Boolean)

    private suspend fun collectSegment(
        confirmation: Boolean,
        continuation: Boolean,
        onPartial: (String) -> Unit,
        onRmsChanged: (Float) -> Unit,
    ): Segment? = coroutineScope {
        if (!confirmation && finishRequested.isCompleted) return@coroutineScope null
        val cue = coroutineContext[CaptureCue]
        cue?.update(CaptureStage.PREPARING)
        val events = recognize(confirmation).produceIn(this)
        var ready = false
        var speechStarted = false
        var sawLevel = false
        try {
            suspend fun nextMeaningfulEvent(): RecognitionEvent? {
                while (true) {
                    val event = if (confirmation) events.receiveCatching().getOrNull() else select {
                        finishRequested.onAwait { null }
                        events.onReceiveCatching { it.getOrNull() }
                    }
                    if (event !is RecognitionEvent.Rms) {
                        return event ?: if (finishRequested.isCompleted) null
                        else RecognitionEvent.Error(SttFailure.OTHER)
                    }
                    sawLevel = true
                    onRmsChanged(event.level)
                }
            }

            var waitMs = 3_000L
            while (true) {
                val event = withTimeoutOrNull(waitMs) { nextMeaningfulEvent() }
                if (event == null) {
                    if (!confirmation && finishRequested.isCompleted) return@coroutineScope null
                    // Missing callbacks are not proof of failed setup. Keep the failure, not a retry.
                    val error = if (!ready && !speechStarted) RecognitionEvent.Error(SttFailure.BUSY)
                    else RecognitionEvent.Error(SttFailure.TIMEOUT)
                    return@coroutineScope Segment(error, ready || speechStarted || sawLevel)
                }
                when (event) {
                    RecognitionEvent.Ready -> {
                        cue?.update(CaptureStage.READY)
                        ready = true
                        waitMs = if (continuation) 3_000L else 7_000L
                    }
                    RecognitionEvent.SpeechStarted -> {
                        cue?.update(CaptureStage.READY)
                        speechStarted = true
                        waitMs = 12_000L
                    }
                    is RecognitionEvent.Partial -> {
                        if (event.text.isNotBlank()) cue?.update(CaptureStage.READY)
                        speechStarted = true
                        waitMs = 12_000L
                        if (!confirmation && event.text.isNotBlank()) onPartial(event.text.trim())
                    }
                    is RecognitionEvent.Final, is RecognitionEvent.Error ->
                        return@coroutineScope Segment(event, ready || speechStarted || sawLevel)
                    is RecognitionEvent.Rms -> error("RMS is consumed before speech events")
                }
            }
            @Suppress("UNREACHABLE_CODE")
            null
        } finally {
            cue?.update(CaptureStage.PROCESSING)
            events.cancel()
        }
    }

    private fun join(prefix: String, text: String): String = if (prefix.isEmpty()) text else "$prefix $text"
}
