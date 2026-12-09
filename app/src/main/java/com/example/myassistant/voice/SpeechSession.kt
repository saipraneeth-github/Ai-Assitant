package com.example.myassistant.voice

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
    data class Error(val reason: SttFailure, val retryable: Boolean = false) : RecognitionEvent
}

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
    ): SttResult = try {
        withTimeoutOrNull(if (confirmation) 5_000L else 30_000L) {
            collectTurn(confirmation, onPartial, onRmsChanged)
        } ?: SttResult.Failure(SttFailure.TIMEOUT)
    } finally {
        onRmsChanged(0f)
    }

    private suspend fun collectTurn(
        confirmation: Boolean,
        onPartial: (String) -> Unit,
        onRmsChanged: (Float) -> Unit,
    ): SttResult {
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
                return if (visible.isEmpty()) SttResult.Failure(SttFailure.NO_MATCH) else SttResult.Text(visible)
            }
            when (val event = segment.event) {
                is RecognitionEvent.Final -> {
                    val text = event.text.trim()
                    if (text.isEmpty()) return SttResult.Failure(SttFailure.NO_MATCH)
                    finalized = join(finalized, text)
                    if (confirmation) return SttResult.Text(finalized)
                    visible = finalized
                    onPartial(finalized)
                    if (!stitch) return SttResult.Text(finalized)
                    retries = 0
                    delay(60L)
                    if (finishRequested.isCompleted) return SttResult.Text(visible)
                }
                is RecognitionEvent.Error -> {
                    if (finalized.isNotEmpty() && segment.ready && !segment.speechStarted &&
                        event.reason in setOf(SttFailure.NO_MATCH, SttFailure.TIMEOUT)
                    ) return SttResult.Text(finalized)
                    if (!event.retryable || segment.speechStarted || retries >= 2) {
                        return if (finalized.isNotEmpty()) SttResult.Text(finalized) else SttResult.Failure(event.reason)
                    }
                    delay(300L * ++retries)
                }
                else -> error("Expected a terminal recognition event")
            }
        }
    }

    private data class Segment(val event: RecognitionEvent, val ready: Boolean, val speechStarted: Boolean)

    private suspend fun collectSegment(
        confirmation: Boolean,
        continuation: Boolean,
        onPartial: (String) -> Unit,
        onRmsChanged: (Float) -> Unit,
    ): Segment? = coroutineScope {
        if (!confirmation && finishRequested.isCompleted) return@coroutineScope null
        val events = recognize(confirmation).produceIn(this)
        var ready = false
        var speechStarted = false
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
                    onRmsChanged(event.level)
                }
            }

            var waitMs = 3_000L
            while (true) {
                val event = withTimeoutOrNull(waitMs) { nextMeaningfulEvent() }
                if (event == null) {
                    if (!confirmation && finishRequested.isCompleted) return@coroutineScope null
                    val error = if (!ready && !speechStarted) RecognitionEvent.Error(SttFailure.BUSY, retryable = true)
                    else RecognitionEvent.Error(SttFailure.TIMEOUT)
                    return@coroutineScope Segment(error, ready, speechStarted)
                }
                when (event) {
                    RecognitionEvent.Ready -> {
                        ready = true
                        waitMs = if (continuation) 3_000L else 7_000L
                    }
                    RecognitionEvent.SpeechStarted -> {
                        speechStarted = true
                        waitMs = 12_000L
                    }
                    is RecognitionEvent.Partial -> {
                        speechStarted = true
                        waitMs = 12_000L
                        if (!confirmation && event.text.isNotBlank()) onPartial(event.text.trim())
                    }
                    is RecognitionEvent.Final, is RecognitionEvent.Error ->
                        return@coroutineScope Segment(event, ready, speechStarted)
                    is RecognitionEvent.Rms -> error("RMS is consumed before speech events")
                }
            }
            @Suppress("UNREACHABLE_CODE")
            null
        } finally {
            events.cancel()
        }
    }

    private fun join(prefix: String, text: String): String = if (prefix.isEmpty()) text else "$prefix $text"
}
