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
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureSkillTest {
    private val fixedNow = Instant.parse("2026-11-28T10:00:00Z").toEpochMilli()
    private val bike = "The bike service is Friday at ten. Remind me Thursday evening to check the warranty"

    private fun skill(
        notes: Skill = RecordingSkill("note"),
        reminders: Skill = RecordingSkill("reminder", "Okay, I'll remind you."),
        llm: FakeLlmEngine = FakeLlmEngine(emptyList()),
        modelAvailable: Boolean = false,
    ) = CaptureSkill(llm, notes, reminders, { modelAvailable }, { fixedNow })

    private fun expectedThursdayEvening(): Long {
        val zone = ZoneId.systemDefault()
        val now = Instant.ofEpochMilli(fixedNow).atZone(zone)
        return now.toLocalDate().with(TemporalAdjusters.nextOrSame(DayOfWeek.THURSDAY))
            .atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
    }

    @Test fun bike_example_previews_then_confirmation_writes_note_and_reminder() = runTest {
        val notes = RecordingSkill("note")
        val reminders = RecordingSkill("reminder")
        val capture = skill(notes, reminders)
        val utterance = Utterance(bike)
        assertNotNull(capture.match(utterance))
        val preview = capture.run(stubContext, utterance, capture.match(utterance)!!)
        assertTrue(preview.spoken.contains("Save a note"))
        assertTrue(preview.keyPoints.any { it.contains("the bike service is friday at ten") })
        assertTrue(preview.keyPoints.any { it.contains("check the warranty") })
        assertNotNull(preview.pending)
        assertTrue(notes.calls.isEmpty())
        assertTrue(reminders.calls.isEmpty())
        val done = preview.pending!!.onReply(Utterance("yes"))
        assertEquals("Note: Saved. Reminder: Saved.", done.spoken)
        assertEquals("the bike service is friday at ten", notes.calls.single().slots["text"])
        assertEquals("check the warranty", reminders.calls.single().slots["text"])
        assertEquals(expectedThursdayEvening().toString(), reminders.calls.single().slots["triggerAt"])
    }

    @Test fun reminder_failure_preserves_the_saved_note_without_claiming_both_succeeded() = runTest {
        val notes = RecordingSkill("note")
        val reminders = RecordingSkill("reminder", "I couldn't schedule that reminder. Try again.")
        val result = confirmCapture(skill(notes, reminders))

        assertEquals(1, notes.calls.size)
        assertEquals(1, reminders.calls.size)
        assertTrue(result.spoken.contains("Note: Saved."))
        assertTrue(result.spoken.contains("Reminder: I couldn't schedule that reminder."))
        assertFalse(result.display.contains("Captured"))
        assertNull(result.pending)
    }

    @Test fun a_disabled_note_is_not_reported_as_saved_when_the_reminder_succeeds() = runTest {
        val result = confirmCapture(skill(notes = RecordingSkill("note", "That tool is turned off in Settings.")))

        assertTrue(result.spoken.contains("Note: That tool is turned off in Settings."))
        assertTrue(result.spoken.contains("Reminder: Okay, I'll remind you."))
        assertFalse(result.spoken.contains("Saved the note"))
    }

    @Test fun an_exception_from_the_reminder_does_not_hide_the_saved_note() = runTest {
        val notes = RecordingSkill("note")
        val result = confirmCapture(skill(notes, respondingSkill("reminder") { error("scheduler unavailable") }))

        assertEquals(1, notes.calls.size)
        assertTrue(result.spoken.contains("Note: Saved."))
        assertTrue(result.spoken.contains("Reminder: I couldn't confirm that the reminder was set."))
        assertFalse(result.spoken.contains("scheduler unavailable"))
    }

    @Test fun an_exception_from_the_note_stops_before_setting_the_reminder() = runTest {
        val reminders = RecordingSkill("reminder")
        val result = confirmCapture(skill(respondingSkill("note") { error("database unavailable") }, reminders))

        assertTrue(reminders.calls.isEmpty())
        assertTrue(result.spoken.contains("I couldn't confirm that the note was saved."))
        assertTrue(result.spoken.contains("I didn't try to set the reminder."))
        assertFalse(result.spoken.contains("database unavailable"))
    }

    @Test fun reminder_permission_retries_only_that_step_and_keeps_note_status() = runTest {
        val notes = RecordingSkill("note")
        var permissionRetries = 0
        val reminders = respondingSkill("reminder") {
            AssistantResponse(
                "Allow notifications.",
                needsPermission = "test.permission.NOTIFICATIONS",
                afterPermissionGranted = {
                    permissionRetries++
                    AssistantResponse("I couldn't schedule that reminder. Try again.")
                },
            )
        }
        val waiting = confirmCapture(skill(notes, reminders))

        assertEquals("test.permission.NOTIFICATIONS", waiting.needsPermission)
        assertEquals(0, permissionRetries)
        assertTrue(waiting.spoken.contains("Note: Saved."))
        val final = waiting.afterPermissionGranted!!.invoke()
        assertEquals(1, notes.calls.size)
        assertEquals(1, permissionRetries)
        assertTrue(final.spoken.contains("Note: Saved."))
        assertTrue(final.spoken.contains("Reminder: I couldn't schedule that reminder."))
        assertNull(final.needsPermission)
    }

    @Test fun note_approval_releases_the_reminder_only_after_the_note_is_confirmed() = runTest {
        val reminders = RecordingSkill("reminder", "Reminder set.")
        var noteWrites = 0
        val notes = respondingSkill("note") {
            AssistantResponse("Allow notes for this request?", pending = Confirm(onYes = {
                noteWrites++
                AssistantResponse("Saved.")
            }))
        }
        val capture = skill(notes, reminders)
        val waiting = confirmCapture(capture)
        assertEquals(0, noteWrites)
        assertTrue(reminders.calls.isEmpty())
        assertNotNull(waiting.pending)

        val afterNo = waiting.pending!!.onReply(Utterance("no"))
        assertTrue(afterNo.spoken.contains("I didn't try to set the reminder."))
        assertTrue(reminders.calls.isEmpty())

        val confirmed = confirmCapture(capture).pending!!.onReply(Utterance("yes"))
        assertEquals(1, noteWrites)
        assertEquals(1, reminders.calls.size)
        assertTrue(confirmed.spoken.contains("Note: Saved."))
        assertTrue(confirmed.spoken.contains("Reminder: Reminder set."))
    }

    @Test fun reminder_clarification_then_cancel_preserves_note_status() = runTest {
        val notes = RecordingSkill("note")
        val reminders = respondingSkill("reminder") {
            AssistantResponse("When should I remind you?", pending = Confirm(onYes = {
                AssistantResponse("Reminder set.")
            }))
        }
        val waiting = confirmCapture(skill(notes, reminders))

        assertTrue(waiting.spoken.contains("Reminder: When should I remind you?"))
        val result = waiting.pending!!.onReply(Utterance("cancel"))
        assertEquals(1, notes.calls.size)
        assertTrue(result.spoken.contains("Note: Saved."))
        assertTrue(result.spoken.contains("Reminder:"))
        assertFalse(result.spoken.contains("Reminder set."))
        assertNull(result.pending)
    }

    @Test fun cancelling_the_coroutine_is_not_reported_as_a_failed_write() = runTest {
        val reminders = respondingSkill("reminder") { throw CancellationException("stop") }
        try {
            confirmCapture(skill(reminders = reminders))
            throw AssertionError("Expected capture to propagate cancellation")
        } catch (e: CancellationException) {
            assertEquals("stop", e.message)
        }
    }

    private suspend fun confirmCapture(capture: CaptureSkill): AssistantResponse {
        val utterance = Utterance(bike)
        return capture.run(stubContext, utterance, capture.match(utterance)!!).pending!!.onReply(Utterance("yes"))
    }

    private fun respondingSkill(skillId: String, response: suspend () -> AssistantResponse): Skill = object : Skill {
        override val id = skillId
        override fun match(utterance: Utterance): Match? = null
        override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse = response()
    }

    @Test fun cancelling_the_preview_writes_nothing() = runTest {
        val notes = RecordingSkill("note")
        val reminders = RecordingSkill("reminder")
        val capture = skill(notes, reminders)
        val preview = capture.run(stubContext, Utterance(bike), com.example.myassistant.core.Match(1f))
        preview.pending!!.onReply(Utterance("no"))
        assertTrue(notes.calls.isEmpty())
        assertTrue(reminders.calls.isEmpty())
    }

    @Test fun ambiguous_clock_asks_exactly_one_question_then_cancels_on_unclear_reply() = runTest {
        val capture = skill()
        val utterance = Utterance("The meeting is at ten. Remind me at nine to prepare")
        val question = capture.run(stubContext, utterance, capture.match(utterance)!!)
        assertEquals("A.M. or P.M.?", question.spoken)
        assertNotNull(question.pending)
        val unclear = question.pending!!.onReply(Utterance("banana"))
        assertNull(unclear.pending)
        assertTrue(unclear.spoken.contains("cancelled"))
    }

    @Test fun ambiguous_clock_pm_answer_resolves_to_21_and_previews() = runTest {
        val reminders = RecordingSkill("reminder")
        val capture = skill(reminders = reminders)
        val utterance = Utterance("The meeting is at ten. Remind me at nine to prepare")
        val question = capture.run(stubContext, utterance, capture.match(utterance)!!)
        val preview = question.pending!!.onReply(Utterance("pm"))
        assertTrue(preview.spoken.contains("Save a note"))
        preview.pending!!.onReply(Utterance("yes"))
        val triggerAt = reminders.calls.single().slots.getValue("triggerAt").toLong()
        val hour = Instant.ofEpochMilli(triggerAt).atZone(ZoneId.systemDefault()).hour
        assertEquals(21, hour)
    }

    @Test fun weekday_trailing_form_is_parsed() = runTest {
        val reminders = RecordingSkill("reminder")
        val capture = skill(reminders = reminders)
        val utterance = Utterance("The warranty expires soon. Remind me to check the warranty thursday evening")
        val preview = capture.run(stubContext, utterance, capture.match(utterance)!!)
        preview.pending!!.onReply(Utterance("yes"))
        assertEquals(expectedThursdayEvening().toString(), reminders.calls.single().slots["triggerAt"])
    }

    @Test fun model_refinement_is_accepted_only_when_verbatim() = runTest {
        val json = """{"note":"the bike service is friday at ten","reminder_text":"check the warranty","reminder_time":"thursday evening"}"""
        val llm = FakeLlmEngine(listOf(json))
        val capture = skill(llm = llm, modelAvailable = true)
        val preview = capture.run(stubContext, Utterance(bike), com.example.myassistant.core.Match(1f))
        assertTrue(llm.loadCount >= 1)
        assertTrue(preview.keyPoints.any { it.contains("the bike service is friday at ten") })
        assertTrue(preview.keyPoints.any { it.contains("check the warranty") })
    }

    @Test fun hallucinated_model_json_falls_back_to_the_deterministic_split() = runTest {
        val json = """{"note":"buy a new car","reminder_text":"check the warranty","reminder_time":"thursday evening"}"""
        val capture = skill(llm = FakeLlmEngine(listOf(json)), modelAvailable = true)
        val preview = capture.run(stubContext, Utterance(bike), com.example.myassistant.core.Match(1f))
        assertTrue(preview.keyPoints.any { it.contains("the bike service is friday at ten") })
        assertFalse(preview.keyPoints.any { it.contains("buy a new car") })
    }

    @Test fun invalid_model_json_falls_back() = runTest {
        val capture = skill(llm = FakeLlmEngine(listOf("sorry, no json here")), modelAvailable = true)
        val preview = capture.run(stubContext, Utterance(bike), com.example.myassistant.core.Match(1f))
        assertTrue(preview.spoken.contains("Save a note"))
    }

    @Test fun looksLikeCapture_guards() {
        assertTrue(looksLikeCapture(Utterance(bike).text))
        assertFalse(looksLikeCapture(Utterance("remind me to stretch in 20 minutes").text))
        assertFalse(looksLikeCapture(Utterance("call mom and then remind me to buy milk").text))
        assertFalse(looksLikeCapture(Utterance("please remind me to call dad at 6 pm").text))
        assertFalse(looksLikeCapture(Utterance("can you please remind me to call mom at 5 pm").text))
    }

    @Test fun model_cannot_replace_reminder_time_with_verbatim_time_from_the_note_clause() = runTest {
        val text = "The bike service is Friday at 10 am. Remind me Thursday evening to check the warranty"
        val json = """{"note":"The bike service is Friday at 10 am","reminder_text":"check the warranty","reminder_time":"Friday at 10 am"}"""
        val llm = FakeLlmEngine(listOf(json))
        val reminders = RecordingSkill("reminder")
        val capture = skill(reminders = reminders, llm = llm, modelAvailable = true)
        val utterance = Utterance(text)

        val preview = capture.run(stubContext, utterance, capture.match(utterance)!!)
        assertTrue(llm.loadCount >= 1)
        preview.pending!!.onReply(Utterance("yes"))
        assertEquals(expectedThursdayEvening().toString(), reminders.calls.single().slots["triggerAt"])
    }

    @Test fun model_cannot_source_note_or_reminder_task_from_the_other_clause() = runTest {
        val text = "Check the warranty next week. Remind me Thursday evening to buy milk"
        val json = """{"note":"buy milk","reminder_text":"Check the warranty","reminder_time":"Thursday evening"}"""
        val llm = FakeLlmEngine(listOf(json))
        val notes = RecordingSkill("note")
        val reminders = RecordingSkill("reminder")
        val capture = skill(notes, reminders, llm, modelAvailable = true)
        val utterance = Utterance(text)

        val preview = capture.run(stubContext, utterance, capture.match(utterance)!!)
        assertTrue(llm.loadCount >= 1)
        preview.pending!!.onReply(Utterance("yes"))
        assertEquals("check the warranty next week", notes.calls.single().slots["text"])
        assertEquals("buy milk", reminders.calls.single().slots["text"])
    }

    @Test fun model_refinement_preserves_weekday_clock_date() = runTest {
        val text = "The audit is Monday. Remind me Friday at 10 am to send the report"
        val json = """{"note":"The audit is Monday","reminder_text":"send the report","reminder_time":"Friday at 10 am"}"""
        val reminders = RecordingSkill("reminder")
        val capture = skill(reminders = reminders, llm = FakeLlmEngine(listOf(json)), modelAvailable = true)
        val preview = capture.run(stubContext, Utterance(text), capture.match(Utterance(text))!!)
        preview.pending!!.onReply(Utterance("yes"))
        val triggerAt = reminders.calls.single().slots.getValue("triggerAt").toLong()
        val zoned = Instant.ofEpochMilli(triggerAt).atZone(ZoneId.systemDefault())
        assertEquals(DayOfWeek.FRIDAY, zoned.dayOfWeek)
        assertEquals(10, zoned.hour)
    }

    @Test fun router_bypasses_multi_command_block_only_for_capture_shape() = runTest {
        val capture = skill()
        val combined = "The bike service is Friday at ten and then remind me Thursday evening to check the warranty"
        val blocked = SkillRouter(listOf(capture)).handle(stubContext, Utterance(combined))
        assertEquals("Please give me one command at a time.", blocked.spoken)
        val routed = SkillRouter(listOf(capture), isCapture = ::looksLikeCapture).handle(stubContext, Utterance(combined))
        assertTrue(routed.spoken.contains("Save a note"))
        assertTrue(routed.keyPoints.any { it.contains("the bike service is friday at ten") })
    }
}
