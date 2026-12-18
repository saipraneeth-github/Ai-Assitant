package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.FakeLlmEngine
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.nlu.ReminderClock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalIntentFallbackTest {
    @Test fun handset_skill_field_alias_still_requires_an_allowed_parseable_command() = runTest {
        val list = RecordingSkill("list", exact = "what do i still need to buy")
        val tool = phoneSkillDelegation(listOf(list))
        val registry = LocalToolRegistry(tool)
        suspend fun prepare(output: String) = registry.prepare(output, stubContext, Utterance("Groceries?"), "groceries", setOf(tool.name))
        val observed = """{"intent":"phone_skill","phone_skill":"list","command":"what do I still need to buy"}"""
        org.junit.Assert.assertNotNull(prepare(observed))
        assertNull(prepare(observed.replace("\"list\"", "\"unknown\"")))
        assertNull(prepare(observed.replace("what do I still need to buy", "unsupported instruction")))
        assertNull(prepare(observed.replace("\"command\":", "\"skill\":\"list\",\"command\":")))
    }
    @Test fun an_indirect_request_can_ask_once_and_cancel_without_dispatch() = runTest {
        val target = RecordingSkill("list")
        val model = FakeLlmEngine(listOf("""{"intent":"clarify","question":"Which shopping item did you pick up?"}"""))
        val fallback = LocalIntentFallback(model, RecordingSkill("timer"), RecordingSkill("reminder"),
            additionalTools = listOf(phoneSkillDelegation(listOf(target))))
        val router = SkillRouter(emptyList(), localFallback = fallback::handle)
        val question = router.handle(stubContext, Utterance("Already got one of those"))
        assertEquals("Which shopping item did you pick up?", question.spoken)
        val result = router.handle(stubContext, Utterance("cancel"), checkNotNull(question.pending))
        assertNull(result.pending)
        assertEquals(0, target.calls.size)
    }
    @Test fun indirect_request_can_delegate_without_a_keyword_and_reviews_the_interpretation() = runTest {
        val target = RecordingSkill("list", exact = "check off milk on my shopping list")
        val model = FakeLlmEngine(listOf("""{"intent":"phone_skill","skill":"list","command":"check off milk on my shopping list"}"""))
        val fallback = LocalIntentFallback(model, RecordingSkill("timer"), RecordingSkill("reminder"),
            additionalTools = listOf(phoneSkillDelegation(listOf(target))))
        val router = SkillRouter(listOf(target), localFallback = fallback::handle)
        val preview = router.handle(stubContext, Utterance("The milk is already in my basket"))
        assertEquals(0, target.calls.size)
        router.handle(stubContext, Utterance("no"), checkNotNull(preview.pending))
        assertEquals(0, target.calls.size)
        val nextPreview = router.handle(stubContext, Utterance("I picked up the milk"))
        router.handle(stubContext, Utterance("yes"), checkNotNull(nextPreview.pending))
        assertEquals(1, target.calls.size)
    }
    @Test fun tool_schema_and_dispatch_agree_on_required_slots() = runTest {
        val tool = LocalTool(
            name = "example",
            description = "A synthetic tool.",
            slots = mapOf("text" to false, "time" to true),
            decode = { json: JSONObject -> json.getString("text") },
            handler = { _, _, _, text -> AssistantResponse(text) },
        )
        val registry = LocalToolRegistry(tool)
        val properties = tool.schema.getJSONObject("properties")
        assertEquals("example", properties.getJSONObject("intent").getString("const"))
        assertEquals("string", properties.getJSONObject("text").getString("type"))
        assertEquals("null", properties.getJSONObject("time").getJSONArray("type").getString(1))
        assertFalse(tool.schema.getBoolean("additionalProperties"))

        suspend fun dispatch(output: String) = registry.dispatch(output, stubContext, Utterance("test"), "test")
        assertEquals("test", dispatch("""{"intent":"example","text":"test","time":null}""")?.spoken)
        assertNull(dispatch("""{"intent":"example","text":"test"}"""))
        assertNull(dispatch("""{"intent":"example","text":null,"time":null}"""))
        assertNull(dispatch("""{"intent":"example","text":"test","time":null,"extra":"value"}"""))
    }

    @Test fun routes_a_valid_literal_timer_and_preserves_rule_precedence() = runTest {
        val model = FakeLlmEngine(listOf("""{"intent":"set_timer","duration":"five minutes"}"""))
        val timer = RecordingSkill("timer", exact = "set a timer for five minutes")
        val fallback = LocalIntentFallback(model, timer, RecordingSkill("reminder"))
        val router = SkillRouter(listOf(timer), localFallback = fallback::handle)
        router.handle(stubContext, Utterance("set a timer for five minutes"))
        assertFalse(model.isLoaded)

        router.handle(stubContext, Utterance("Could you give me five minutes to stretch?"))
        assertEquals("300", timer.calls.last().slots["seconds"])
    }

    @Test fun rejects_fabricated_truncated_and_malformed_actions() = runTest {
        val outputs = listOf(
            """{"intent":"set_timer","duration":"one hour"}""",
            """{"intent":"set_timer","duration":"five minutes"}""",
            """{"intent":"set_timer","duration":"five minutes","duration":"thirty seconds"}""",
            """{"intent":"set_timer","duration":300}""",
            """prelude {"intent":"set_timer","duration":"five minutes"}""",
            """{"intent":"call","name":"someone"}""",
        )
        val timer = RecordingSkill("timer")
        val reminder = RecordingSkill("reminder")
        for (output in outputs) {
            val fallback = LocalIntentFallback(FakeLlmEngine(listOf(output)), timer, reminder)
            assertNull(fallback.handle(stubContext, Utterance("Give me five minutes and thirty seconds")))
        }
        assertEquals(0, timer.calls.size + reminder.calls.size)
    }

    @Test fun an_ambiguous_reminder_uses_the_next_turn_to_resolve_its_time() = runTest {
        val now = Instant.parse("2026-11-30T00:00:00Z").toEpochMilli()
        val reminder = RecordingSkill("reminder")
        val model = FakeLlmEngine(listOf("""{"intent":"reminder","text":"bring my charger","time":"at seven"}"""))
        val fallback = LocalIntentFallback(model, RecordingSkill("timer"), reminder, nowMillis = { now })
        val router = SkillRouter(emptyList(), localFallback = fallback::handle)
        val question = router.handle(stubContext, Utterance("Would you nudge me to bring my charger at seven?"))
        assertEquals("A.M. or P.M.?", question.spoken)
        assertEquals(0, reminder.calls.size)

        router.handle(stubContext, Utterance("P. M."), question.pending)
        val slots = reminder.calls.single().slots
        assertEquals("bring my charger", slots["text"])
        assertEquals(19, Instant.ofEpochMilli(slots.getValue("triggerAt").toLong()).atZone(ZoneId.systemDefault()).hour)
    }

    @Test fun explicit_reminder_keeps_its_task_time_and_cancel_without_calling_the_model() = runTest {
        for (request in listOf("Nudge me to pack my bag at seven", "Could you remind me at 7 to pack my bag?")) {
            val model = QueuedLlm()
            val reminder = RecordingSkill("reminder")
            val fallback = LocalIntentFallback(model, RecordingSkill("timer"), reminder)
            val result = checkNotNull(fallback.handle(stubContext, Utterance(request)))
            assertEquals("A.M. or P.M.?", result.spoken)
            checkNotNull(result.pending).onReply(Utterance("cancel"))
            assertTrue(reminder.calls.isEmpty())
            assertTrue(model.prompts.isEmpty())
        }
    }

    @Test fun direct_reminder_clarifies_both_written_and_spoken_bare_hours() {
        for (time in listOf("7", "seven")) {
            val (text, clock) = checkNotNull(ReminderClock.ambiguousRequest("remind me to bring the charger at $time"))
            assertEquals("bring the charger", text)
            assertEquals(7, clock.hour)
        }
        assertNull(ReminderClock.ambiguousRequest("remind me to bring the charger at 7 pm"))
    }

    @Test fun clarify_preserves_question_context_and_delegates_readonly_reminder_status() = runTest {
        val statusSkill = RecordingSkill("reminder_status", exact = "show my reminders")
        val model = QueuedLlm(
            """{"intent":"clarify","question":"Would you like me to check your pending reminders?"}""",
            """{"intent":"phone_skill","skill":"reminder_status","command":"show my reminders"}""",
        )
        val fallback = LocalIntentFallback(
            model,
            RecordingSkill("timer"),
            RecordingSkill("reminder"),
            additionalTools = listOf(phoneSkillDelegation(listOf(statusSkill))),
        )
        val router = SkillRouter(listOf(statusSkill), localFallback = fallback::handle)
        val question = router.handle(stubContext, Utterance("Any pending items?"))
        assertEquals("Would you like me to check your pending reminders?", question.spoken)
        val result = router.handle(stubContext, Utterance("yes lets review it"), checkNotNull(question.pending))
        assertNull(result.pending)
        assertTrue(model.prompts.last().contains("Clarifying question asked: Would you like me to check your pending reminders?"))
        assertEquals(1, statusSkill.calls.size)
        assertEquals("Handled.", result.spoken)
    }

    @Test fun unrelated_tool_prompt_cannot_see_prior_request() = runTest {
        val model = QueuedLlm(
            """{"intent":"clarify","question":"Which item?"}""",
            """{"intent":"clarify","question":"Which timer?"}""",
        )
        val fallback = LocalIntentFallback(model, RecordingSkill("timer"), RecordingSkill("reminder"))
        val router = SkillRouter(emptyList(), localFallback = fallback::handle)
        val first = router.handle(stubContext, Utterance("Could you start a quick countdown for Cedar?"))
        router.handle(stubContext, Utterance("cancel"), checkNotNull(first.pending))
        router.handle(stubContext, Utterance("Could you start a quick countdown for Maple?"))
        assertEquals(2, model.prompts.size)
        assertTrue(model.prompts.last().contains("Maple"))
        assertFalse(model.prompts.last().contains("Cedar", ignoreCase = true))
    }

    @Test fun clarify_on_timer_and_follow_up_instead_revision_both_pass_verification() = runTest {
        val timer = RecordingSkill("timer", exact = "set a timer for ten minutes")
        var now = 1_000_000L
        val model = QueuedLlm(
            """{"intent":"clarify","question":"How many minutes should I set the timer for?"}""",
            """{"intent":"set_timer","duration":"ten minutes"}""",
            """{"intent":"set_timer","duration":"five minutes"}""",
        )
        val fallback = LocalIntentFallback(model, timer, RecordingSkill("reminder"), nowMillis = { now })
        val router = SkillRouter(emptyList(), localFallback = fallback::handle)

        val q = router.handle(stubContext, Utterance("Could you start a quick countdown?"))
        assertEquals("How many minutes should I set the timer for?", q.spoken)

        router.handle(stubContext, Utterance("ten minutes"), checkNotNull(q.pending))
        assertEquals("600", timer.calls.single().slots["seconds"])

        now += 5_000L
        router.handle(stubContext, Utterance("Make it five minutes instead"))
        assertEquals(2, timer.calls.size)
        assertEquals("300", timer.calls.last().slots["seconds"])
    }

    @Test fun pre_gate_skips_llm_for_informational_and_live_queries_without_tool_keywords() {
        assertTrue(LocalIntentFallback.shouldSkipToolClassification("can you brief me about today's news", hasKeywordMatch = false))
        assertTrue(LocalIntentFallback.shouldSkipToolClassification("explain photosynthesis", hasKeywordMatch = false))
        assertTrue(LocalIntentFallback.shouldSkipToolClassification("what if it freezes", hasKeywordMatch = false))
        assertTrue(LocalIntentFallback.shouldSkipToolClassification("would they dissolve if the water were warmer", hasKeywordMatch = false))
        assertTrue(LocalIntentFallback.shouldSkipToolClassification("would that still work tomorrow", hasKeywordMatch = false))
        assertTrue(LocalIntentFallback.shouldSkipToolClassification("could it happen twice", hasKeywordMatch = false))
        assertFalse(LocalIntentFallback.shouldSkipToolClassification("could it start a timer", hasKeywordMatch = true))
        assertFalse(LocalIntentFallback.shouldSkipToolClassification("would it show my calendar", hasKeywordMatch = false))
        assertFalse(LocalIntentFallback.shouldSkipToolClassification("would it send a reminder if the phone were locked", hasKeywordMatch = true))
        assertTrue(LocalIntentFallback.shouldSkipToolClassification("what would happen if it freezes", hasKeywordMatch = false))
        assertFalse(LocalIntentFallback.shouldSkipToolClassification("what if i need a timer", hasKeywordMatch = true))
        assertFalse(LocalIntentFallback.shouldSkipToolClassification("what if my phone is offline", hasKeywordMatch = false))
        assertTrue(LocalIntentFallback.shouldSkipToolClassification("yes go ahead", hasKeywordMatch = false))
        assertFalse(LocalIntentFallback.shouldSkipToolClassification("the milk is already in my basket", hasKeywordMatch = false))
        assertFalse(LocalIntentFallback.shouldSkipToolClassification("what is on my calendar today", hasKeywordMatch = false))
        assertFalse(LocalIntentFallback.shouldSkipToolClassification("give me five minutes to stretch", hasKeywordMatch = true))
    }

    @Test fun acoustic_follow_ups_and_telugu_explanations_skip_tool_model_without_losing_chat() = runTest {
        val model = QueuedLlm(*Array(10) { """{"intent":"none"}""" })
        val timer = RecordingSkill("timer")
        val reminder = RecordingSkill("reminder")
        val fallback = LocalIntentFallback(model, timer, reminder,
            additionalTools = listOf(phoneSkillDelegation(emptyList())))
        val answered = mutableListOf<String>()
        val router = SkillRouter(emptyList(), localFallback = fallback::handle,
            offlineAnswer = { _, u -> answered += u.raw; AssistantResponse("Chat answer") })
        val questions = listOf(
            "With that change if I were standing on a hill.",
            "That would still happen if the water were colder?",
            "బ్లూటూత్ ఎయిర్‌ఫోన్స్ లో శబ్దం ఆలస్యంగా ఎందుకు వస్తుంది",
            "ఆకాశం నీలంగా ఎందుకు కనిపిస్తుంది",
        )
        questions.forEach { assertEquals("Chat answer", router.handle(stubContext, Utterance(it)).spoken) }
        assertEquals(questions, answered)
        assertEquals(0, model.prompts.size)
        assertTrue(timer.calls.isEmpty() && reminder.calls.isEmpty())
    }

    @Test fun explanatory_fast_path_keeps_tool_and_indirect_command_controls() {
        val shouldSkip = LocalIntentFallback::shouldSkipToolClassification
        assertFalse(shouldSkip("with that said remind me if i am late", true))
        assertFalse(shouldSkip("that could send it if i were out of town", false))
        assertFalse(shouldSkip("ఎందుకు ఆలస్యం అవుతుందో చూసి పాట వెతకండి", false))
        assertFalse(shouldSkip("ఎందుకు ఆలస్యం అవుతుందో చూసి సెట్టింగ్స్ తెరవండి", false))
        assertFalse(shouldSkip("the milk is already in my basket", false))
    }

    @Test fun fallback_cannot_rewrite_music_or_unknown_speech_as_a_reminder_operation() = runTest {
        val skill = ReminderStatusSkill(TestReminderDao())
        val tool = phoneSkillDelegation(listOf(skill))
        val registry = LocalToolRegistry(tool)
        fun proposal(command: String) = JSONObject().put("intent", "phone_skill")
            .put("skill", "reminder_status").put("command", command)
        suspend fun prepare(request: String, command: String) =
            registry.prepare(proposal(command), stubContext, Utterance(request), request, setOf(tool.name))

        listOf(
            "Such first OneDrive",
            "Can you find the next song?",
            "Search for the song Reminder in OpenTune",
            "What's the weather tomorrow?",
        ).forEach { assertNull(it, prepare(it, "show my reminders")) }
        assertNull(skill.match(Utterance("What song is Reminder by The Weeknd?")))
        assertTrue(skill.match(Utterance("Show my reminders to play a song")) != null)
        assertNull(prepare("Any pending items?", "delete my reminder about milk"))
        assertNull(prepare("Remove the reminder about milk", "delete my reminder about rent"))
        assertTrue(prepare("Any pending items?", "show my reminders") != null)
        assertTrue(prepare("Can you show my reminders for tomorrow?", "show my reminders for tomorrow") != null)
    }

    private class QueuedLlm(vararg replies: String) : LlmEngine {
        private val queue = ArrayDeque(replies.toList())
        val prompts = mutableListOf<String>()
        override var isLoaded: Boolean = false
            private set
        override suspend fun load() { isLoaded = true }
        override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flow {
            load()
            prompts += prompt
            emit(queue.removeFirst())
        }
        override fun unload() { isLoaded = false }
    }

    private class RecordingSkill(override val id: String, private val exact: String? = null) : Skill {
        val calls = mutableListOf<Match>()
        override fun match(utterance: Utterance): Match? = if (utterance.text == exact) Match(1f) else null
        override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
            calls += match
            return AssistantResponse("Handled.")
        }
    }
}
