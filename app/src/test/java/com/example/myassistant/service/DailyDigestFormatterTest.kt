package com.example.myassistant.service

import com.example.myassistant.data.ReminderEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyDigestFormatterTest {

    @Test
    fun returns_null_when_no_reminders_or_notes() {
        assertNull(DailyDigestReceiver.formatDigest(emptyList(), 0, "Sai"))
    }

    @Test
    fun formats_personalized_morning_digest() {
        val reminders = listOf(
            ReminderEntity(id = 1, text = "Call Arjun", triggerAt = 1_000L, fired = false),
            ReminderEntity(id = 2, text = "Pay electricity bill", triggerAt = 2_000L, fired = false),
        )
        val text = DailyDigestReceiver.formatDigest(reminders, 3, "Sai")
        assertEquals("Good morning, Sai. 2 reminders pending. Next: Call Arjun. 3 saved notes.", text)
    }

    @Test
    fun formats_generic_greeting_when_name_blank() {
        val text = DailyDigestReceiver.formatDigest(emptyList(), 1, "")
        assertTrue(text?.startsWith("Good morning. No pending reminders. 1 saved note.") == true)
    }
}
