package com.example.myassistant.core

enum class SttFailure { NO_PERMISSION, NO_MATCH, TIMEOUT, BUSY, NETWORK, UNAVAILABLE, OTHER }

sealed interface SttResult {
    data class Text(val text: String) : SttResult
    data class Failure(val reason: SttFailure) : SttResult
}

interface SttEngine {
    /** Suspends until one utterance is recognized or it fails. Cancelling the coroutine stops listening. */
    suspend fun listen(): SttResult
    fun cancel()
}

interface TtsEngine {
    /** Suspends until speech finishes (or fails). Must not throw. */
    suspend fun speak(text: String)
    fun stop()
}
