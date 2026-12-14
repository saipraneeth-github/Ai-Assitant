package com.example.myassistant.ui

import com.example.myassistant.core.ResponsePanel
import com.example.myassistant.data.ReminderEntity
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class TodayCardTest {
    @Test fun excludes_other_days_and_triggered_items_at_day_boundaries() {
        val now = ZonedDateTime.parse("2026-12-12T12:00:00+05:30")
        fun row(hour: Long, fired: Boolean = false) =
            ReminderEntity(text = "test", triggerAt = now.plusHours(hour).toInstant().toEpochMilli(), fired = fired)
        val rows = listOf(row(-13), row(-12), row(0), row(1, true), row(4), row(2), row(12))
        assertEquals(TodaySummary(2, 2, row(2).triggerAt), todaySummary(rows, now))
        assertEquals(TodaySummary(0, 0, null), todaySummary(emptyList(), now))
    }

    @Test fun reminder_buttons_only_request_lists() {
        assertEquals(listOf("show pending reminders", "show my reminders for tomorrow"),
            panelActions(ResponsePanel.REMINDERS).map { it.second })
    }
}
