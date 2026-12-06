package com.example.myassistant.llm

import com.example.myassistant.core.FakeLlmEngine
import com.example.myassistant.core.LlmEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalTranslatorTest {
    private fun translator(
        llm: LlmEngine = FakeLlmEngine(listOf("నమస్కారం")),
        installed: Boolean = true,
        timeoutMs: Long = 25_000,
    ) = LocalTranslator(llm, { installed }, timeoutMs)

    @Test fun prompt_states_direction_preservation_and_wraps_the_text() {
        val prompt = translator().prompt("My name is Ravi and it costs 500 rupees", InterpreterLanguage.ENGLISH, InterpreterLanguage.TELUGU)
        assertTrue(prompt.contains("Translate from English to Telugu"))
        assertTrue(prompt.contains("Preserve names, prices, dates, and negation"))
        assertTrue(prompt.contains("no commentary, no markdown"))
        assertTrue(prompt.contains("<text>"))
        assertTrue(prompt.contains("My name is Ravi and it costs 500 rupees"))
    }

    @Test fun translate_sanitizes_labels_fences_and_quotes() = runTest {
        val result = translator(FakeLlmEngine(listOf("```\nTranslation: \"నమస్కారం\"\n```")))
            .translate("Hello", InterpreterLanguage.ENGLISH, InterpreterLanguage.TELUGU)
        assertEquals(Translation.Ok("నమస్కారం"), result)
    }

    @Test fun odia_uses_its_android_locale_and_names_the_script_in_the_prompt() {
        val odia = InterpreterLanguage.ODIA
        assertEquals("or-IN", odia.tag)
        val prompt = translator().prompt("How much is the ticket?", InterpreterLanguage.ENGLISH, odia)
        assertTrue(prompt.contains("Translate from English to Odia (Oriya, ଓଡ଼ିଆ)"))
        assertTrue(prompt.contains("Odia script ONLY"))
        assertTrue(prompt.contains("Odia translation in its native script"))
    }

    @Test fun telugu_to_odia_retries_when_model_echoes_source_script() = runTest {
        var calls = 0
        val retryLlm = object : LlmEngine {
            override val isLoaded: Boolean = true
            override suspend fun load() = Unit
            override fun unload() = Unit
            override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flow {
                calls++
                emit(
                    if (calls == 1) "పూరీకి వెళ్ళే బస్సు ఏ సమయానికి వస్తుంది"
                    else "ପୁରୀକୁ ଯାଉଥିବା ବସ୍ କେତେବେଳେ ଆସିବ?",
                )
            }
        }
        val result = translator(retryLlm).translate(
            "పూరీకి వెళ్ళే బస్ ఏ టైంకి వస్తుంది",
            InterpreterLanguage.TELUGU,
            InterpreterLanguage.ODIA,
        )
        assertEquals(2, calls)
        assertEquals(Translation.Ok("ପୁରୀକୁ ଯାଉଥିବା ବସ୍ କେତେବେଳେ ଆସିବ?"), result)
    }

    @Test fun same_language_returns_the_source_unchanged() = runTest {
        val result = translator().translate("Hello", InterpreterLanguage.ENGLISH, InterpreterLanguage.ENGLISH)
        assertEquals(Translation.Ok("Hello"), result)
    }

    @Test fun blank_input_is_empty() = runTest {
        assertEquals(Translation.Empty, translator().translate("   ", InterpreterLanguage.TELUGU, InterpreterLanguage.ENGLISH))
    }

    @Test fun missing_model_never_calls_the_engine() = runTest {
        val llm = FakeLlmEngine(listOf("unused"))
        val result = translator(llm, installed = false).translate("Hello", InterpreterLanguage.ENGLISH, InterpreterLanguage.TELUGU)
        assertEquals(Translation.ModelMissing, result)
        assertEquals(0, llm.loadCount)
    }

    @Test fun stuck_engine_times_out() = runTest {
        val result = translator(DelayLlm(5_000), timeoutMs = 100)
            .translate("Hello", InterpreterLanguage.ENGLISH, InterpreterLanguage.TELUGU)
        assertEquals(Translation.Timeout, result)
    }

    @Test fun engine_failure_is_reported_not_thrown() = runTest {
        val result = translator(ThrowingLlm()).translate("Hello", InterpreterLanguage.ENGLISH, InterpreterLanguage.TELUGU)
        assertEquals(Translation.Failed, result)
    }

    @Test fun cancellation_propagates_and_stops_generation() = runTest {
        val llm = DelayLlm(60_000)
        val job = launch { translator(llm).translate("Hello", InterpreterLanguage.ENGLISH, InterpreterLanguage.TELUGU) }
        runCurrent()
        job.cancel()
        advanceUntilIdle()
        assertTrue(job.isCancelled)
        assertTrue(llm.started)
    }

    private class DelayLlm(private val delayMs: Long) : LlmEngine {
        var started = false
        override val isLoaded: Boolean = true
        override suspend fun load() = Unit
        override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flow {
            started = true
            delay(delayMs)
            emit("late")
        }
        override fun unload() = Unit
    }

    private class ThrowingLlm : LlmEngine {
        override val isLoaded: Boolean = false
        override suspend fun load() = Unit
        override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flow {
            throw IllegalStateException("engine broke")
        }
        override fun unload() = Unit
    }
}
