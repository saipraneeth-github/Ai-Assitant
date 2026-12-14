package com.example.myassistant.skills

import android.Manifest
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Production match and routing boundary with an in-memory contact fixture only. */
@RunWith(AndroidJUnit4::class)
class ContactLookupPhoneTest {
    @Test fun natural_contact_requests_stay_local_and_require_contacts_permission() = runBlocking {
        val queries = mutableListOf<String>()
        var granted = false
        val skill = CapabilitySkill(
            resolveContact = { name ->
                queries += name
                ContactMatcher.rank(name, listOf(Contact("M C", emptyList()), Contact("Nia Rao", emptyList())))
            },
            canReadContacts = { granted },
        )
        val context = object : SkillContext {
            override val appContext: Context get() = error("No device contacts in fixture")
        }
        val router = SkillRouter(
            listOf(skill),
            localFallback = { _, _ -> error("Unexpected delegation") },
            offlineAnswer = { _, _ -> error("Unexpected AI or web fallback") },
        )
        val reported = router.handle(context, Utterance("can you find any contacts name of mc"))
        assertEquals(Manifest.permission.READ_CONTACTS, reported.needsPermission)
        assertTrue(queries.isEmpty())
        granted = true
        val first = checkNotNull(reported.afterPermissionGranted).invoke()
        assertEquals(AnswerOrigin.LOCAL, first.origin)
        assertTrue(first.display.contains("M C"))
        assertNull(first.lookupSuggestion)
        val conventional = router.handle(context, Utterance("find contact Nia Rao"))
        assertEquals(AnswerOrigin.LOCAL, conventional.origin)
        assertTrue(conventional.display.contains("Nia Rao"))
        assertEquals(listOf("mc", "nia rao"), queries)
        assertNull(skill.match(Utterance("don't find contact Nia Rao")))
    }
}
