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

/**
 * Routes audio for one assistant turn (e.g. to a Bluetooth headset). The Orchestrator calls
 * [prepare] before listening and [release] when the turn ends. [prepare] may throw
 * [PermissionNeeded] to request BLUETOOTH_CONNECT lazily; without a headset it is a no-op.
 */
interface AudioSession {
    fun prepare()
    fun release()
}
