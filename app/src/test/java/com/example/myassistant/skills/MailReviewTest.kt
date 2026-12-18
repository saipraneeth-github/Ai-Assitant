package com.example.myassistant.skills

import org.junit.Assert.*
import org.junit.Test

class MailReviewTest {
    @Test fun localPriorityAndRedaction() {
        val item = MailReview.preview("Team", "Hello. Notes attached. Deadline today.")!!
        assertTrue(item.priority)
        assertEquals("Hello. Deadline today.", item.summary)
        assertFalse(MailReview.preview("Team", "Not urgent.")!!.priority)
        assertNull(MailReview.preview("OTP", "123456"))
        assertNull(MailReview.preview("", " "))
        assertFalse(item.draft.contains("Deadline"))
    }
}
