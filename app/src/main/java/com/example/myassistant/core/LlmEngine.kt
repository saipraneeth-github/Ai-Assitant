package com.example.myassistant.core

import kotlinx.coroutines.flow.Flow

class LlmException(message: String, cause: Throwable? = null) : Exception(message, cause)

interface LlmEngine {
    val isLoaded: Boolean

    suspend fun load()

    /** Cold flow of text deltas (new text only). Cancelling the collector stops generation. */
    fun generateStream(prompt: String, maxTokens: Int = 200): Flow<String>

    suspend fun generate(prompt: String, maxTokens: Int = 200): String =
        buildString { generateStream(prompt, maxTokens).collect { append(it) } }

    fun unload()
}
