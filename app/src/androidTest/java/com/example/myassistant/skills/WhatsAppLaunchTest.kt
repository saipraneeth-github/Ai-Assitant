package com.example.myassistant.skills

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsAppLaunchTest {
    @Test fun launch_prefers_the_custom_scheme_and_stops_on_first_success() = runBlocking {
        val attempts = mutableListOf<Pair<String, String>>()
        val ctx = recordingContext(attempts) { _, _ -> false }
        val spoken = sendDraft(ctx, "+919876543210", "Hi")
        assertTrue(spoken.contains("Tap Send"))
        assertEquals(1, attempts.size)
        assertEquals("whatsapp://send?phone=919876543210&text=Hi", attempts.single().first)
        assertEquals("com.whatsapp", attempts.single().second)
    }

    @Test fun launch_falls_back_through_api_host_then_wa_me_and_both_editions() = runBlocking {
        val attempts = mutableListOf<Pair<String, String>>()
        // Only wa.me on the Business edition is handled; everything else throws.
        val ctx = recordingContext(attempts) { uri, pkg ->
            !(uri.startsWith("https://wa.me/") && pkg == "com.whatsapp.w4b")
        }
        val spoken = sendDraft(ctx, "+919876543210", "Hi")
        assertTrue(spoken.contains("Tap Send"))
        assertEquals(
            listOf(
                "whatsapp://send?phone=919876543210&text=Hi" to "com.whatsapp",
                "whatsapp://send?phone=919876543210&text=Hi" to "com.whatsapp.w4b",
                "https://api.whatsapp.com/send?phone=919876543210&text=Hi" to "com.whatsapp",
                "https://api.whatsapp.com/send?phone=919876543210&text=Hi" to "com.whatsapp.w4b",
                "https://wa.me/919876543210?text=Hi" to "com.whatsapp",
                "https://wa.me/919876543210?text=Hi" to "com.whatsapp.w4b",
            ),
            attempts,
        )
    }

    @Test fun launch_reports_failure_when_no_edition_handles_any_url() = runBlocking {
        val attempts = mutableListOf<Pair<String, String>>()
        val ctx = recordingContext(attempts) { _, _ -> true }
        val spoken = sendDraft(ctx, "+919876543210", "Hi")
        assertTrue(spoken.contains("couldn't open the chat"))
        assertEquals(6, attempts.size)
    }

    private suspend fun sendDraft(ctx: SkillContext, number: String, body: String): String {
        val skill = WhatsAppSkill(
            resolve = { error("A direct number needs no contacts lookup") },
            internationalNumber = { _, raw -> raw },
        )
        val utterance = Utterance("Send WhatsApp message to $number saying $body")
        val match = checkNotNull(skill.match(utterance))
        val review = skill.run(ctx, utterance, match)
        val confirm = review.pending as Confirm
        return confirm.onReply(Utterance("yes")).spoken
    }

    private fun recordingContext(
        attempts: MutableList<Pair<String, String>>,
        fail: (uri: String, pkg: String) -> Boolean,
    ): SkillContext {
        val context = object : android.content.ContextWrapper(androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>()) {
            override fun startActivity(intent: Intent) {
                val uri = intent.getData()?.toString().orEmpty()
                val pkg = intent.getPackage().orEmpty()
                attempts.add(uri to pkg)
                if (fail(uri, pkg)) throw ActivityNotFoundException("not handled: $uri / $pkg")
            }
        }
        return object : SkillContext { override val appContext: Context get() = context }
    }
}
