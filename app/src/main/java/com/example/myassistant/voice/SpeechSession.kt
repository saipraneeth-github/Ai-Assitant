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
    data class Partial(val text: String) : RecognitionEvent
    data class Final(val text: String) : RecognitionEvent
    data class Error(val reason: SttFailure, val retryable: Boolean = false) : RecognitionEvent
}

/** Each collection owns one recognizer. Normal turns can join several finalized segments and support manual finish. */
internal class SpeechSession(private val recognize: (confirmation: Boolean) -> Flow<RecognitionEvent>) {
    private val finishRequested = CompletableDeferred<Unit>()
    private var lastHeard = ""

    /** Immediately completes an active normal turn with whatever transcript has been heard so far. */
    fun finishNow() {
        finishRequested.complete(Unit)
    }

    suspend fun listen(confirmation: Boolean, onPartial: (String) -> Unit = {}): SttResult {
        val result = withTimeoutOrNull(if (confirmation) 7_000L else 60_000L) {
            collectTurn(confirmation, onPartial)
        }
        return result ?: SttResult.Failure(SttFailure.TIMEOUT)
    }

    private suspend fun collectTurn(confirmation: Boolean, onPartial: (String) -> Unit): SttResult {
        val segments = mutableListOf<String>()
        var retries = 0
        while (true) {
            if (!confirmation && finishRequested.isCompleted) {
                return finishResult()
            }
            val segment = collectSegment(confirmation, joining = segments.isNotEmpty()) { partial ->
                val combined = (segments + partial).joinToString(" ").trim()
                if (combined.isNotEmpty()) lastHeard = combined
                onPartial(combined)
            }
                ?: return if (!confirmation && finishRequested.isCompleted) finishResult()
                else SttResult.Text(segments.joinToString(" "))
            when (val event = segment.event) {
                is RecognitionEvent.Final -> {
                    if (confirmation) return SttResult.Text(event.text)
                    segments.add(event.text)
                    lastHeard = segments.joinToString(" ").trim()
                    onPartial(lastHeard)
                    if (finishRequested.isCompleted) return SttResult.Text(lastHeard)
                    delay(60) // Let the completed recognizer tear down before opening another.
                }
                is RecognitionEvent.Error -> {
                    if (!confirmation && finishRequested.isCompleted) return finishResult()
                    val silence = event.reason == SttFailure.NO_MATCH || event.reason == SttFailure.TIMEOUT
                    if (silence && !segment.speechStarted && segments.isNotEmpty()) {
                        return SttResult.Text(segments.joinToString(" "))
                    }
                    if (!event.retryable || segment.speechStarted || retries >= 2) {
                        return SttResult.Failure(event.reason)
                    }
                    delay(300L * ++retries)
                }
                RecognitionEvent.Ready, RecognitionEvent.SpeechStarted, is RecognitionEvent.Partial ->
                    error("Expected a terminal recognition event")
            }
        }
    }

    private fun finishResult(): SttResult = if (lastHeard.isNotBlank()) SttResult.Text(lastHeard)
        else SttResult.Failure(SttFailure.NO_MATCH)

    private data class Segment(val event: RecognitionEvent, val speechStarted: Boolean)

    private suspend fun collectSegment(
        confirmation: Boolean,
        joining: Boolean,
        onPartial: (String) -> Unit,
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
            val first = if (armed == RecognitionEvent.Ready) {
                // Allow a comfortable 3.0s pause between clauses so speakers aren't cut off mid-thought.
                withTimeoutOrNull(if (joining) 3_000L else 8_000L) { receiveOrFinish() }
            } else armed
            if (first == null) return@coroutineScope if (joining || (!confirmation && finishRequested.isCompleted)) null else {
                Segment(RecognitionEvent.Error(SttFailure.TIMEOUT), false)
            }
            var event = first
            var speechStarted = false
            while (event is RecognitionEvent.Partial || event == RecognitionEvent.SpeechStarted) {
                speechStarted = true
                if (event is RecognitionEvent.Partial && !confirmation) onPartial(event.text)
                event = receiveOrFinish() ?: return@coroutineScope null
            }
            Segment(event, speechStarted)
        } finally {
            events.cancel()
        }
    }
}
