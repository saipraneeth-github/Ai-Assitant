package com.example.myassistant.skills

import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsAppReplyTest {
    private val request = Utterance("Reply to Asha on WhatsApp saying I'll be there at 7!")

    @Test fun only_direct_approval_submits_the_exact_message() = runTest {
        val sent = mutableListOf<String>()
        val target = WhatsAppReplyTarget("Asha", "com.whatsapp", "key", 123) { sent.add(it) }
        val router = SkillRouter(listOf(WhatsAppReplySkill { listOf(target) }))
        val prompt = router.handle(stubContext, request)
        assertTrue(prompt.spoken.startsWith("Should I send"))
        assertTrue(prompt.display.contains("I'll be there at 7!"))
        assertTrue(sent.isEmpty())
        router.handle(stubContext, Utterance("yes", InputOrigin.EXTERNAL_CONTENT), checkNotNull(prompt.pending))
        router.handle(stubContext, Utterance("no"), prompt.pending)
        assertTrue(sent.isEmpty())
        val retry = router.handle(stubContext, request)
        assertEquals("Reply handed to WhatsApp.", router.handle(stubContext, Utterance("Yes!"), checkNotNull(retry.pending)).spoken)
        assertEquals(listOf("I'll be there at 7!"), sent)
    }

    @Test fun revoked_access_changed_or_ambiguous_notification_cannot_send() = runTest {
        val target = WhatsAppReplyTarget("Asha", "com.whatsapp", "key", 123) { error("Reply must be blocked") }
        var active: List<WhatsAppReplyTarget>? = listOf(target)
        val router = SkillRouter(listOf(WhatsAppReplySkill { active }))
        for (change in listOf(null, emptyList(), listOf(target.copy(postedAt = 124)), listOf(target, target.copy(key = "other")))) {
            active = listOf(target)
            val prompt = router.handle(stubContext, request)
            active = change
            val response = router.handle(stubContext, Utterance("yes"), checkNotNull(prompt.pending))
            assertTrue(response.spoken.contains("changed"))
            assertNull(response.pending)
        }
    }
}
