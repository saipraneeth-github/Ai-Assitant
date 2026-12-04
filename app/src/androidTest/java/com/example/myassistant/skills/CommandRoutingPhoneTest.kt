package com.example.myassistant.skills

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CommandRoutingPhoneTest {
    @Test fun production_skill_list_routes_all_six_reported_requests() {
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val cases = mapOf(
            "Send a WhatsApp message in badminton room, saying that, how ordered new settings?" to "whatsapp",
            "Send a message in badminton group." to "whatsapp",
            "Send a WhatsApp message in Batman and group, saying that I have ordered new shuttles." to "whatsapp",
            "Can you read my notifications?" to "notifications",
            "Open WhatsApp. Search for Alex." to "whatsapp",
            "Open WhatsApp search for Amma. And send message." to "whatsapp",
        )
        for ((phrase, expected) in cases) {
            val matches = app.container.skills.mapNotNull { s -> s.match(Utterance(phrase))?.let { s.id to it.score } }
            assertEquals(listOf(expected), matches.filter { it.second == matches.maxOf { pair -> pair.second } }.map { it.first })
        }
    }

    @Test fun group_approval_creates_package_scoped_share_intent() = runBlocking {
        val intents = mutableListOf<Intent>()
        val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun startActivity(intent: Intent) { intents.add(intent) }
        }
        val ctx = object : SkillContext { override val appContext: Context = context }
        val router = SkillRouter(listOf(WhatsAppSkill(resolve = { error("Unexpected contacts lookup") })))
        val review = router.handle(ctx, Utterance("Send a WhatsApp message in practice group saying Meet at 7."))
        assertTrue(intents.isEmpty())
        router.handle(ctx, Utterance("yes"), checkNotNull(review.pending))
        val intent = intents.single()
        assertEquals("com.whatsapp", intent.`package`)
        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("Meet at 7.", intent.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test fun corrections_persist_replace_and_forget_in_datastore() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val key = "command test fixture ${java.util.UUID.randomUUID()}"
        val settings = com.example.myassistant.data.SettingsStore(context)
        try {
            assertTrue(settings.updateCorrection(key, "first command"))
            val reopened = com.example.myassistant.data.SettingsStore(context)
            assertEquals("first command", reopened.commandCorrections()[key])
            assertTrue(reopened.updateCorrection(key, "second command"))
            assertEquals("second command", settings.commandCorrections()[key])
            assertTrue(settings.updateCorrection(key, null))
            assertFalse(key in reopened.commandCorrections())
        } finally {
            settings.updateCorrection(key, null)
        }
    }
}
