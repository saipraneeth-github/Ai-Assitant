package com.example.myassistant.llm

import kotlinx.coroutines.flow.Flow

/**
 * On-device LLM runtime contract (owner-approved shape; see ARCHITECTURE §4). T-052 provides the
 * concrete implementation for the runtime picked in D10 (LiteRT-LM).
 *
 * Rules for implementations:
 *  - Never log prompts or outputs (no PII). See the kit's logging rule.
 *  - [load] is suspending and may take seconds; call it off the main thread.
 *  - [unload] must be safe to call even when not loaded, and must release the model's memory.
 */
interface LlmEngine {
    /** True after a successful [load] and before [unload]. */
    val isLoaded: Boolean

    /** Loads the model into memory. Idempotent; a no-op when already loaded. */
    suspend fun load()

    /** Generates a full completion for [prompt]. Suspends until generation finishes. */
    suspend fun generate(prompt: String, maxTokens: Int = 200): String

    /** Emits tokens as they arrive. Cold flow: collecting it runs the generation. */
    fun generateStream(prompt: String, maxTokens: Int = 200): Flow<String>

    /** Releases the model and its memory. Safe to call when not loaded. */
    fun unload()
}
