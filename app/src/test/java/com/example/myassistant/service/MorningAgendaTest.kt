package com.example.myassistant.service

import com.example.myassistant.data.ReminderEntity
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class MorningAgendaTest {
    @Test fun priorityWithinDayAndNoPrivateText() {
        val items = listOf(ReminderEntity(text = "ordinary", triggerAt = 2),
            ReminderEntity(text = "urgent private", triggerAt = 3),
            ReminderEntity(text = "urgent tomorrow", triggerAt = 4))
        assertEquals(3L, MorningAgenda.focus(items, 1, 4)?.triggerAt)
        val body = MorningAgenda.compose(items, 0, 2, 1, 4, ZoneOffset.UTC)!!
        assertTrue(body.contains("Priority reminder"))
        assertTrue(body.contains("calendar event"))
        assertFalse(body.contains("private"))
        assertNull(MorningAgenda.compose(emptyList(), 0, null, 1, 4, ZoneOffset.UTC))
    }
}
