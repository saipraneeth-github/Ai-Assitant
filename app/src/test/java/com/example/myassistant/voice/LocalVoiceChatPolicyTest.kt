package com.example.myassistant.voice

import com.example.myassistant.core.SpeechPreferences
import com.example.myassistant.core.SpeechRequest
import java.util.Locale
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalVoiceChatPolicyTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun selected_indic_path_pins_language_and_dedicated_model() {
        for (tag in listOf("te-IN", "or-IN", "hi-IN")) {
            val planned = LocalVoiceChatPolicy.requestFor(SpeechPreferences(localVoicePreview = true), Locale.forLanguageTag(tag)) { lang, model ->
                assertEquals(tag, lang)
                assertEquals(LocalVoiceChatModel.INDIC_DEDICATED, model)
                true
            }
            assertNotNull(planned)
            assertEquals(tag, planned?.languageCode)
            assertTrue(checkNotNull(planned).preferOffline)
        }
    }

    @Test fun default_dictation_missing_pack_and_unlisted_locales_do_not_start_preview() {
        val telugu = Locale.forLanguageTag("te-IN")
        val optIn = SpeechPreferences(localVoicePreview = true)
        assertNull(LocalVoiceChatPolicy.requestFor(SpeechPreferences(), telugu) { _, _ -> error("Must not probe") })
        assertNull(LocalVoiceChatPolicy.requestFor(optIn.copy(stitchDictation = true), telugu) { _, _ -> error("Must not probe") })
        assertNull(LocalVoiceChatPolicy.requestFor(optIn, Locale.forLanguageTag("ta-IN")) { _, _ -> error("Must not probe") })
        assertNull(LocalVoiceChatPolicy.requestFor(optIn, telugu) { _, model -> model == LocalVoiceChatModel.ENGLISH_GENERAL })
        val english = LocalVoiceChatPolicy.requestFor(optIn, Locale.forLanguageTag("en-IN")) { _, model ->
            model == LocalVoiceChatModel.ENGLISH_GENERAL
        }
        assertEquals("en-IN", english?.languageCode)
        assertEquals(2080, english?.silenceDurationMs)
    }

    @Test fun missing_dedicated_pack_does_not_submit_a_generic_transcript() = runTest {
        var decodes = 0
        val fallback = object : OfflineAsrBackend {
            override val name = "generic-fixture"
            override fun supports(languageCode: String) = true
            override suspend fun transcribe(samples16k: ShortArray, request: SpeechRequest): String {
                decodes++
                return "A generic transcript that must not be used"
            }
        }
        val engine = OfflineAsrEngine(tmp.root, listOf(fallback))
        val pcm = ShortArray(16_000) { if (it % 2 == 0) 1_000 else -1_000 }
        assertTrue(engine.hasModelFor("te-IN"))
        assertEquals(false, engine.hasLocalVoiceChatModel("te-IN", LocalVoiceChatModel.INDIC_DEDICATED))
        assertNull(engine.transcribeLocalVoiceChat(pcm, SpeechRequest(languageCode = "te-IN")))
        assertEquals(0, decodes)
        assertNotNull(engine.transcribeLocalVoiceChat(pcm, SpeechRequest(languageCode = "en-IN")))
        assertEquals(1, decodes)
    }
}
