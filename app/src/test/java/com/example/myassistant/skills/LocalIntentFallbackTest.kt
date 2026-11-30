package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.FakeLlmEngine
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.nlu.ReminderClock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class LocalIntentFallbackTest {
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

        router.handle(stubContext, Utterance("Give me five minutes to stretch"))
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
        val question = router.handle(stubContext, Utterance("Nudge me to bring my charger at seven"))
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

    private class RecordingSkill(override val id: String, private val exact: String? = null) : Skill {
        val calls = mutableListOf<Match>()
        override fun match(utterance: Utterance): Match? = if (utterance.text == exact) Match(1f) else null
        override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
            calls += match
            return AssistantResponse("Handled.")
        }
    }
}
