package com.example.myassistant.core

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * Collects LLM deltas, speaks each complete summary sentence as soon as it exists (one at a time),
 * and returns the parsed result for display. Cancels or fails => speech is stopped and the error is rethrown.
 * Does not touch the Orchestrator state: the calling skill returns AssistantResponse(spoken = "", display = ...).
 */
suspend fun speakStream(
    tokens: Flow<String>,
    tts: TtsEngine,
    parser: SummaryStreamParser = SummaryStreamParser(),
): SummaryStreamParser.Result = coroutineScope {
    val sentences = Channel<String>(Channel.UNLIMITED)
    val speaker = launch { for (s in sentences) tts.speak(s) }
    try {
        tokens.collect { delta -> parser.feed(delta).forEach { sentences.trySend(it) } }
        val result = parser.finish()
        result.remaining.forEach { sentences.trySend(it) }
        sentences.close()
        speaker.join()
        result
    } catch (e: Throwable) {
        sentences.close()
        speaker.cancel()
        tts.stop()
        throw e
    }
}
