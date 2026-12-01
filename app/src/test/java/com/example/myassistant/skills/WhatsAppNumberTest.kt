package com.example.myassistant.skills

import android.content.ActivityNotFoundException
import android.content.ComponentCallbacks
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsAppNumberTest {
    @Test fun e164_fallback_formats_indian_local_numbers() {
        assertEquals("+919876543210", localNumberToE164("98765 43210", "IN"))
        assertEquals("+919876543210", localNumberToE164("098765-43210", "IN"))
        assertEquals("+919876543210", localNumberToE164("09876543210", "in"))
        assertEquals("+919876543210", localNumberToE164("+91 98765 43210", "IN"))
        assertEquals("+919876543210", localNumberToE164("0091 9876543210", "IN"))
        assertEquals("+12025550123", localNumberToE164("(202) 555-0123", "US"))
        assertEquals("+447911123456", localNumberToE164("07911 123456", "GB"))
    }

    @Test fun e164_fallback_declines_unknown_country_and_implausible_digits() {
        assertNull(localNumberToE164("9876543210", "ZZ"))
        assertNull(localNumberToE164("123", "IN"))
        assertNull(localNumberToE164("", "IN"))
        assertNull(localNumberToE164("   ", "IN"))
        assertNull(localNumberToE164("+123", "IN"))
    }

    @Test fun launch_prefers_the_custom_scheme_and_stops_on_first_success() = runTest {
        val attempts = mutableListOf<Pair<String, String>>()
        val ctx = recordingContext(attempts) { _, _ -> false }
        val spoken = sendDraft(ctx, "+919876543210", "Hi")
        assertTrue(spoken.contains("Tap Send"))
        assertEquals(1, attempts.size)
        assertEquals("whatsapp://send?phone=919876543210&text=Hi", attempts.single().first)
        assertEquals("com.whatsapp", attempts.single().second)
    }

    @Test fun launch_falls_back_through_api_host_then_wa_me_and_both_editions() = runTest {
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

    @Test fun launch_reports_failure_when_no_edition_handles_any_url() = runTest {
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
        val context = object : Context() {
            override val filesDir: File get() = error("unused")
            override val cacheDir: File get() = error("unused")
            override val packageName: String get() = "com.example.myassistant"
            override val packageManager: PackageManager get() = error("unused")
            override val contentResolver: ContentResolver get() = error("unused")
            override val applicationContext: Context get() = this
            override fun getExternalFilesDir(type: String?): File? = null
            override fun startActivity(intent: Intent) {
                val uri = intent.getData()?.toString().orEmpty()
                val pkg = intent.getPackage().orEmpty()
                attempts.add(uri to pkg)
                if (fail(uri, pkg)) throw ActivityNotFoundException("not handled: $uri / $pkg")
            }
            override fun <T> getSystemService(serviceClass: Class<T>): T? = null
            override fun getSystemService(name: String): Any? = null
            override fun checkPermission(permission: String, pid: Int, uid: Int): Int = 0
            override fun registerComponentCallbacks(callbacks: ComponentCallbacks) {}
            override fun unregisterComponentCallbacks(callbacks: ComponentCallbacks) {}
        }
        return object : SkillContext { override val appContext: Context get() = context }
    }
}
