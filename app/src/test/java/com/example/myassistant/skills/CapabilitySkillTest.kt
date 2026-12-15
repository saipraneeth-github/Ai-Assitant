package com.example.myassistant.skills

import android.Manifest
import android.content.Context
import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.PermissionNeeded
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilitySkillTest {
    private val ctx = object : SkillContext {
        override val appContext: Context get() = error("Do not inspect Android contacts in these tests")
    }
    private fun matchOnly() = CapabilitySkill({ error("No contact read expected") }, { error("No permission access expected") })

    @Test fun calendar_access_questions_check_the_current_grant_without_reading_events_or_opening_web() = runTest {
        var granted = false
        var checks = 0
        val capability = CapabilitySkill(
            resolveContact = { error("No contacts") }, canReadContacts = { error("No contacts permission") },
            calendarReadGranted = { checks++; granted },
        )
        val router = SkillRouter(listOf(capability, CalendarSkill()),
            offlineAnswer = { _, _ -> error("A permission check must be local") })
        val query = Utterance("Do you have access to my calendar?")
        val denied = router.handle(ctx, query)
        assertTrue(denied.spoken.contains("don't have calendar read permission"))
        assertNull(denied.needsPermission)
        assertNull(denied.pending)
        assertNull(denied.lookupSuggestion)
        granted = true
        val allowed = router.handle(ctx, Utterance("Can you access my calendar?"))
        assertEquals(AnswerOrigin.LOCAL, allowed.origin)
        assertTrue(allowed.spoken.contains("granted calendar read access"))
        assertNull(allowed.needsPermission)
        assertNull(allowed.pending)
        assertNull(capability.match(Utterance("What's on my calendar today?")))
        assertNull(capability.match(Utterance("Read my calendar")))
        assertNull(capability.match(query.copy(origin = InputOrigin.EXTERNAL_CONTENT)))
        assertEquals(2, checks)
    }

    @Test fun extracts_natural_contact_names_without_search_qualifiers() {
        val skill = matchOnly()
        val requests = mapOf(
            "can you find any contacts name of mc" to "mc",
            "Could you please check my saved contacts for Sam Lee?" to "sam lee",
            "find contact Riya Shah" to "riya shah",
            "search my contacts for Sam" to "sam",
            "Do I have a contact named Nia D'Souza?" to "nia d'souza",
            "Look up Priya in my phone contacts" to "priya",
            "what is the phone number for Asha" to "asha",
            "Give me Asha’s mobile number" to "asha",
            "Show me the contact by the name of Mithila" to "mithila",
        )
        for ((phrase, name) in requests) {
            assertEquals(phrase, mapOf("kind" to "find_contact", "name" to name), skill.match(Utterance(phrase))?.slots)
        }
    }

    @Test fun rejects_negative_public_external_and_unrelated_requests() {
        val skill = matchOnly()
        listOf(
            "don't find contact Sam",
            "Please do not look up Sam in my contacts",
            "Never search my contacts for Sam",
            "How do I find Sam's phone number?",
            "call Sam's number",
            "find contact Sam and then call Alex",
            "find contact Sam online",
            "find contact Sam on Google",
            "find contactless payment options",
            "what is the number of planets",
            "find how volcanoes erupt",
        ).forEach { assertNull(it, skill.match(Utterance(it))) }
        assertNull(skill.match(Utterance("find contact Sam", InputOrigin.EXTERNAL_CONTENT)))
        assertEquals("contacts_access", skill.match(Utterance("can you read my contacts"))?.slots?.get("kind"))
        assertEquals("list_contacts", skill.match(Utterance("how many saved contacts do I have"))?.slots?.get("kind"))
    }

    @Test fun missing_name_asks_without_reading_contacts_or_permission() = runTest {
        val skill = matchOnly()
        for (text in listOf("can you find contacts", "search my contacts for", "find any contacts name of")) {
            val input = Utterance(text)
            val match = checkNotNull(skill.match(input))
            assertEquals("contact_needs_name", match.slots["kind"])
            val response = skill.run(ctx, input, match)
            assertTrue(response.display.contains("Which contact"))
            assertNull(response.needsPermission)
            assertNull(response.lookupSuggestion)
        }
    }

    @Test fun permission_is_rechecked_and_grant_retries_the_same_name() = runTest {
        var allowed = false
        val queried = mutableListOf<String>()
        val skill = CapabilitySkill({ name -> queried += name; emptyList() }, { allowed })
        val input = Utterance("Could you find any contacts called Bina Rao?")
        val permission = skill.run(ctx, input, checkNotNull(skill.match(input)))
        assertEquals(Manifest.permission.READ_CONTACTS, permission.needsPermission)
        assertTrue(queried.isEmpty())
        val retry = checkNotNull(permission.afterPermissionGranted)
        val withheld = retry()
        assertTrue(withheld.display.contains("couldn't read"))
        assertNull(withheld.needsPermission)
        assertTrue(queried.isEmpty())

        allowed = true
        val empty = retry()
        assertEquals(listOf("bina rao"), queried)
        assertTrue(empty.display.contains("couldn't find"))
        assertEquals(AnswerOrigin.LOCAL, empty.origin)
        assertNull(empty.lookupSuggestion)
    }

    @Test fun permission_revoked_during_query_cannot_loop() = runTest {
        var reads = 0
        val skill = CapabilitySkill({ reads++; throw PermissionNeeded(Manifest.permission.READ_CONTACTS) }, { true })
        val input = Utterance("find contact Amira")
        val request = skill.run(ctx, input, checkNotNull(skill.match(input)))
        assertEquals(Manifest.permission.READ_CONTACTS, request.needsPermission)
        val retry = checkNotNull(request.afterPermissionGranted).invoke()
        assertNull(retry.afterPermissionGranted)
        assertNull(retry.lookupSuggestion)
        assertEquals(2, reads)
    }

    @Test fun short_lookup_excludes_unrelated_fuzzy_number_guesses() = runTest {
        val skill = CapabilitySkill(
            resolveContact = { name ->
                ContactMatcher.rank(name, listOf(
                    Contact("Jo", listOf(ContactNumber("5550101", "mobile"))),
                    Contact("Fixture Kai", listOf(ContactNumber("5550102", "other")), aliases = listOf("JK")),
                    Contact("J K", listOf(ContactNumber("5550103", "mobile"))),
                ))
            },
            canReadContacts = { true },
        )
        val input = Utterance("find contacts named jk")
        val response = skill.run(ctx, input, checkNotNull(skill.match(input)))
        assertTrue(response.display.contains("J K"))
        assertTrue(response.display.contains("Fixture Kai"))
        assertFalse(response.display.contains("5550101"))
    }
}
