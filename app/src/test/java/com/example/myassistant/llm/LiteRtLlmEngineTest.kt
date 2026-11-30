package com.example.myassistant.llm

import com.example.myassistant.core.LlmException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LiteRtLlmEngineTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun missing_model_is_reported_on_collection() = runBlocking {
        val file = folder.root.resolve("missing.litertlm")
        val engine = LiteRtLlmEngine(file, folder.root)
        val stream = engine.generateStream("Hello")

        assertFalse(engine.isLoaded)
        val failure = runCatching { stream.collect {} }.exceptionOrNull()
        assertTrue(failure is LlmException)
        assertTrue(failure?.message.orEmpty().contains(file.name))
        engine.unload()
    }

    @Test fun oversized_prompt_is_rejected_before_loading() = runBlocking {
        val engine = LiteRtLlmEngine(folder.root.resolve("missing.litertlm"), folder.root)

        val failure = runCatching { engine.generate("a".repeat(33_000)) }.exceptionOrNull()
        assertTrue(failure is LlmException)
        assertEquals("prompt too long", failure?.message)
        assertFalse(engine.isLoaded)
    }
}
