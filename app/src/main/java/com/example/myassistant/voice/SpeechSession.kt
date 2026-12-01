package com.example.myassistant.voice

import com.example.myassistant.core.SttFailure
import com.example.myassistant.core.SttResult
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.withTimeoutOrNull

internal sealed interface RecognitionEvent {
    data object Ready : RecognitionEvent
    data object SpeechStarted : RecognitionEvent
    data class Partial(val text: String) : RecognitionEvent
    data class Final(val text: String) : RecognitionEvent
    data class Error(val reason: SttFailure, val retryable: Boolean = false) : RecognitionEvent
}

/** Each collection owns one recognizer. Normal turns can join several finalized segments. */
internal class SpeechSession(private val recognize: (confirmation: Boolean) -> Flow<RecognitionEvent>) {
    suspend fun listen(confirmation: Boolean, onPartial: (String) -> Unit = {}): SttResult =
        withTimeoutOrNull(if (confirmation) 7_000L else 45_000L) { collectTurn(confirmation, onPartial) }
            ?: SttResult.Failure(SttFailure.TIMEOUT)

    private suspend fun collectTurn(confirmation: Boolean, onPartial: (String) -> Unit): SttResult {
        val segments = mutableListOf<String>()
        var retries = 0
        while (true) {
            val segment = collectSegment(confirmation, joining = segments.isNotEmpty()) { partial ->
                onPartial((segments + partial).joinToString(" "))
            }
                ?: return SttResult.Text(segments.joinToString(" "))
            when (val event = segment.event) {
                is RecognitionEvent.Final -> {
                    if (confirmation) return SttResult.Text(event.text)
                    segments.add(event.text)
                    onPartial(segments.joinToString(" "))
                    delay(60) // Let the completed recognizer tear down before opening another.
                }
                is RecognitionEvent.Error -> {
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

    private data class Segment(val event: RecognitionEvent, val speechStarted: Boolean)

    private suspend fun collectSegment(
        confirmation: Boolean,
        joining: Boolean,
        onPartial: (String) -> Unit,
    ): Segment? = coroutineScope {
        val events = recognize(confirmation).produceIn(this)
        try {
            val armed = withTimeoutOrNull(3_000) { events.receive() }
                ?: return@coroutineScope Segment(RecognitionEvent.Error(SttFailure.BUSY, retryable = true), false)
            val first = if (armed == RecognitionEvent.Ready) {
                withTimeoutOrNull(if (joining) 1_700L else 8_000L) { events.receive() }
            } else armed
            if (first == null) return@coroutineScope if (joining) null else {
                Segment(RecognitionEvent.Error(SttFailure.TIMEOUT), false)
            }
            var event = first
            var speechStarted = false
            while (event is RecognitionEvent.Partial || event == RecognitionEvent.SpeechStarted) {
                speechStarted = true
                if (event is RecognitionEvent.Partial && !confirmation) onPartial(event.text)
                event = events.receive()
            }
            Segment(event, speechStarted)
        } finally {
            events.cancel()
        }
    }
}
