package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.ReminderParser
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderSchedulingTest {
    // Frozen Tuesday, local device wall time. Run with -Duser.timezone=Asia/Kolkata for the iQOO case.
    private fun time(day: Int, hour: Int, minute: Int = 0) = LocalDate.of(2026, 12, day)
        .atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val now = time(15, 16)
    private val scheduled = mutableListOf<Long>()
    private fun ask() = askReminderTime("When?", { now }) { trigger ->
        scheduled += trigger
        AssistantResponse("scheduled")
    }
    private suspend fun AssistantResponse.reply(text: String) = checkNotNull(pending).onReply(Utterance(text))
    private fun match(text: String, at: Long = now) = checkNotNull(matchReminder(Utterance(text).text, at)).slots

    @Test fun one_remaining_choice_today_is_read_back_and_otherwise_asks() = runBlocking {
        for (clock in listOf("6", "six", "six o'clock", "6:40")) {
            val expected = time(15, 18, if (clock == "6:40") 40 else 0)
            assertEquals(expected.toString(), match("remind me to stretch at $clock")["triggerAt"])
            ask().reply("at $clock")
            assertEquals(expected, scheduled.last())
        }
        assertEquals("today at 6:00 PM", reminderReadback(time(15, 18), now))
        for (hour in listOf(5, 20)) {
            assertEquals("true", match("remind me to stretch at 6", time(15, hour))["clarify"])
        }
        assertEquals("true", match("remind me to stretch tomorrow at 6")["clarify"])
        assertEquals(time(16, 6).toString(), match("remind me to stretch at 6 am")["triggerAt"])
    }

    @Test fun full_minutes_are_consumed_in_both_direct_and_followup_paths() = runBlocking {
        for (clock in listOf("six forty five PM", "six forty-five p.m.", "6 45 pm", "18:45", "6:45 P.M.", "quarter to seven pm")) {
            val slots = match("remind me to stretch at $clock")
            assertEquals(clock, "stretch", slots["text"])
            assertEquals(clock, time(15, 18, 45).toString(), slots["triggerAt"])
            ask().reply(clock)
            assertEquals(clock, time(15, 18, 45), scheduled.removeAt(0))
        }
        for (invalid in listOf("six forty eleven pm", "6:65 pm", "six forty five pm or seven pm")) {
            assertNull(match("remind me to stretch at $invalid")["triggerAt"])
            assertNotNull(ask().reply(invalid).pending)
        }
        assertTrue(scheduled.isEmpty())
    }

    @Test fun day_survives_clarification_unless_the_user_changes_it() = runBlocking {
        for ((reply, expected) in listOf(
            "pm" to time(16, 18), "6 pm" to time(16, 18), "18:45" to time(16, 18, 45),
            "today at 6 pm" to time(15, 18), "7 pm on friday" to time(18, 19),
        )) {
            val question = ask().reply("tomorrow at 6")
            assertTrue(scheduled.isEmpty())
            question.reply(reply)
            assertEquals(reply, listOf(expected), scheduled.toList())
            scheduled.clear()
        }
        ask().reply("on friday at six").reply("18:45")
        assertEquals(listOf(time(18, 18, 45)), scheduled)
        assertEquals("tomorrow at 6:00 PM", reminderReadback(time(16, 18), now))
    }

    @Test fun weekdays_are_not_stored_in_task_or_run_today() {
        for (request in listOf("remind me to stretch on Friday at 7 pm", "remind me Friday at 7 pm to stretch",
            "remind me to stretch at 7 pm on Friday", "remind me to stretch friday at seven pm")) {
            val slots = match(request)
            assertEquals(request, "stretch", slots["text"])
            assertEquals(request, time(18, 19).toString(), slots["triggerAt"])
        }
        assertTrue(reminderReadback(time(18, 19), now).contains("Friday"))
        assertEquals(time(22, 7).toString(), match("remind me to stretch Tuesday at 7 am")["triggerAt"])
    }

    @Test fun unsupported_dates_and_recurrence_never_become_one_offs() {
        for (date in listOf("every day", "each Friday", "weekly", "on weekdays", "next Friday", "on December 19",
            "on 20/12", "the day after tomorrow", "in two days", "tomorrow on Friday")) {
            val request = "remind me to stretch $date at 7 pm"
            assertEquals(date, "true", match(request)["unsupported"])
            assertNull(date, ReminderParser.parse(request, now))
        }
    }

    @Test fun cancellation_or_malformed_reply_does_not_schedule() = runBlocking {
        for (cancel in listOf("no", "cancel", "stop", "never mind")) {
            assertEquals(Spoken.CANCELLED, ask().reply(cancel).spoken)
            assertEquals(Spoken.CANCELLED, ask().reply("tomorrow at six").reply(cancel).spoken)
        }
        val retry = ask().reply("tomorrow at six").reply("not 7 pm")
        assertTrue(scheduled.isEmpty())
        retry.reply("pm")
        assertEquals(listOf(time(16, 18)), scheduled)
    }
}
