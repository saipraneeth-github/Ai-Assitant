package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroundedPhoneActionsTest {
    private val calls = mutableListOf<Pair<String, String>>()
    private val timer = fixture("timer", "set a timer for 5 minutes" to "300", "set a timer for 10 minutes" to "600")
    private val device = fixture("device", "turn on flashlight" to "on", "turn off flashlight" to "off")
    private val notes = fixture("note", "note Buy soap" to "Buy soap", "note Buy milk" to "Buy milk", "read my notes" to "read")
    private val notifications = fixture("notifications", "show notifications" to "show", "read notifications" to "read")
    private val registry = LocalToolRegistry(phoneSkillDelegation(listOf(timer, device, notes, notifications)))

    @Test fun unrelated_or_negated_requests_cannot_become_model_suggested_actions() = runTest {
        assertNull(dispatch("How long does rice take?", "timer", "set a timer for 5 minutes"))
        assertNull(dispatch("Don't turn on the flashlight", "device", "turn on flashlight"))
        assertNull(dispatch("How do I save a note?", "note", "note Buy soap"))
        assertNull(dispatch("What's a notification?", "notifications", "read notifications"))
        assertTrue(calls.isEmpty())
    }

    @Test fun a_real_request_does_not_let_the_model_change_the_action_or_its_details() = runTest {
        assertNull(dispatch("set a timer for 10 minutes", "timer", "set a timer for 5 minutes"))
        assertNull(dispatch("turn off flashlight", "device", "turn on flashlight"))
        assertNull(dispatch("note Buy milk", "note", "note Buy soap"))
        assertNull(dispatch("read my notes", "note", "note Buy soap"))
        assertNull(dispatch("show notifications", "notifications", "read notifications"))
        assertTrue(calls.isEmpty())
    }

    @Test fun exact_user_commands_still_work_but_external_content_cannot_drive_phone_skills() = runTest {
        assertNull(dispatch("turn on flashlight", "device", "turn on flashlight", InputOrigin.EXTERNAL_CONTENT))
        assertTrue(calls.isEmpty())
        assertNotNull(dispatch("set a timer for 5 minutes", "timer", "set a timer for 5 minutes"))
        assertNotNull(dispatch("turn on flashlight", "device", "turn on flashlight"))
        assertNotNull(dispatch("note Buy soap", "note", "note Buy soap"))
        assertNotNull(dispatch("show notifications", "notifications", "show notifications"))
        assertEquals(
            listOf(
                "timer" to "set a timer for 5 minutes", "device" to "turn on flashlight",
                "note" to "note Buy soap", "notifications" to "show notifications",
            ),
            calls,
        )
    }

    private suspend fun dispatch(
        raw: String, id: String, command: String, origin: InputOrigin = InputOrigin.DIRECT_USER,
    ): AssistantResponse? = registry.dispatch(
        JSONObject().put("intent", "phone_skill").put("skill", id).put("command", command).toString(),
        stubContext, Utterance(raw, origin), raw,
    )

    private fun fixture(name: String, vararg phrases: Pair<String, String>) = object : Skill {
        override val id = name
        override fun match(utterance: Utterance): Match? =
            phrases.firstOrNull { it.first.equals(utterance.raw, ignoreCase = true) }
                ?.let { Match(1f, mapOf("value" to it.second)) }

        override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
            calls += id to utterance.raw
            return AssistantResponse("Fixture ran.")
        }
    }
}
