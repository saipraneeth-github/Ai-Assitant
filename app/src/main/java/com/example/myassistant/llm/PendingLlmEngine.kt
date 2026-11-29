package com.example.myassistant.llm

import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.LlmException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Placeholder used until T-052 wires the real runtime engine. It lets ModelManager, the debug
 * "model installed" screen, and onTrimMemory work today; any actual generation fails cleanly with a
 * clear message instead of crashing. T-052 replaces the factory that produces this.
 */
class PendingLlmEngine : LlmEngine {
    override val isLoaded: Boolean = false

    override suspend fun load() {
        throw LlmException("The on-device LLM runtime is not wired yet (T-052).")
    }

    override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flow {
        throw LlmException("The on-device LLM runtime is not wired yet (T-052).")
    }

    override fun unload() {
        // Nothing loaded; safe no-op.
    }
}
