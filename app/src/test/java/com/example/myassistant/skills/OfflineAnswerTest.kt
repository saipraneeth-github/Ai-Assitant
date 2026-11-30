package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.FakeLlmEngine
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.nlu.WebQueryParser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineAnswerTest {
    @Test
    fun arithmetic_bypasses_gemma_and_web_for_voice_and_text() = runTest {
        val model = FakeLlmEngine(listOf("NEED_WEB"))
        val local = OfflineAnswer(model) { _, _ -> error("Unexpected lookup") }
        val router = SkillRouter(listOf(CalculatorSkill(), WebMatch()), offlineAnswer = local::answer)
        for ((input, answer) in listOf(
            "What is 1+1?" to "2", "What is one plus one?" to "2", "calculate 2 + 3 × 4" to "14",
            "(2 + 3) * -4" to "-20", "compute 0.1 + 0.2" to "0.3",
        )) {
            assertEquals(input, "The answer is $answer.", router.handle(stubContext, Utterance(input)).spoken)
        }
        assertEquals("You can't divide by zero.", router.handle(stubContext, Utterance("calculate 1/0")).spoken)
        assertTrue(router.handle(stubContext, Utterance("calculate 1+")).spoken.contains("couldn't read"))
        assertFalse(model.isLoaded)
    }

    @Test
    fun broad_questions_get_an_offline_answer_before_any_lookup() = runTest {
        val model = FakeLlmEngine(listOf("Light scatters in the atmosphere."))
        val local = OfflineAnswer(model) { _, _ -> error("Unexpected lookup") }
        val router = SkillRouter(listOf(WebMatch()), offlineAnswer = local::answer)
        assertEquals("Light scatters in the atmosphere.", router.handle(stubContext, Utterance("What is Rayleigh scattering?")).spoken)
        assertTrue(model.isLoaded)
    }

    @Test
    fun time_sensitive_and_uncertain_questions_require_confirmation() = runTest {
        for ((input, usesModel) in listOf("What is the current exchange rate?" to false, "What is this obscure term?" to true)) {
            val model = FakeLlmEngine(listOf("NEED_WEB"))
            var lookups = 0
            val local = OfflineAnswer(model) { _, _ ->
                AssistantResponse("Search the web?", pending = Confirm(onYes = {
                    lookups++
                    AssistantResponse("Result")
                }))
            }
            val router = SkillRouter(listOf(WebMatch()), offlineAnswer = local::answer)
            val prompt = router.handle(stubContext, Utterance(input))
            assertEquals(usesModel, model.isLoaded)
            assertEquals(0, lookups)
            router.handle(stubContext, Utterance("yes"), checkNotNull(prompt.pending))
            assertEquals(1, lookups)
        }
    }

    private class WebMatch : Skill {
        override val id = "web"
        override fun match(utterance: Utterance): Match? =
            WebQueryParser.parse(utterance.text)?.let { Match(it.score, mapOf("query" to it.query)) }

        override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse =
            error("Unexpected network request")
    }
}
