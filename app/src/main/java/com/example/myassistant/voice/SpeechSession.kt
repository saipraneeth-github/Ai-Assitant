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

/**
 * Each collection owns one recognizer. Normal turns can join multiple spoken segments across brief
 * natural pauses, forward live voice energy levels, and support instant manual completion.
 */
internal class SpeechSession(private val recognize: (confirmation: Boolean) -> Flow<RecognitionEvent>) {
    private val finishRequested = CompletableDeferred<Unit>()
    private var lastHeard = ""

    /** Immediately completes an active normal turn with whatever transcript has been heard so far. */
    fun finishNow() {
        finishRequested.complete(Unit)
    }

    suspend fun listen(
        confirmation: Boolean,
        onPartial: (String) -> Unit = {},
        onRmsChanged: (Float) -> Unit = {},
    ): SttResult {
        val result = withTimeoutOrNull(if (confirmation) 7_000L else 60_000L) {
            collectTurn(confirmation, onPartial, onRmsChanged)
        }
        onRmsChanged(0f)
        return result ?: SttResult.Failure(SttFailure.TIMEOUT)
    }

    private suspend fun collectTurn(
        confirmation: Boolean,
        onPartial: (String) -> Unit,
        onRmsChanged: (Float) -> Unit,
    ): SttResult {
        val segments = mutableListOf<String>()
        var retries = 0
        while (true) {
            if (!confirmation && finishRequested.isCompleted) {
                return finishResult()
            }
            val segment = collectSegment(
                confirmation = confirmation,
                joining = segments.isNotEmpty(),
                onPartial = { partial ->
                    val combined = mergeSegments(segments, partial)
                    if (combined.isNotEmpty()) lastHeard = combined
                    onPartial(combined)
                },
                onRmsChanged = onRmsChanged,
            ) ?: return if (!confirmation && finishRequested.isCompleted) {
                finishResult()
            } else {
                SttResult.Text(segments.joinToString(" ").trim())
            }
            when (val event = segment.event) {
                is RecognitionEvent.Final -> {
                    if (confirmation) return SttResult.Text(event.text)
                    val clean = event.text.trim()
                    if (clean.isNotEmpty()) {
                        // Avoid duplicating if the recognizer re-emits the previous tail.
                        if (segments.lastOrNull()?.equals(clean, ignoreCase = true) != true) {
                            segments.add(clean)
                        }
                    }
                    lastHeard = segments.joinToString(" ").trim()
                    onPartial(lastHeard)
                    if (finishRequested.isCompleted) return SttResult.Text(lastHeard)
                    delay(50) // Let the completed recognizer tear down cleanly before re-arming.
                }
                is RecognitionEvent.Error -> {
                    if (!confirmation && finishRequested.isCompleted) return finishResult()
                    val silence = event.reason == SttFailure.NO_MATCH || event.reason == SttFailure.TIMEOUT
                    if (silence && !segment.speechStarted && segments.isNotEmpty()) {
                        return SttResult.Text(segments.joinToString(" ").trim())
                    }
                    if (!event.retryable || segment.speechStarted || retries >= 2) {
                        return SttResult.Failure(event.reason)
                    }
                    delay(300L * ++retries)
                }
                RecognitionEvent.Ready,
                RecognitionEvent.SpeechStarted,
                is RecognitionEvent.Rms,
                is RecognitionEvent.Partial ->
                    error("Expected a terminal recognition event")
            }
        }
    }

    private fun mergeSegments(committed: List<String>, partial: String): String {
        val cleanPartial = partial.trim()
        if (cleanPartial.isEmpty()) return committed.joinToString(" ").trim()
        if (committed.isEmpty()) return cleanPartial
        return (committed + cleanPartial).joinToString(" ").trim()
    }

    private fun finishResult(): SttResult = if (lastHeard.isNotBlank()) SttResult.Text(lastHeard)
        else SttResult.Failure(SttFailure.NO_MATCH)

    private data class Segment(val event: RecognitionEvent, val speechStarted: Boolean)

    private suspend fun collectSegment(
        confirmation: Boolean,
        joining: Boolean,
        onPartial: (String) -> Unit,
        onRmsChanged: (Float) -> Unit,
    ): Segment? = coroutineScope {
        val events = recognize(confirmation).produceIn(this)
        try {
            suspend fun receiveOrFinish(): RecognitionEvent? {
                if (confirmation) return events.receive()
                return select {
                    finishRequested.onAwait { null }
                    events.onReceive { it }
                }
            }

            val armed = withTimeoutOrNull(3_000) { receiveOrFinish() }
                ?: return@coroutineScope if (!confirmation && finishRequested.isCompleted) null else {
                    Segment(RecognitionEvent.Error(SttFailure.BUSY, retryable = true), false)
                }

            var current: RecognitionEvent? = armed
            // Skip early RMS ticks while waiting for Ready or initial speech.
            while (current is RecognitionEvent.Rms) {
                onRmsChanged(current.level)
                current = withTimeoutOrNull(3_000) { receiveOrFinish() }
            }
            val first = if (current == RecognitionEvent.Ready) {
                withTimeoutOrNull(if (joining) 3_000L else 8_000L) {
                    var next = receiveOrFinish()
                    while (next is RecognitionEvent.Rms) {
                        onRmsChanged(next.level)
                        next = receiveOrFinish()
                    }
                    next
                }
            } else {
                current
            }
            if (first == null) {
                return@coroutineScope if (joining || (!confirmation && finishRequested.isCompleted)) null else {
                    Segment(RecognitionEvent.Error(SttFailure.TIMEOUT), false)
                }
            }

            var event = first
            var speechStarted = false
            while (
                event is RecognitionEvent.Partial ||
                event is RecognitionEvent.Rms ||
                event == RecognitionEvent.SpeechStarted
            ) {
                when (event) {
                    is RecognitionEvent.Rms -> onRmsChanged(event.level)
                    is RecognitionEvent.Partial -> {
                        speechStarted = true
                        if (!confirmation) onPartial(event.text)
                    }
                    RecognitionEvent.SpeechStarted -> speechStarted = true
                    else -> Unit
                }
                event = receiveOrFinish() ?: return@coroutineScope null
            }
            Segment(event, speechStarted)
        } finally {
            events.cancel()
        }
    }
}
