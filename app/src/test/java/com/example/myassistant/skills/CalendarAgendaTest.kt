package com.example.myassistant.skills

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarAgendaTest {
    private val range = AgendaRange(LocalDate.of(2026, 12, 16), ZoneId.of("Asia/Kolkata"))

    @Test fun all_day_dates_use_utc_and_midnight_is_exclusive() {
        val rows = listOf(
            AgendaEntry(range.utcStart, range.utcEnd, "Holiday", true, true),
            AgendaEntry(range.utcStart - 86400000, range.utcStart, "Yesterday", true, true),
            AgendaEntry(range.start - 10, range.start, "Finished", false, true),
            AgendaEntry(range.end, range.end + 2, "Tomorrow", false, true),
        )
        assertEquals(listOf("All day - Holiday"), range.describe("today", rows).keyPoints)
    }

    @Test fun warn_about_nested_busy_events_only() {
        fun timed(start: Long, end: Long, busy: Boolean = true) =
            AgendaEntry(range.start + start, range.start + end, "Meeting", false, busy)
        val clear = listOf(timed(0, 30), timed(30, 60), timed(10, 45, false), timed(5, 5))
        assertFalse(range.describe("today", clear).spoken.contains("overlap"))
        val result = range.describe("today", clear + timed(10, 12) + timed(15, 17))
        assertTrue(result.spoken.contains("overlap"))
        assertEquals(2, result.keyPoints.count { it.endsWith("(overlap)") })
    }
}
