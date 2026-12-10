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
        assertTrue(LocalIntentFallback.shouldSkipToolClassification("yes go ahead", hasKeywordMatch = false))
        assertFalse(LocalIntentFallback.shouldSkipToolClassification("the milk is already in my basket", hasKeywordMatch = false))
        assertFalse(LocalIntentFallback.shouldSkipToolClassification("what is on my calendar today", hasKeywordMatch = false))
        assertFalse(LocalIntentFallback.shouldSkipToolClassification("give me five minutes to stretch", hasKeywordMatch = true))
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
