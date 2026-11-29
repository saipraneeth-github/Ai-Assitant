package com.example.myassistant.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

class FakeLlmEngine(private val script: List<String>) : LlmEngine {
    private var loaded = false
    var loadCount = 0
        private set
    override val isLoaded: Boolean get() = loaded
    override suspend fun load() { if (!loaded) { loaded = true; loadCount++ } }
    override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flow {
        load()
        script.forEach { emit(it) }
    }
    override fun unload() { loaded = false }
}
