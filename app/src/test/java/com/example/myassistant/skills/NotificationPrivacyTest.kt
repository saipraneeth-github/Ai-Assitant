package com.example.myassistant.skills

import com.example.myassistant.core.Confirm
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPrivacyTest {
    @Test fun read_outputs_only_app_metadata() = runTest {
        val response = router {
            listOf(mail, chat, mail)
        }.handle(stubContext, Utterance("read my notifications"))

        assertEquals("3 active notifications. 2 from Mail. 1 from Chat. I only share app names and counts.", response.spoken)
        assertEquals("3 active notifications (app names and counts only)", response.display)
        assertEquals(listOf("2 from Mail", "1 from Chat"), response.keyPoints)
    }

    @Test fun show_preserves_the_requested_app_filter_without_speaking_app_names() = runTest {
        val response = router {
            listOf(mail, chat, mail)
        }.handle(stubContext, Utterance("show notifications from mail"))

        assertEquals("2 active notifications.", response.spoken)
        assertEquals(listOf("2 from Mail"), response.keyPoints)
    }

    @Test fun locked_phone_does_not_check_permission_or_snapshot() = runTest {
        val skill = NotificationSkill(
            locked = { true },
            hasAccess = { throw AssertionError("permission should not be checked") },
            snapshot = { throw AssertionError("notifications should not be inspected") },
        )
        val response = SkillRouter(listOf(skill)).handle(stubContext, Utterance("read my notifications"))
        assertEquals("Unlock your phone to check notifications.", response.spoken)
        assertEquals(emptyList<String>(), response.keyPoints)
        assertNull(response.pending)
    }

    @Test fun locking_during_snapshot_discards_app_names_and_counts() = runTest {
        var locked = false
        val skill = NotificationSkill(
            locked = { locked },
            hasAccess = { true },
            snapshot = { locked = true; listOf(mail) },
        )
        val response = SkillRouter(listOf(skill)).handle(stubContext, Utterance("show my notifications"))
        assertEquals("Unlock your phone to check notifications.", response.display)
        assertEquals(emptyList<String>(), response.keyPoints)
    }

    @Test fun unknown_lock_state_fails_closed() = runTest {
        val skill = NotificationSkill(
            locked = { throw SecurityException("fixture") },
            hasAccess = { throw AssertionError("permission should not be checked") },
            snapshot = { throw AssertionError("notifications should not be inspected") },
        )
        val response = SkillRouter(listOf(skill)).handle(stubContext, Utterance("check my notifications"))
        assertEquals("Unlock your phone to check notifications.", response.spoken)
    }

    @Test fun denied_permission_never_reads_notifications_and_settings_confirm_rechecks_lock() = runTest {
        var locked = false
        val skill = NotificationSkill(
            locked = { locked },
            hasAccess = { false },
            snapshot = { throw AssertionError("notifications should not be inspected") },
        )
        val router = SkillRouter(listOf(skill))
        val request = router.handle(stubContext, Utterance("read my notifications"))
        assertTrue(request.pending is Confirm)
        locked = true
        val response = router.handle(stubContext, Utterance("yes"), request.pending)
        assertEquals("Unlock your phone to check notifications.", response.spoken)
    }

    @Test fun lost_notification_access_responds_without_payload() = runTest {
        val response = router {
            throw SecurityException("fixture")
        }.handle(stubContext, Utterance("read my notifications"))
        assertEquals("I couldn't access notifications. Check Android settings or try again.", response.spoken)
        assertEquals(emptyList<String>(), response.keyPoints)
    }

    private fun router(snapshot: () -> List<NotificationAppMetadata>?): SkillRouter =
        SkillRouter(listOf(NotificationSkill(locked = { false }, hasAccess = { true }, snapshot = { snapshot() })))

    private companion object {
        val mail = NotificationAppMetadata("example.mail", "Mail")
        val chat = NotificationAppMetadata("example.chat", "Chat")
    }
}
