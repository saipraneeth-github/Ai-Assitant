package com.example.myassistant.skills

import com.example.myassistant.data.ReminderEntity
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ReminderAgendaTest {
    @Test fun agenda_uses_local_midnights_and_limits_spoken_items() {
        val zone = ZoneId.of("America/New_York")
        val day = LocalDate.of(2026, 3, 8)
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        fun reminder(text: String, time: Long) = ReminderEntity(text = text, triggerAt = time)
        val response = reminderAgenda("today", day, zone, listOf(
            reminder("last", end - 1), reminder("first", start), reminder("later", end),
            reminder("second", start + 60000), reminder("third", start + 120000),
            reminder("finished", start).copy(fired = true),
        ))
        assertEquals(listOf("first", "second", "third", "last"), response.keyPoints.map { it.substringAfter(" - ") })
        assertFalse(response.spoken.contains("last"))
    }
}
