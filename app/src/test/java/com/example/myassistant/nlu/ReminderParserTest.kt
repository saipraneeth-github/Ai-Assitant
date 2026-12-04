package com.example.myassistant.nlu

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderParserTest {
    // Fixed "now": 2026-11-28 10:00 local time.
    private val now = java.time.LocalDate.of(2026, 11, 28).atTime(10, 0)
        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun p(s: String) = ReminderParser.parse(s, now)
    private fun localDateTime(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDateTime()

    @Test fun relative_after_text() {
        val c = p("remind me to stretch in 20 minutes")!!
        assertEquals("stretch", c.text)
        assertEquals(now + 20 * 60 * 1000L, c.triggerAtEpochMs)
    }

    @Test fun relative_before_text() {
        val c = p("remind me in 20 minutes to stretch")!!
        assertEquals("stretch", c.text)
        assertEquals(now + 20 * 60 * 1000L, c.triggerAtEpochMs)
    }

    @Test fun natural_set_reminder_with_spoken_duration() {
        val c = p("please set a reminder for taking medicine in five minutes")!!
        assertEquals("taking medicine", c.text)
        assertEquals(now + 300_000, c.triggerAtEpochMs)
        assertEquals("in the kitchen", p("remind me to check in the kitchen in one minute")!!.text.removePrefix("check "))
        val clock = p("set reminder for checking the oven at six pm")!!
        assertEquals("checking the oven", clock.text)
        assertEquals(18, localDateTime(clock.triggerAtEpochMs).hour)
    }

    @Test fun absolute_after_text() {
        val c = p("remind me to call dad at 6 pm")!!
        assertEquals("call dad", c.text)
        val dt = localDateTime(c.triggerAtEpochMs)
        assertEquals(18, dt.hour)
        assertEquals(0, dt.minute)
        assertEquals(28, dt.dayOfMonth)   // 6 pm is still ahead today
    }

    @Test fun absolute_before_text() {
        val c = p("remind me at 6 pm to call dad")!!
        assertEquals("call dad", c.text)
        assertEquals(18, localDateTime(c.triggerAtEpochMs).hour)
    }

    @Test fun tomorrow_at() {
        val c = p("remind me to water plants tomorrow at 9")!!
        assertEquals("water plants", c.text)
        val dt = localDateTime(c.triggerAtEpochMs)
        assertEquals(9, dt.hour)
        assertEquals(29, dt.dayOfMonth)   // tomorrow
    }

    @Test fun past_time_rolls_to_tomorrow() {
        val c = p("remind me to call dad at 9 am")!!   // 9 am already passed (now=10:00)
        val dt = localDateTime(c.triggerAtEpochMs)
        assertEquals(9, dt.hour)
        assertEquals(29, dt.dayOfMonth)
    }

    @Test fun relative_seconds() {
        val c = p("remind me to check oven in 45 seconds")!!
        assertEquals("check oven", c.text)
        assertEquals(now + 45 * 1000L, c.triggerAtEpochMs)
    }

    @Test fun routes_call_to_reminder() {
        val c = p("remind me to call mom at 5")!!
        assertEquals("call mom", c.text)
        // "at 5" has no am/pm, so it parses literally as 5:00 (next occurrence).
        assertEquals(5, localDateTime(c.triggerAtEpochMs).hour)
    }

    // negatives
    @Test fun no_time() = assertNull(p("remind me to stretch"))
    @Test fun bare_clock_is_not_a_reminder_task() {
        assertNull(p("set a reminder for 10:30"))
        assertEquals("10:30", ReminderParser.timeOnly("10:30"))
    }
    @Test fun not_reminder() = assertNull(p("call mom"))
    @Test fun note_not_reminder() = assertNull(p("note buy milk"))
    @Test fun empty_text() = assertNull(p("remind me in 20 minutes"))
}
