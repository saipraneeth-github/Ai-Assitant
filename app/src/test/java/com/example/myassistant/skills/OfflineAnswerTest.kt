package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.FakeLlmEngine
import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.nlu.WebQueryParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineAnswerTest {
    @Test
    fun conversational_followups_use_six_local_turns_and_reset_from_the_normal_router() = runTest {
        val prompts = mutableListOf<JSONObject>()
        val model = object : LlmEngine {
            override val isLoaded = true
            override suspend fun load() = Unit
            override fun unload() = Unit
            override fun generateStream(prompt: String, maxTokens: Int): Flow<String> {
                if (prompt.startsWith("Classify the direct user")) return flowOf("""{"intent":"none"}""")
                val payload = JSONObject(prompt.substringAfterLast('\n'))
                if (payload.getString("current") == "What is the current exchange rate?") return flowOf("NEED_WEB")
                prompts += payload
                return flowOf("Local answer ${prompts.size}.")
            }
        }
        val local = OfflineAnswer(model, lookup = { _, u ->
            assertEquals("What is the current exchange rate?", u.raw)
            AssistantResponse("Offer lookup.")
        })
        val timer = TimerSkill()
        val fallback = LocalIntentFallback(model, timer, timer, onContextCleared = local::clearContext)
        val router = SkillRouter(listOf(CalculatorSkill(), WebMatch()), fallback::handle, local::answer)
        suspend fun ask(text: String) = router.handle(stubContext, Utterance(text))

        ask("Explain photosynthesis.")
        ask("Give me an analogy.")
        val firstFollowup = prompts[1].getJSONArray("recent").getJSONObject(0)
        assertEquals("Explain photosynthesis.", firstFollowup.getString("user"))
        assertEquals("Local answer 1.", firstFollowup.getString("assistant"))
        ask("What is 1+1?")
        ask("What is the current exchange rate?")
        router.handle(stubContext, Utterance("External text", InputOrigin.EXTERNAL_CONTENT))
        ask("Make it shorter.")
        ask("Give another example.")
        ask("What about at night?")
        ask("Use a plant as an example.")
        ask("Explain what changes in winter.")
        ask("Summarize the explanation.")
        assertEquals(8, prompts.size)
        val context = prompts.last().getJSONArray("recent")
        assertEquals(6, context.length())
        assertEquals("Give me an analogy.", context.getJSONObject(0).getString("user"))
        assertEquals("Explain what changes in winter.", context.getJSONObject(5).getString("user"))

        assertEquals("Conversation context cleared.", ask("Clear conversation context").spoken)
        ask("Imagine a short story.")
        assertEquals(9, prompts.size)
        assertEquals(0, prompts.last().getJSONArray("recent").length())
    }

    @Test
    fun arithmetic_bypasses_gemma_and_web_for_voice_and_text() = runTest {
        val model = FakeLlmEngine(listOf("3600"))
        val local = OfflineAnswer(model, lookup = { _, _ -> error("Unexpected lookup") })
        val router = SkillRouter(
            listOf(CalculatorSkill(model), WebMatch()),
            localFallback = { _, _ -> error("Unexpected tool fallback") },
            offlineAnswer = local::answer,
        )
        for ((input, answer) in listOf(
            "What is 1+1?" to "2", "What is one plus one?" to "2", "calculate 2 + 3 × 4" to "14",
            "(2 + 3) * -4" to "-20", "compute 0.1 + 0.2" to "0.3",
            "24 × 15 × 16" to "5,760", "24 x 15 x 16" to "5,760", "24x15x16" to "5,760",
            "24*15*16" to "5,760", "multiply 24 into 15 into 16" to "5,760",
            "what is 24 times 15 times 16?" to "5,760",
            "calculate 24 multiplied by 15 multiplied by 16" to "5,760",
            "15% of 200" to "30", "15 percent of 200" to "30", "100 / 8" to "12.5",
            "multiply 5 by 3" to "15", "divide 100 by 4" to "25", "1,000,000 + 1" to "1,000,001",
            "2^3^2" to "512", "-2^2" to "-4", "(-2)^2" to "4", "2^-3" to "0.125",
            "100000000000000000000000000000000000000 + 1 - 100000000000000000000000000000000000000" to "1",
        )) {
            val reply = router.handle(stubContext, Utterance(input))
            assertEquals(input, answer, reply.display.substringAfter(" = "))
            assertTrue(input, reply.spoken.endsWith(" is $answer."))
            assertNull(reply.pending)
        }
        assertEquals("24 times 15 times 16 is 5,760.", router.handle(stubContext, Utterance("24x15x16")).spoken)
        assertEquals("You can't divide by zero.", router.handle(stubContext, Utterance("calculate 1/0")).spoken)
        for (input in listOf("calculate 1+", "1 2+3", "2^2147483647", "3 ^ 0.5", "2 + ".repeat(51) + "1")) {
            assertTrue(input, router.handle(stubContext, Utterance(input)).spoken.contains("couldn't read"))
        }
        assertEquals(0, model.loadCount)
    }

    @Test
    fun non_arithmetic_inputs_stay_out_of_calculator() {
        val calculator = CalculatorSkill()
        for (input in listOf(
            "555-1234", "12-05-2025", "2025-12-05", "241516", "set a timer for 5 minutes",
            "set volume to 50 percent", "how are you", "what are the opening times for five shops?",
        )) {
            assertNull(input, calculator.match(Utterance(input)))
        }
    }

    @Test
    fun word_problems_use_only_the_calculate_tool() = runTest {
        val request = Utterance("How many times does 5 go into 20?")
        for ((output, expected) in listOf(
            """{"intent":"calculate","expression":"20/5"}""" to "20/5 = 4",
            "3,600" to null,
            """{"intent":"calculate","expression":"3600"}""" to null,
            """{"intent":"calculate","expression":"20/5","extra":"ignored"}""" to null,
            """{"intent":"set_timer","duration":"5 seconds"}""" to null,
            """{"intent":"calculate","expression":"2a+2"}""" to null,
            """{"intent":"none"}""" to null,
        )) {
            val model = FakeLlmEngine(listOf(output))
            val router = SkillRouter(
                listOf(CalculatorSkill(model), WebMatch()),
                localFallback = { _, _ -> error("Unexpected tool fallback") },
                offlineAnswer = { _, _ -> error("Unexpected conversational fallback") },
            )
            val reply = router.handle(stubContext, request)
            if (expected == null) {
                assertTrue(output, reply.spoken.contains("couldn't read"))
            } else {
                assertEquals(expected, reply.display)
            }
            assertNull(reply.pending)
            assertEquals(1, model.loadCount)
        }
    }

    @Test
    fun broad_questions_get_an_offline_answer_before_any_lookup() = runTest {
        val model = FakeLlmEngine(listOf("Light scatters in the atmosphere."))
        val local = OfflineAnswer(model, lookup = { _, _ -> error("Unexpected lookup") })
        val router = SkillRouter(listOf(WebMatch()), offlineAnswer = local::answer)
        assertEquals("Light scatters in the atmosphere.", router.handle(stubContext, Utterance("What is Rayleigh scattering?")).spoken)
        assertTrue(model.isLoaded)
    }

    @Test
    fun time_sensitive_and_uncertain_questions_require_confirmation() = runTest {
        for ((input, usesModel) in listOf("What is the current exchange rate?" to false, "What is this obscure term?" to true)) {
            val model = FakeLlmEngine(listOf("NEED_WEB"))
            var lookups = 0
            val local = OfflineAnswer(model, lookup = { _, _ ->
                AssistantResponse("Search the web?", pending = Confirm(onYes = {
                    lookups++
                    AssistantResponse("Result")
                }))
            })
            val router = SkillRouter(listOf(WebMatch()), offlineAnswer = local::answer)
            val prompt = router.handle(stubContext, Utterance(input))
            assertEquals(usesModel, model.isLoaded)
            assertEquals(0, lookups)
            router.handle(stubContext, Utterance("yes"), checkNotNull(prompt.pending))
            assertEquals(1, lookups)
        }
    }

    @Test
    fun evergreen_questions_stay_local_without_offering_search() = runTest {
        val model = FakeLlmEngine(listOf("Here is a local explanation."))
        val answer = OfflineAnswer(model, lookup = { _, _ -> error("Unexpected lookup") })
        val prompts = listOf(
            "Why is the sky blue?", "How does gravity work?", "Explain photosynthesis.",
            "What is a black hole?", "Who wrote Hamlet?", "What year did Apollo 11 land?",
            "Who invented the telephone?", "What is the capital of France?", "What are the layers of Earth?",
            "How many sides does an octagon have?", "Explain plate tectonics.", "Why does ice float?",
            "Describe the water cycle.", "How do vaccines train the immune system?", "What is friction?",
            "Explain the Pythagorean theorem.", "What is prime factorization?", "How does sound travel?",
            "What is a democracy?", "Why are seasons different in the hemispheres?", "What causes tides?",
            "Who composed The Four Seasons?", "What is an exchange rate?", "What does market price mean?",
            "How do weather forecasts work?", "Why is a forecast less reliable after several days?",
            "What is the meaning of the word publication?", "What are stock exchanges?",
            "Write a haiku about today's weather.", "Write a story about the latest news.",
        )
        assertEquals(30, prompts.size)
        for (question in prompts) {
            val reply = answer.answer(stubContext, Utterance(question))
            assertNull(question, reply.pending)
            assertNull(question, reply.lookupSuggestion)
        }
    }

    @Test
    fun knowledge_policy_routes_live_and_medium_questions() {
        val live = listOf(
            "What happened today?", "What's the current exchange rate?", "What is Apple's share price?",
            "Who is the prime minister of Canada?", "Is the supermarket open now?", "Show live scores",
            "What is the flight status?", "What is today's weather?", "What are the latest results?",
            "What is the traffic right now?",
        )
        val medium = listOf("Bookshops near me", "Opening hours for the museum", "Ticket prices for the zoo")
        live.forEach { assertEquals(it, KnowledgeNeed.LIVE, KnowledgeNeed.detect(Utterance(it).text)) }
        medium.forEach { assertEquals(it, KnowledgeNeed.CHECK, KnowledgeNeed.detect(Utterance(it).text)) }
    }

    @Test
    fun suggestions_are_optional_and_spoken_answers_keep_full_text_on_screen() = runTest {
        val full = "First sentence. Second sentence. Third sentence. Fourth sentence."
        val model = FakeLlmEngine(listOf(full))
        val answer = OfflineAnswer(model, lookup = { _, _ -> error("Suggestion started a lookup") })
        val question = Utterance("What are the opening hours for the museum?")
        val reply = answer.answer(stubContext, question)
        assertEquals("the opening hours for the museum", reply.lookupSuggestion)
        assertNull(reply.pending)
        assertEquals(full, reply.display)
        assertEquals("First sentence. Second sentence. Third sentence.", reply.spoken)
        assertEquals(full, answer.answer(stubContext, Utterance("Explain the tides in detail")).spoken)

        val hedged = FakeLlmEngine(listOf("I'm not sure about this."))
        val off = OfflineAnswer(hedged, lookupsEnabled = { false }, lookup = { _, _ -> error("Unexpected lookup") })
        assertNull(off.answer(stubContext, question).lookupSuggestion)
        var fallbackCalls = 0
        val on = OfflineAnswer(hedged, lookup = { _, _ ->
            fallbackCalls++
            AssistantResponse("Web fallback answer.")
        })
        assertEquals("Web fallback answer.", on.answer(stubContext, Utterance("Tell me about why the bridge has that name")).spoken)
        assertEquals(1, fallbackCalls)
    }

    @Test
    fun strict_routing_order_runs_on_device_then_ai_then_web_only_on_ai_fallback() = runTest {
        val responses = ArrayDeque(
            listOf(
                "Photosynthesis converts sunlight into chemical energy.",
                "I can check your calendar, set reminders, or manage your shopping list right now. What task should I handle for you?",
            ),
        )
        var loads = 0
        val model = object : LlmEngine {
            override var isLoaded = false
            override suspend fun load() {
                if (!isLoaded) {
                    isLoaded = true
                    loads++
                }
            }
            override fun unload() { isLoaded = false }
            override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flowOf(responses.removeFirst())
        }
        var webCalls = 0
        val local = OfflineAnswer(model, lookup = { _, _ ->
            webCalls++
            AssistantResponse("Web search result.")
        })
        val router = SkillRouter(listOf(CalculatorSkill()), offlineAnswer = local::answer)

        // Stage 1: On-device match (never invokes AI or Web)
        val calcReply = router.handle(stubContext, Utterance("What is 2 + 2?"))
        assertTrue(calcReply.spoken.endsWith(" is 4."))
        assertEquals(0, loads)
        assertEquals(0, webCalls)

        // Stage 2: AI answers directly (never invokes Web)
        val aiReply = router.handle(stubContext, Utterance("Explain photosynthesis"))
        assertEquals("Photosynthesis converts sunlight into chemical energy.", aiReply.spoken)
        assertEquals(1, loads)
        assertEquals(0, webCalls)

        // Stage 3: AI outputs capability boilerplate -> falls back to Web
        val webReply = router.handle(stubContext, Utterance("What are the most purchased items in 2025?"))
        assertEquals("Web search result.", webReply.spoken)
        assertEquals(1, webCalls)
    }

    @Test
    fun conversational_yes_go_ahead_continues_dialogue_instead_of_no_action_error() = runTest {
        val model = FakeLlmEngine(listOf("Unused"))
        val lookupQueries = mutableListOf<String>()
        val localOnline = OfflineAnswer(
            model,
            lookupsEnabled = { true },
            lookup = { _, u ->
                lookupQueries += u.raw
                AssistantResponse("Live gold rate result.")
            },
        )
        localOnline.recordTurn("I need the 2 days price", "I can check for current gold rates in Hyderabad if you need that updated.")
        val onlineRouter = SkillRouter(
            skills = emptyList(),
            offlineAnswer = localOnline::answer,
            hasConversationContext = localOnline::hasContext,
        )
        val reply = onlineRouter.handle(stubContext, Utterance("Yes, go ahead"))
        assertEquals("Live gold rate result.", reply.spoken)
        assertEquals(1, lookupQueries.size)
        assertTrue(lookupQueries.single().contains("gold rates in Hyderabad", ignoreCase = true))
    }

    @Test
    fun polite_llm_refusal_escalates_to_web_with_contextual_followup_anchoring() = runTest {
        val model = FakeLlmEngine(listOf("I do not have access to real-time feeds right now."))
        val queries = mutableListOf<String>()
        val local = OfflineAnswer(
            model,
            lookupsEnabled = { true },
            lookup = { _, u ->
                queries += u.raw
                AssistantResponse("Anchored web answer.")
            },
        )
        local.recordTurn("Check today's gold price in Hyderabad", "Today's rate was shown.")
        val reply = local.answer(stubContext, Utterance("What about yesterday?"))
        assertEquals("Anchored web answer.", reply.spoken)
        assertEquals(1, queries.size)
        assertTrue(queries.single().contains("gold", ignoreCase = true))
        assertTrue(queries.single().contains("yesterday", ignoreCase = true))
    }

    private class WebMatch : Skill {
        override val id = "web"
        override fun match(utterance: Utterance): Match? =
            WebQueryParser.parse(utterance.text)?.let { Match(it.score, mapOf("query" to it.query)) }

        override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse =
            error("Unexpected network request")
    }
}
