package com.example.myassistant.skills

import com.example.myassistant.core.FakeStt
import com.example.myassistant.core.FakeTts
import com.example.myassistant.core.Orchestrator
import com.example.myassistant.core.SttResult
import com.example.myassistant.nlu.DeviceParser
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import com.example.myassistant.core.AnswerOrigin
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
import com.example.myassistant.web.SearchCache
import com.example.myassistant.web.SearchResult
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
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
    @Test fun internal_current_label_is_not_spoken_or_shown() = runTest {
        val model = FakeLlmEngine(listOf("Current: It means moving the meeting earlier."))
        val local = OfflineAnswer(model, lookup = { _, _ -> error("Unexpected lookup") })
        val result = local.answer(stubContext, Utterance("What does prepone mean?"))
        assertEquals("It means moving the meeting earlier.", result.spoken)
        assertEquals(result.spoken, result.display)
    }
    @Test fun numbered_odi_requires_teams_and_never_guesses_from_model_history() = runTest {
        val sent = mutableListOf<String>()
        val model = FakeLlmEngine(listOf("Unrelated team"))
        val local = OfflineAnswer(model, lookup = { _, q -> sent += q.raw; AssistantResponse("Result") })
        suspend fun ask(raw: String): AssistantResponse {
            val q = Utterance(raw)
            local.beginTurn(q, false)
            return local.answer(stubContext, q)
        }
        local.recordTurn("Cricket", "India vs New Zealand")
        assertTrue(ask("Who won the second ODI?").spoken.contains("two teams"))
        assertTrue(ask("1 second audio versus 3 lanca").spoken.contains("both teams"))
        assertTrue(sent.isEmpty())
        ask("What is the score between India vs Sri Lanka?")
        assertEquals(1, sent.size)
        local.recordSubmittedWebQuery(sent.single())
        val award = ask("Who won the Man of the Match in second ODI?")
        assertTrue(award.display.contains("India vs Sri Lanka"))
        assertFalse(award.display.contains("New Zealand"))
        checkNotNull(award.pending).onReply(Utterance("yes"))
        assertTrue(sent.last().contains("Man of the Match"))
        local.recordSubmittedWebQuery("Who won India vs Sri Lanka second ODI on 16 December 2026")
        val dated = ask("Who was Player of the Match?")
        assertTrue(dated.display, dated.display.contains("second ODI"))
        assertTrue(dated.display, dated.display.contains("16 December 2026"))
        val correction = ask("I asked you about the India versus Sri Lanka series.")
        assertTrue(correction.display.contains("India vs Sri Lanka cricket series"))
        assertFalse(model.isLoaded)
    }

    @Test fun match_updates_use_the_web_and_only_a_submitted_match_can_anchor_a_score() = runTest {
        val model = FakeLlmEngine(listOf("Stale match fixture"))
        val query = "India vs srilanka match updates"
        val sent = mutableListOf<String>()
        val local = OfflineAnswer(model, lookup = { _, q -> sent += q.raw; AssistantResponse("Fixture result") })
        local.recordTurn("Explain cricket", "Private chat marker")
        local.beginTurn(Utterance(query), false)
        assertEquals("Fixture result", local.answer(stubContext, Utterance(query)).spoken)
        assertEquals(listOf(query), sent)
        local.recordSubmittedWebQuery(query)
        val follow = Utterance("What's the score now?")
        local.beginTurn(follow, false)
        val offer = local.answer(stubContext, follow)
        assertTrue(offer.display.contains(query))
        assertFalse(offer.display.contains("Private chat marker"))
        assertEquals(1, sent.size)
        checkNotNull(offer.pending).onReply(Utterance("yes"))
        assertEquals(2, sent.size)
        assertTrue(sent.last().startsWith(query))
        assertFalse(model.isLoaded)
    }

    @Test fun spoken_format_correction_reuses_only_a_submitted_fixture_after_approval() = runTest {
        val sent = mutableListOf<String>()
        val local = OfflineAnswer(FakeLlmEngine(listOf("Unused")), lookup = { _, q -> sent += q.raw; AssistantResponse("Web") })
        local.recordSubmittedWebQuery("India vs Sri Lanka T20 score")
        val turn = Utterance("I meant ODA")
        local.beginTurn(turn, false)
        val offer = local.answer(stubContext, turn)
        assertTrue(offer.display.contains("ODI"))
        assertFalse(offer.display.contains("T20"))
        assertTrue(sent.isEmpty())
        checkNotNull(offer.pending).onReply(Utterance("yes"))
        assertTrue(sent.single().contains("India vs Sri Lanka"))
    }

    @Test fun sports_requests_do_not_require_a_date_and_generic_comparisons_stay_local() {
        for (q in listOf("ODI updates", "ODI score", "India vs srilanka match updates", "India v/s Sri Lanka scorecard",
            "India versus Sri Lanka live", "score of India vs Sri Lanka", "IPL match status", "cricket updates")) {
            assertEquals(q, KnowledgeNeed.LIVE, KnowledgeNeed.detect(Utterance(q).text, hasHistory = true))
            assertTrue(LocalIntentFallback.shouldSkipToolClassification(Utterance(q).text, hasKeywordMatch = true))
        }
        for (q in listOf("Explain the rules of cricket", "Who won the 2011 cricket World Cup?",
            "Compare India vs Sri Lanka geography", "Write a poem about match updates")) {
            assertEquals(q, KnowledgeNeed.LOCAL, KnowledgeNeed.detect(Utterance(q).text, hasHistory = true))
        }
    }

    @Test fun fresh_public_questions_bypass_local_generation_even_after_a_chat_turn() = runTest {
        val model = FakeLlmEngine(listOf("Stale answer"))
        val sent = mutableListOf<String>()
        val local = OfflineAnswer(model, lookup = { _, q -> sent += q.raw; AssistantResponse("Web") })
        local.recordTurn("Note a private marker", "Sensitive fixture")
        val prompts = listOf("Show the latest Android security news", "What is the latest version of this app?",
            "What are the IPL standings this week?", "Who won the match yesterday?",
            "What is the latest on India's space program?", "Check the news", "Look up Android releases")
        for (text in prompts) {
            assertEquals(text, "Web", local.answer(stubContext, Utterance(text)).spoken)
        }
        assertEquals(prompts, sent)
        assertFalse(model.isLoaded)
    }

    @Test fun live_data_never_comes_from_a_stale_model_or_a_private_query() = runTest {
        val model = FakeLlmEngine(listOf("Stale answer"))
        val local = OfflineAnswer(model, lookup = { _, _ -> error("Private lookup") })
        for (u in listOf(Utterance("Latest news from my messages"), Utterance("Latest updates for account number 123456789"),
            Utterance("Latest cricket news", InputOrigin.EXTERNAL_CONTENT))) {
            assertTrue(local.answer(stubContext, u).spoken.contains("won't send"))
        }
        val off = OfflineAnswer(model, lookupsEnabled = { false }, lookup = { _, _ -> error("Disabled lookup") })
        assertTrue(off.answer(stubContext, Utterance("Show the latest cricket scores")).spoken.contains("turned off"))
        assertFalse(model.isLoaded)
    }
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun typed_and_spoken_trade_questions_require_one_current_confirmation() = runTest {
        val question = "Check the recent trade deal between India and the US"
        val reply = "Okay, go ahead."
        for (voice in listOf(false, true)) {
            val queries = mutableListOf<String>()
            val model = FakeLlmEngine(listOf("Unexpected local answer."))
            lateinit var local: OfflineAnswer
            val web = WebSkill(
                lookupsEnabled = { true }, isOnline = { true },
                providers = {
                    listOf(LookupProvider("Fixture") { query ->
                        queries += query
                        SearchResult("Verified fixture.", emptyList(), emptyList())
                    })
                },
                cache = SearchCache(), requireConfirmation = { false },
                onSearchSubmitted = { local.recordSubmittedWebQuery(it) },
            )
            local = OfflineAnswer(model, lookup = { ctx, q -> web.offerLookup(ctx, q) },
                confirmLookup = { ctx, q -> web.offerLookup(ctx, q, forceConfirmation = true) })
            val skills = listOf(CapabilitySkill({ error("No contacts") }, { false }, { false }), CalendarSkill())
            val fallback = LocalIntentFallback(model, TimerSkill(), TimerSkill(),
                additionalTools = listOf(phoneSkillDelegation(skills)))
            val router = SkillRouter(
                skills, localFallback = { ctx, q -> local.priceAnswerIfApplicable(ctx, q) ?: fallback.handle(ctx, q) },
                offlineAnswer = local::answer, semanticBridge = com.example.myassistant.nlu.SemanticIntentBridge(),
                hasConversationContext = local::hasContext, onDirectTurnStarted = local::beginTurn,
                onTurnCompleted = { user, result ->
                    if (result.origin != AnswerOrigin.GEMMA) local.recordTurn(user, result.display)
                },
            )
            val tts = FakeTts()
            val stt = FakeStt(ArrayDeque(listOf(SttResult.Text(question), SttResult.Text(reply))))
            val assistant = Orchestrator(stt, tts, router, stubContext, this)
            if (voice) {
                assistant.onTalk()
                advanceUntilIdle()
                assertTrue(tts.spoken.first().contains(question))
                assertEquals("Verified fixture.", tts.spoken.last())
            } else {
                assistant.onText(question)
                runCurrent()
                assertTrue(queries.isEmpty())
                assertTrue(assistant.approval.value != null)
                assistant.onText(reply)
                runCurrent()
            }
            assertEquals(listOf(question), queries)
            assertNull(assistant.approval.value)
            val stale = router.handle(stubContext, Utterance(reply))
            assertNull(stale.pending)
            assertTrue(stale.spoken.contains("no action"))
            assertEquals(listOf(question), queries)
            assertFalse(model.isLoaded)
        }
    }

    @Test fun unsupported_search_claims_do_not_stream_or_supply_queries() = runTest {
        val updates = mutableListOf<String>()
        val question = "Explain the bilateral agreement"
        val local = OfflineAnswer(FakeLlmEngine(listOf("I am sear", "ching for ", "fixture-secret.")),
            lookup = { _, _ -> error("No lookup before approval") }, onStreamUpdate = { updates += it })
        val offer = local.answer(stubContext, Utterance(question))
        assertTrue(offer.pending is Confirm)
        assertTrue(offer.display.contains(question))
        assertFalse(offer.display.contains("fixture-secret"))
        assertTrue(updates.none { "searching" in it || "fixture-secret" in it })
        val personal = local.answer(stubContext, Utterance("Explain my calendar"))
        assertNull(personal.pending)
        assertTrue(personal.spoken.contains("personal request"))
        val creative = local.answer(stubContext, Utterance("Write a story about a detective"))
        assertEquals("I am searching for fixture-secret.", creative.display)
        assertNull(creative.pending)
        val offline = OfflineAnswer(FakeLlmEngine(listOf("I'm searching the web.")),
            lookupsEnabled = { false }, lookup = { _, _ -> error("Disabled lookup") })
        for (q in listOf(question, "Tell me about the recent India US trade agreement")) {
            val answer = offline.answer(stubContext, Utterance(q))
            assertNull(answer.pending)
            assertTrue(answer.spoken.contains("turned off"))
        }
    }

    @Test fun embedded_control_tokens_never_reach_the_stream_or_final_answer() = runTest {
        val updates = mutableListOf<String>()
        val webQueries = mutableListOf<String>()
        val model = object : LlmEngine {
            override val isLoaded = true
            override suspend fun load() = Unit
            override fun unload() = Unit
            override fun generateStream(prompt: String, maxTokens: Int) =
                flowOf("I lack information. ", "**NE", "ED_", "WEB", "**.")
        }
        val local = OfflineAnswer(model, lookup = { _, q ->
            webQueries += q.raw
            AssistantResponse("Web approval required.")
        }, onStreamUpdate = { updates.add(it) })
        val question = "Tell me about this discovery"
        assertEquals("Web approval required.", local.answer(stubContext, Utterance(question)).display)
        assertEquals(listOf(question), webQueries)
        assertTrue(updates.all { it.isEmpty() || it == "I lack information." })
        val disabled = OfflineAnswer(FakeLlmEngine(listOf("No details. NEEDWEB.")),
            lookupsEnabled = { false }, lookup = { _, _ -> error("Disabled web access") })
        assertTrue(disabled.answer(stubContext, Utterance(question)).spoken.contains("turned off"))
    }

    @Test fun current_events_get_exact_disclosure_but_capitals_remain_local() = runTest {
        val model = FakeLlmEngine(listOf("New Delhi."))
        val question = "What happened in Siberia yesterday?"
        val local = OfflineAnswer(model, lookup = { _, _ -> error("Unexpected direct lookup") },
            confirmLookup = { _, q -> AssistantResponse("Confirm: " + q.raw) })
        assertEquals("Confirm: $question", local.answer(stubContext, Utterance(question)).display)
        assertFalse(model.isLoaded)
        assertEquals("New Delhi.", local.answer(stubContext, Utterance("What is the capital of India?")).display)
    }

    @Test fun prompt_field_echo_requests_clarification_locally() = runTest {
        val updates = mutableListOf<String>()
        val local = OfflineAnswer(
            FakeLlmEngine(listOf("current Hey, there is")),
            lookup = { _, _ -> error("No web lookup for a prompt echo") },
            onStreamUpdate = { updates.add(it) },
        )
        val response = local.answer(stubContext, Utterance("Hey, there is"))
        assertTrue(response.spoken.contains("rephrase"))
        assertTrue(updates.none { it == "current Hey, there is" })
    }


    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun two_fresh_mic_questions_use_local_conversation_without_reminders_or_device_dispatch() = runTest {
        val first = "Why does ice float?"
        val followup = "What if the water is salty?"
        val answers = listOf(
            "Ice floats because it is less dense than liquid water.",
            "Ice still floats in salty water, which is denser.",
        )
        val prompts = mutableListOf<String>()
        val model = object : LlmEngine {
            override val isLoaded = true
            override suspend fun load() = Unit
            override fun unload() = Unit
            override fun generateStream(prompt: String, maxTokens: Int): Flow<String> {
                prompts += prompt
                check(!prompt.startsWith("Classify the direct user")) { "Unexpected tool classification" }
                return flowOf(answers[prompts.lastIndex])
            }
        }
        var reminderReads = 0
        val local = OfflineAnswer(
            model, lookup = { _, _ -> error("Unexpected web request") },
            upcomingReminders = { reminderReads++; listOf("Private reminder fixture") },
        )
        local.recordTurn("Show my reminders", "Private reminder response fixture")
        val device = object : Skill {
            override val id = "device"
            override fun match(utterance: Utterance) = DeviceParser.parse(utterance.text)?.let { Match(1f) }
            override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse =
                error("Unexpected device dispatch")
        }
        val fallback = LocalIntentFallback(model, TimerSkill(), TimerSkill())
        val router = SkillRouter(
            listOf(device, CalculatorSkill(), WebMatch()), fallback::handle, local::answer,
            hasConversationContext = local::hasContext, onDirectTurnStarted = local::beginTurn,
        )
        val tts = FakeTts()
        val assistant = Orchestrator(
            FakeStt(ArrayDeque(listOf(SttResult.Text(first), SttResult.Text(followup)))),
            tts, router, stubContext, this,
        )

        assistant.onTalk()
        advanceUntilIdle()
        val firstCorrection = checkNotNull(assistant.transcriptCorrection.value)
        assertEquals(first, firstCorrection.text)
        assistant.onTalk()
        advanceUntilIdle()
        val correction = checkNotNull(assistant.transcriptCorrection.value)
        assertEquals(followup, correction.text)
        assertNull(assistant.beginTranscriptCorrection(firstCorrection.id))
        assertEquals(correction, assistant.beginTranscriptCorrection(correction.id))

        assertEquals(answers, tts.spoken)
        assertEquals(2, prompts.size)
        assertEquals(0, reminderReads)
        assertTrue(prompts.none { "Private reminder" in it })
        fun payload(prompt: String) = JSONObject(prompt.substringAfterLast('\n'))
        assertEquals(first, payload(prompts[0]).getString("current"))
        val previous = payload(prompts[1]).getJSONArray("recent").getJSONObject(0)
        assertEquals(first, previous.getString("user"))
        assertEquals(answers[0], previous.getString("assistant"))
        assertEquals(followup, payload(prompts[1]).getString("current"))
        assertTrue(prompts[1].lastIndexOf(followup) > prompts[1].lastIndexOf(answers[0]))
    }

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
        assertEquals("Conversation context cleared.", ask("New topic").spoken)
        assertFalse(local.hasContext())
        local.hydrateContext(listOf(
            "Explain Saturn" to "Gas giant",
            "New topic!" to "Conversation context cleared.",
        ))
        assertFalse(local.hasContext())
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
            "What happened in Siberia yesterday?", "What happened last night in Lisbon?",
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
    fun current_lookup_offer_requires_disclosure_and_can_be_claimed_once() = runTest {
        val model = FakeLlmEngine(listOf("The museum has weekday hours."))
        val lookupQueries = mutableListOf<String>()
        val local = OfflineAnswer(model, lookup = { _, u ->
            lookupQueries += u.raw
            AssistantResponse("Fixture lookup result.")
        })
        val router = SkillRouter(emptyList(), offlineAnswer = local::answer,
            hasConversationContext = local::hasContext,
            onDirectTurnStarted = local::beginTurn)
        val offer = router.handle(stubContext, Utterance("What are the opening hours for the museum?"))
        assertEquals("the opening hours for the museum", offer.lookupSuggestion)
        val approval = router.handle(stubContext, Utterance("Yes, go ahead"))
        assertTrue(approval.display.contains("the opening hours for the museum"))
        assertTrue(lookupQueries.isEmpty())
        assertEquals("Fixture lookup result.",
            router.handle(stubContext, Utterance("Yes"), checkNotNull(approval.pending)).spoken)
        router.handle(stubContext, Utterance("Yes, go ahead"))
        assertEquals(listOf("the opening hours for the museum"), lookupQueries)
    }

    @Test
    fun contextual_followup_reuses_only_a_submitted_query_with_exact_web_approval_in_auto_mode() = runTest {
        val model = FakeLlmEngine(listOf("I do not have access to real-time feeds right now."))
        val queries = mutableListOf<String>()
        lateinit var local: OfflineAnswer
        val web = WebSkill(
            lookupsEnabled = { true },
            isOnline = { true },
            providers = {
                listOf(LookupProvider("Fixture Search") { query ->
                    queries += query
                    SearchResult("Fixture web answer.", emptyList(), emptyList())
                })
            },
            cache = SearchCache(),
            requireConfirmation = { false },
            onSearchSubmitted = { query -> local.recordSubmittedWebQuery(query) },
        )
        local = OfflineAnswer(
            model,
            lookup = { ctx, question -> web.offerLookup(ctx, question) },
            confirmLookup = { ctx, question -> web.offerLookup(ctx, question, forceConfirmation = true) },
        )
        val router = SkillRouter(listOf(web), offlineAnswer = local::answer, onDirectTurnStarted = local::beginTurn)
        router.handle(stubContext, Utterance("Search for gold price in Hyderabad"))
        val followup = router.handle(stubContext, Utterance("What about yesterday?"))
        assertEquals("Fixture Search will receive this query:\ngold price in Hyderabad What about yesterday", followup.display)
        assertEquals(listOf("gold price in Hyderabad"), queries)
        router.handle(stubContext, Utterance("yes", InputOrigin.EXTERNAL_CONTENT), followup.pending)
        assertEquals(1, queries.size)
        assertEquals("Fixture web answer.",
            router.handle(stubContext, Utterance("yes"), checkNotNull(followup.pending)).spoken)
        assertEquals(listOf("gold price in Hyderabad", "gold price in Hyderabad What about yesterday"), queries)
        local.hydrateContext(listOf("Fixture private note" to "Fixture local result."))
        val restoredFollowup = router.handle(stubContext, Utterance("What about tomorrow?"))
        assertNull(restoredFollowup.pending)
        assertEquals("What about tomorrow", queries.last())
    }

    @Test
    fun model_generated_offers_and_saved_chat_do_not_authorize_a_lookup() = runTest {
        val queries = mutableListOf<String>()
        val local = OfflineAnswer(FakeLlmEngine(listOf("I can look up fixture-private-green-29.")),
            lookup = { _, u -> queries += u.raw; AssistantResponse("Fixture result.") })
        val router = SkillRouter(emptyList(), offlineAnswer = local::answer,
            hasConversationContext = local::hasContext, onDirectTurnStarted = local::beginTurn)
        local.hydrateContext(listOf("Local fixture" to "I can look up fixture-private-green-29."))
        assertNull(router.handle(stubContext, Utterance("yes")).pending)
        assertNull(router.handle(stubContext, Utterance("yes")).pending)
        assertTrue(queries.isEmpty())
    }

    @Test
    fun lookup_suggestions_expire_without_an_intervening_turn() = runTest {
        val clock = TestTimeSource()
        val local = OfflineAnswer(FakeLlmEngine(listOf("The museum has weekday hours.")),
            lookup = { _, _ -> error("Expired offer reached the web") }, clock = clock)
        val router = SkillRouter(emptyList(), offlineAnswer = local::answer,
            hasConversationContext = local::hasContext, onDirectTurnStarted = local::beginTurn)
        val offer = router.handle(stubContext, Utterance("What are the opening hours for the museum?"))
        assertTrue(offer.lookupSuggestion != null)
        clock += 46.seconds
        assertNull(router.handle(stubContext, Utterance("yes")).pending)
    }

    @Test
    fun unsupported_private_questions_stay_local_even_on_model_web_fallback() = runTest {
        val local = OfflineAnswer(FakeLlmEngine(listOf("NEED_WEB")),
            lookup = { _, _ -> error("Personal request reached the web") })
        val response = local.answer(stubContext, Utterance("What is the address in my contacts?"))
        assertTrue(response.spoken.contains("personal request"))
        assertNull(response.pending)
    }

    @Test
    fun private_local_turn_is_not_reused_in_a_web_query() = runTest {
        val queries = mutableListOf<String>()
        val local = OfflineAnswer(FakeLlmEngine(listOf("NEED_WEB")), lookup = { _, u ->
            queries += u.raw
            AssistantResponse("Fixture web result.")
        })
        val notes = object : Skill {
            override val id = "note"
            override fun match(utterance: Utterance) = Match(1f).takeIf { utterance.text.startsWith("note ") }
            override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match) =
                AssistantResponse("Fixture note saved.")
        }
        val router = SkillRouter(listOf(notes), offlineAnswer = local::answer,
            onTurnCompleted = { text, response -> local.recordTurn(text, response.display) },
            onDirectTurnStarted = local::beginTurn)
        router.handle(stubContext, Utterance("note fixture-local-green-29"))
        val current = "What is the gold price in London for the last 2 days?"
        router.handle(stubContext, Utterance(current))
        assertEquals(listOf(current), queries)
    }

    @Test
    fun an_unrelated_local_turn_expires_the_previous_lookup_offer() = runTest {
        val queries = mutableListOf<String>()
        val local = OfflineAnswer(FakeLlmEngine(listOf("The museum has weekday hours.")), lookup = { _, u ->
            queries += u.raw
            AssistantResponse("Fixture web result.")
        })
        val router = SkillRouter(listOf(CalculatorSkill()), offlineAnswer = local::answer,
            hasConversationContext = local::hasContext,
            onTurnCompleted = { text, response ->
                if (response.origin != AnswerOrigin.GEMMA) {
                    local.recordTurn(text, response.display)
                }
            }, onDirectTurnStarted = local::beginTurn)
        val offer = router.handle(stubContext, Utterance("What are the opening hours for the museum?"))
        assertTrue(offer.lookupSuggestion != null)
        router.handle(stubContext, Utterance("2 + 2"))
        router.handle(stubContext, Utterance("Yes, go ahead"))
        assertTrue(queries.isEmpty())
    }

    private class WebMatch : Skill {
        override val id = "web"
        override fun match(utterance: Utterance): Match? =
            WebQueryParser.parse(utterance.text)?.let { Match(it.score, mapOf("query" to it.query)) }

        override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse =
            error("Unexpected network request")
    }

    @Test fun unrelated_fallback_does_not_read_or_replay_reminders() = runTest {
        val prompts = mutableListOf<String>()
        val model = object : LlmEngine {
            override val isLoaded = true
            override suspend fun load() = Unit
            override fun unload() = Unit
            override fun generateStream(prompt: String, maxTokens: Int): Flow<String> {
                prompts += prompt
                return flowOf("Here is a local answer.")
            }
        }
        var reads = 0
        val local = OfflineAnswer(model, lookupsEnabled = { false },
            lookup = { _, _ -> error("Unexpected lookup") },
            upcomingReminders = { reads++; listOf("synthetic-reminder-record") })
        local.recordTurn("Show my reminders", "synthetic-reminder-history")
        local.answer(stubContext, Utterance("What is a sync folder?"))
        assertEquals(0, reads)
        assertFalse(prompts.single().contains("synthetic-reminder-record"))
        assertFalse(prompts.single().contains("synthetic-reminder-history"))
    }
}
