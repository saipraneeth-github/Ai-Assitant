package com.example.myassistant.skills

import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.data.ReminderEntity
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderTargetScopeTest {
    private val now = ZonedDateTime.of(2026, 12, 15, 16, 0, 0, 0, ZoneId.of("Asia/Kolkata"))
    private val dao = TestReminderDao()
    private val cancelled = mutableListOf<Long>()
    private val skill = ReminderStatusSkill(dao, localNow = { now }) { cancelled += it }

    private suspend fun save(text: String, hour: Int, minute: Int = 0, days: Long = 0): Long {
        val millis = now.plusDays(days).withHour(hour).withMinute(minute).toInstant().toEpochMilli()
        return dao.insert(ReminderEntity(text = text, triggerAt = millis))
    }

    private suspend fun ask(text: String) = Utterance(text).let {
        skill.beginTurn(it, false)
        skill.run(stubContext, it, skill.match(it)!!)
    }

    @Test fun compact_and_spaced_am_never_select_lone_pm_row() = runTest {
        val pm = save("PM task", 19)
        for (time in listOf("7am", "7 am", "7:00am", "7:00 a.m.", "7 in the morning")) {
            assertTrue(time, ask("show reminders at $time").keyPoints.isEmpty())
            assertNull(time, ask("delete reminder at $time").pending)
            assertEquals(time, listOf(pm), dao.all().map { it.id })
            assertTrue(time, cancelled.isEmpty())
        }
        val am = save("AM task", 7)
        assertTrue(ask("show reminders at 7am").keyPoints.single().contains("AM task"))
        assertTrue(ask("show reminders at 7 pm").keyPoints.single().contains("PM task"))
        ask("delete reminder at 7am")
        assertEquals(listOf(am), cancelled)
        assertEquals(listOf(pm), dao.all().map { it.id })
    }

    @Test fun tomorrow_is_a_calendar_filter_not_a_title_token() = runTest {
        val today = save("Review tomorrow plan", 19)
        val command = "delete the reminder at 7 PM tomorrow"
        assertNull(ask(command).pending)
        assertEquals(listOf(today), dao.all().map { it.id })
        assertTrue(cancelled.isEmpty())

        val tomorrow = save("Call dentist", 19, days = 1)
        val later = save("Another day", 19, days = 2)
        for (time in listOf("tomorrow at 7pm", "at 7 PM tomorrow", "tomorrow at 19:00")) {
            assertTrue(time, ask("show reminders $time").keyPoints.single().contains("Call dentist"))
        }
        ask(command)
        assertEquals(listOf(tomorrow), cancelled)
        assertEquals(listOf(today, later), dao.all().map { it.id })
    }

    @Test fun compact_and_spaced_pm_match_the_same_minute_and_preserve_title() = runTest {
        val am = save("Buy milk", 7, 45)
        val earlier = save("Buy milk", 19, 40)
        val pm = save("Buy milk", 19, 45)
        val other = save("Buy bread", 19, 45)
        for (time in listOf("7:45pm", "7:45 pm", "7 45 PM", "19:45")) {
            assertEquals(time, 2, ask("show reminders at $time today").keyPoints.size)
        }
        ask("delete reminder to buy milk today at 7:45pm")
        assertEquals(listOf(pm), cancelled)
        assertEquals(setOf(am, earlier, other), dao.all().map { it.id }.toSet())
    }

    @Test fun noon_is_not_midnight_and_tomorrow_uses_local_date() = runTest {
        save("Noon", 12, days = 1)
        val midnight = save("Midnight", 0, days = 1)
        for (time in listOf("noon", "12pm", "12 pm")) {
            assertTrue(ask("show reminders tomorrow at $time").keyPoints.single().contains("Noon"))
        }
        ask("delete tomorrow's 12am reminder")
        assertEquals(listOf(midnight), cancelled)
    }

    @Test fun ambiguous_invalid_and_unsupported_filters_never_expand_to_saved_rows() = runTest {
        val id = save("Friday tomorrow review", 19)
        for (scope in listOf(
            "at 7", "at 7:00", "at 7:99pm", "at 7:5pm", "at 19pm", "at 25:00", "at",
            "at 7am or 7pm", "at 7 PM AM", "at 7pm today tomorrow", "at 7pm Friday",
            "day after tomorrow at 7pm", "at 7pm on 2026-12-15", "before 7pm",
        )) {
            assertTrue(scope, ask("show reminders $scope").keyPoints.isEmpty())
            assertNull(scope, ask("delete reminder $scope").pending)
            assertTrue(scope, cancelled.isEmpty())
            assertEquals(scope, listOf(id), dao.all().map { it.id })
        }
    }

    @Test fun follow_up_only_deletes_a_matching_unchanged_candidate() = runTest {
        val today = save("Review tomorrow plan", 19)
        val tomorrow = save("Call dentist", 19, days = 1)
        val initial = ask("delete reminder at 7pm")
        assertEquals(2, initial.keyPoints.size)
        initial.pending!!.onReply(Utterance("tomorrow at 7am"))
        assertTrue(cancelled.isEmpty())
        val choice = ask("delete reminder at 7 pm")
        dao.markFired(tomorrow)
        val response = choice.pending!!.onReply(Utterance("7pm tomorrow"))
        assertTrue(response.spoken.contains("changed"))
        assertTrue(cancelled.isEmpty())
        assertEquals(setOf(today, tomorrow), dao.all().map { it.id }.toSet())
        ask("delete reminder at 7 pm").pending!!.onReply(Utterance("today at 7pm"))
        assertEquals(listOf(today), cancelled)
    }

    @Test fun date_only_singleton_still_needs_approval_and_checks_for_changes() = runTest {
        val tomorrow = save("Check crate", 19, days = 1)
        val response = ask("delete reminder tomorrow")
        assertTrue(response.pending is Confirm)
        assertTrue(cancelled.isEmpty())
        dao.markFired(tomorrow)
        response.pending!!.onReply(Utterance("yes"))
        assertTrue(cancelled.isEmpty())
        assertEquals(tomorrow, dao.all().single().id)
    }
}
