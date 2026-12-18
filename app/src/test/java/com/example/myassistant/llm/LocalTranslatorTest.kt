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
    @Test fun place_omission_retries_and_a_new_clause_does_not_inherit_the_destination() = runTest {
        val llm = ScriptedModel("ଆମେ ଯିବୁ।", "ଆମେ କଟକ ଯିବୁ।", "ନମସ୍କାର।")
        val result = translator(llm).translate("మేము కటక్ వెళ్తాము. నమస్కారం.", InterpreterLanguage.TELUGU, InterpreterLanguage.ODIA)
        assertEquals(Translation.Ok("ଆମେ କଟକ ଯିବୁ। ନମସ୍କାର।"), result)
        assertTrue("କଟକ" in llm.prompts.first())
        assertTrue("କଟକ" !in llm.prompts.last())
    }

    @Test fun multiple_telugu_sentences_retry_only_the_bad_part_and_keep_order() = runTest {
        val model = ScriptedModel("ଆମେ କାଲି ଆସିବୁ।", "టికెట్ ధర", "ଟିକେଟ ଦାମ ୨୫୦ ଟଙ୍କା।", "ବସ୍ କେବେ ଆସିବ?")
        val progress = mutableListOf<Pair<Int, Int>>()
        val result = translator(model).translate(
            "మేము రేపు వస్తాము. టికెట్ ధర 250 రూపాయలు. బస్సు ఎప్పుడు వస్తుంది?",
            InterpreterLanguage.TELUGU, InterpreterLanguage.ODIA,
        ) { i, n -> progress += i to n }
        assertEquals(Translation.Ok("ଆମେ କାଲି ଆସିବୁ। ଟିକେଟ ଦାମ ୨୫୦ ଟଙ୍କା। ବସ୍ କେବେ ଆସିବ?"), result)
        assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), progress)
        assertEquals(4, model.prompts.size)
    }

    @Test fun changed_amount_in_later_part_blocks_the_whole_result() = runTest {
        val model = ScriptedModel("ନମସ୍କାର।", "ଦାମ 25 ଟଙ୍କା।", "ଦାମ 20 ଟଙ୍କା।", "Price 25 rupees.")
        assertEquals(Translation.WrongLanguage, translator(model).translate(
            "నమస్కారం।ధర 250 రూపాయలు.", InterpreterLanguage.TELUGU, InterpreterLanguage.ODIA,
        ))
    }

    @Test fun local_bridge_requires_valid_numbers_in_both_steps() = runTest {
        val text = "టికెట్ ధర 250 రూపాయలు."
        for (amount in listOf("250", "500")) {
            val odia = "ଟିକେଟ ଦାମ $amount ଟଙ୍କା।"
            val model = ScriptedModel(text, text, "The ticket costs 250 rupees.", "Odia: $odia")
            val result = translator(model).translate(text, InterpreterLanguage.TELUGU, InterpreterLanguage.ODIA)
            assertEquals(if (amount == "250") Translation.Ok(odia) else Translation.WrongLanguage, result)
            assertEquals(4, model.calls)
        }
    }

    @Test fun unpunctuated_speech_preserves_all_words_and_numeric_literals() {
        val text = List(22) { "టికెట్ ధర 12.50 రూపాయలు తర్వాత 09:30 బస్సు 001/002" }.joinToString(" ")
        val parts = TranslationSegments.split(text)
        assertTrue(parts.size > 4 && parts.all { it.length in 1..160 })
        assertEquals(text, parts.joinToString(" "))
    }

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

    @Test fun wrong_script_or_echo_after_retry_is_not_a_translation() = runTest {
        for (answer in listOf("I am working", "Other English text", "English \u0B67", "\u0C39\u0C32\u0C4B")) {
            val result = translator(FakeLlmEngine(listOf(answer))).translate(
                "I am working", InterpreterLanguage.TELUGU, InterpreterLanguage.ODIA,
            )
            assertEquals(Translation.WrongLanguage, result)
        }
        val echo = translator(FakeLlmEngine(listOf("Namaskaram"))).translate(
            "Namaskaram", InterpreterLanguage.TELUGU, InterpreterLanguage.ENGLISH,
        )
        assertEquals(Translation.WrongLanguage, echo)
    }

    @Test fun unchanged_name_is_valid_between_latin_languages() = runTest {
        val result = translator(FakeLlmEngine(listOf("Paris"))).translate(
            "Paris", InterpreterLanguage.ENGLISH, InterpreterLanguage.FRENCH,
        )
        assertEquals(Translation.Ok("Paris"), result)
    }

    @Test fun wrong_script_correction_shares_the_original_generation_deadline() = runTest {
        val llm = DelayLlm(70)
        val result = translator(llm, timeoutMs = 100).translate(
            "Hello", InterpreterLanguage.ENGLISH, InterpreterLanguage.ODIA,
        )
        assertEquals(Translation.Timeout, result)
        assertEquals(100L, testScheduler.currentTime)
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

    @Test fun numeric_changes_or_punctuation_cannot_become_spoken_results() = runTest {
        for ((source, bad) in listOf(
            "250" to "450",
            "250" to "...",
            "250" to "୨୫୦୦",
            "250" to "୨୫୦ ୨୫୦",
            "250" to "ଦୁଇ ଶହ",
            "ధర 250" to "ମୂଲ୍ୟ",
            "ధర 250" to "250",
            "ధర 250" to "ମୂଲ୍ୟ 450",
            "ధర" to "ମୂଲ୍ୟ 250",
            "-2.50" to "2.50",
            "2.50" to "250",
            "5%" to "5",
            "10 20" to "20 10",
            "003" to "3",
            "..." to "...",
        )) {
            val model = ScriptedModel(bad, bad)
            val result = translator(model).translate(source, InterpreterLanguage.TELUGU, InterpreterLanguage.ODIA)
            assertEquals(Translation.WrongLanguage, result)
            assertEquals(2, model.calls)
        }
    }

    @Test fun localized_numerals_and_embedded_names_are_valid() = runTest {
        for ((source, answer) in listOf(
            "250" to "250",
            "౨౫౦" to "୨୫୦",
            "−2.50" to "-୨.୫୦",
            "Ravi ధర 250" to "Ravi ମୂଲ୍ୟ ୨୫୦",
        )) {
            val model = ScriptedModel(answer)
            val result = translator(model).translate(source, InterpreterLanguage.TELUGU, InterpreterLanguage.ODIA)
            assertEquals(Translation.Ok(answer), result)
            assertEquals(1, model.calls)
        }
    }

    @Test fun correction_must_itself_pass_the_full_gate() = runTest {
        val model = ScriptedModel("ମୂଲ୍ୟ 450", "ମୂଲ୍ୟ 250")
        val result = translator(model).translate("ధర 250", InterpreterLanguage.TELUGU, InterpreterLanguage.ODIA)
        assertEquals(Translation.Ok("ମୂଲ୍ୟ 250"), result)
        assertEquals(2, model.calls)
        val bad = ScriptedModel("ମୂଲ୍ୟ 450", "ନ हिन्दी 250")
        assertEquals(Translation.WrongLanguage, translator(bad).translate(
            "ధర 250", InterpreterLanguage.TELUGU, InterpreterLanguage.ODIA,
        ))
        assertEquals(2, bad.calls)
    }

    @Test fun unrelated_script_cannot_hide_behind_a_target_letter() = runTest {
        for (answer in listOf("ନ हिन्दी", "ନ বাংলা", "ନ 中文", "ନ Русский")) {
            val result = translator(FakeLlmEngine(listOf(answer))).translate(
                "hello", InterpreterLanguage.TELUGU, InterpreterLanguage.ODIA,
            )
            assertEquals(Translation.WrongLanguage, result)
        }
        val result = translator(FakeLlmEngine(listOf("Hello नमस्ते"))).translate(
            "Hola", InterpreterLanguage.SPANISH, InterpreterLanguage.ENGLISH,
        )
        assertEquals(Translation.WrongLanguage, result)
    }

    @Test fun latin_sentence_echo_retries_even_if_punctuation_or_case_changed() = runTest {
        val source = "Where is the railway station?"
        val answer = "¿Dónde está la estación?"
        val model = ScriptedModel(source, answer)
        assertEquals(Translation.Ok(answer), translator(model).translate(
            source, InterpreterLanguage.ENGLISH, InterpreterLanguage.SPANISH,
        ))
        assertEquals(2, model.calls)
        val echo = ScriptedModel(source, "WHERE   is the railway station.")
        assertEquals(Translation.WrongLanguage, translator(echo).translate(
            source, InterpreterLanguage.ENGLISH, InterpreterLanguage.SPANISH,
        ))
        assertEquals(2, echo.calls)
        assertEquals(Translation.Ok("New Delhi"), translator(ScriptedModel("New Delhi")).translate(
            "New Delhi", InterpreterLanguage.ENGLISH, InterpreterLanguage.FRENCH,
        ))
    }

    @Test fun prompt_requests_complete_meaning_without_encoding_fixture_translations() {
        val prompt = translator().prompt("Test", InterpreterLanguage.ENGLISH, InterpreterLanguage.ODIA)
        assertTrue(prompt.contains("what each quantity counts"))
        assertTrue(prompt.contains("relationships, directions"))
        assertTrue(prompt.contains("whether each action is denied"))
    }

    @Test fun odia_replays_phone_model_omission_and_successful_compact_replies() = runTest {
        val from = InterpreterLanguage.ODIA
        val to = InterpreterLanguage.ENGLISH
        val fare = "ପୁରୀ ଯିବାକୁ ଟିକେଟ୍ ଦାମ ୨୫୦ ଟଙ୍କା।"
        val observedOmission = "It costs 250 rupees to go to Puri."
        val observedCorrected = "For going to Puri, the ticket price is 250 rupees."
        val retry = ScriptedModel(observedOmission, observedCorrected)
        assertEquals(Translation.Ok(observedCorrected), translator(retry).translate(fare, from, to))
        assertEquals(2, retry.calls)
        assertTrue(retry.prompts.first().contains("ticket, Puri, 250 rupees"))
        assertTrue(retry.prompts.first().endsWith("English:"))

        val simulated = listOf(
            Triple(fare, observedCorrected, "ticket, Puri, 250 rupees"),
            Triple("ମୋତେ ଦୁଇଟି ଟିକେଟ୍ ଦରକାର।", "I need two tickets.", "need, two tickets"),
            Triple("ମୁଁ ବାମକୁ ଯିବି ନାହିଁ।", "I will not go left.", "will not, go left"),
        )
        for ((source, rawAnswer, terms) in simulated) {
            val model = ScriptedModel(rawAnswer)
            assertEquals(Translation.Ok(rawAnswer), translator(model).translate(source, from, to))
            assertEquals(1, model.calls)
            assertTrue(model.prompts.single().contains(terms))
        }
    }

    @Test fun odia_compact_route_still_rejects_wrong_meaning_after_the_retry() = runTest {
        val cases = listOf(
            "ପୁରୀ ଯିବାକୁ ଟିକେଟ୍ ଦାମ ୨୫୦ ଟଙ୍କା।" to "A ticket to Puri costs 450 rupees.",
            "ମୋତେ ଦୁଇଟି ଟିକେଟ୍ ଦରକାର।" to "I need three tickets.",
            "ମୁଁ ବାମକୁ ଯିବି ନାହିଁ।" to "I will go left.",
        )
        for ((source, wrong) in cases) {
            val model = ScriptedModel(wrong, wrong)
            assertEquals(Translation.WrongLanguage, translator(model).translate(
                source, InterpreterLanguage.ODIA, InterpreterLanguage.ENGLISH,
            ))
            assertEquals(2, model.calls)
        }
    }
    private class ScriptedModel(vararg val answers: String) : LlmEngine {
        val prompts = mutableListOf<String>()
        var calls = 0
        override val isLoaded = true
        override suspend fun load() = Unit
        override fun unload() = Unit
        override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flow {
            prompts += prompt
            emit(answers[calls++])
        }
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
