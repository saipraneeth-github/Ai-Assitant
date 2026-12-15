package com.example.myassistant.skills

import com.example.myassistant.core.Confirm
import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.nlu.DeviceParser
import com.example.myassistant.nlu.WhatsAppParser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalCommandsTest {
    @Test fun whatsapp_opens_a_contact_chat_instead_of_launching_home() = runTest {
        val opened = mutableListOf<Pair<String, String>>()
        val router = SkillRouter(listOf(whatsapp(opened), DeviceSkill()), isCombinedSearch = WhatsAppParser::isCombinedSearch)
        for (command in listOf("Open WhatsApp and search for Asha", "Open WhatsApp and then search for Asha", "Find Asha in WhatsApp")) {
            assertTrue(router.handle(stubContext, Utterance(command)).spoken.contains("chat with Asha"))
        }
        assertEquals(List(3) { "+12025550123" to "" }, opened)
        assertEquals("Please give me one command at a time.", router.handle(stubContext,
            Utterance("Open WhatsApp and then search for Asha and then call her")).spoken)
    }

    @Test fun whatsapp_keeps_the_exact_message_and_requires_direct_approval() = runTest {
        val opened = mutableListOf<Pair<String, String>>()
        val router = SkillRouter(listOf(whatsapp(opened)))
        val body = "Dinner at 7:30? Bring A&B!"
        val draft = router.handle(stubContext, Utterance("Send a WhatsApp message to Asha saying $body"))
        assertTrue(draft.display.contains(body))
        val confirmation = draft.pending as Confirm
        assertTrue(opened.isEmpty())
        router.handle(stubContext, Utterance("yes", InputOrigin.EXTERNAL_CONTENT), confirmation)
        router.handle(stubContext, Utterance("no"), confirmation)
        assertTrue(opened.isEmpty())
        val retry = router.handle(stubContext, Utterance("Message Asha on WhatsApp saying $body"))
        assertTrue(router.handle(stubContext, Utterance("yes"), checkNotNull(retry.pending)).spoken.contains("Tap Send"))
        assertEquals(listOf("+12025550123" to body), opened)
    }

    @Test fun whatsapp_allows_dictation_with_a_number_and_no_contacts_lookup() = runTest {
        val opened = mutableListOf<Pair<String, String>>()
        val router = SkillRouter(listOf(whatsapp(opened) { error("A number doesn't require contacts") }))
        val ask = router.handle(stubContext, Utterance("Send WhatsApp message to +1 (202) 555-0123"))
        val review = router.handle(stubContext, Utterance("No worries, thanks!"), checkNotNull(ask.pending))
        assertTrue(review.display.contains("No worries, thanks!"))
        router.handle(stubContext, Utterance("yes"), checkNotNull(review.pending))
        assertEquals(listOf("+12025550123" to "No worries, thanks!"), opened)
    }

    @Test fun app_and_notification_command_names_are_unambiguous() {
        assertEquals("whats app", DeviceParser.parse("launch the app whats app")?.appName)
        assertNull(DeviceParser.parse("open https://example.org/article"))
        val skill = NotificationSkill()
        assertEquals("whatsapp", skill.match(Utterance("Read my recent WhatsApp notifications"))?.slots?.get("app"))
        assertEquals("gmail", skill.match(Utterance("Show notifications from Gmail"))?.slots?.get("app"))
        assertEquals("", skill.match(Utterance("Check my active notifications"))?.slots?.get("app"))
        assertNull(skill.match(Utterance("How do notifications work?")))
        assertEquals("ఆశ", ContactMatcher.normalize("ఆశ"))
    }

    @Test fun whatsapp_selects_the_reviewed_number_without_guessing_from_partial_digits() = runTest {
        val opened = mutableListOf<Pair<String, String>>()
        val contacts = listOf(ScoredContact(Contact("Asha", listOf(
            ContactNumber("+12025550123", "mobile"), ContactNumber("+12025550124", "work"),
        )), 1f))
        val router = SkillRouter(listOf(WhatsAppSkill({ contacts }, { _, number -> number }, { _, number, body ->
            opened.add(number to body)
        })))
        val request = Utterance("Send WhatsApp to Asha with message See you!")
        val first = router.handle(stubContext, request)
        val unclear = router.handle(stubContext, Utterance("24"), checkNotNull(first.pending))
        assertNotNull(unclear.pending)
        assertTrue(opened.isEmpty())
        val review = router.handle(stubContext, Utterance("ending in 0124"), checkNotNull(unclear.pending))
        assertTrue(review.display.contains("number ending in 0124"))
        assertTrue(opened.isEmpty())
        router.handle(stubContext, Utterance("yes"), checkNotNull(review.pending))
        assertEquals(listOf("+12025550124" to "See you!"), opened)
    }

    private fun whatsapp(opened: MutableList<Pair<String, String>>, resolve: (String) -> List<ScoredContact> = {
        if (it == "Asha") listOf(ScoredContact(Contact(it, listOf(ContactNumber("+12025550123", "mobile"))), 1f))
        else emptyList()
    }) = WhatsAppSkill(resolve, { _, _ -> "+12025550123" }, { _, number, body -> opened.add(number to body) })
}
