package com.example.myassistant.voice

import com.example.myassistant.core.AsrMode
import com.example.myassistant.core.SpeechRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineAsrHallucinationTest {

    @Test
    fun english_specialist_is_preferred_only_for_short_exact_english_voice_turns() {
        val normal = SpeechRequest(languageCode = "en-IN", mode = AsrMode.CODEMIX)
        fun preferred(request: SpeechRequest, ms: Long = 3_200, skip: Boolean = false) =
            OfflineAsrEngine.prefersEnglishSpeechModel(request, ms, skip)

        assertTrue(preferred(normal))
        assertTrue(preferred(normal.copy(languageCode = "EN_us")))
        assertFalse(preferred(normal, ms = 14_000))
        assertFalse(preferred(normal, skip = true))
        assertFalse(preferred(normal.copy(confirmation = true)))
        assertFalse(preferred(normal.copy(mode = AsrMode.TRANSLATE)))
        assertFalse(preferred(normal.copy(languageCode = "auto")))
        assertFalse(preferred(normal.copy(languageCode = "te-IN")))
    }

    @Test
    fun `rejects silent or near-floor PCM clips before offline ASR decoding`() {
        val silent = ShortArray(8_000) { 0 }
        val quietHiss = ShortArray(8_000) { if (it % 2 == 0) 40 else -40 }
        val tooShort = ShortArray(800) { 5_000 }
        val normalSpeech = ShortArray(8_000) { if (it % 2 == 0) 2_500 else -2_500 }

        assertFalse(OfflineAsrEngine.hasSufficientSpeechEnergy(silent))
        assertFalse(OfflineAsrEngine.hasSufficientSpeechEnergy(quietHiss))
        assertFalse(OfflineAsrEngine.hasSufficientSpeechEnergy(tooShort))
        assertTrue(OfflineAsrEngine.hasSufficientSpeechEnergy(normalSpeech))
    }

    @Test
    fun `filters known Whisper and Moonshine phantom hallucinations on short clips`() {
        assertNull(OfflineAsrEngine.sanitizeTranscript("Thank you.", "en-IN", durationMs = 1_200L))
        assertNull(OfflineAsrEngine.sanitizeTranscript("Thanks for watching!", "en-US", durationMs = 1_500L))
        assertNull(OfflineAsrEngine.sanitizeTranscript("[BLANK_AUDIO]", "en-IN", durationMs = 1_000L))
        assertNull(OfflineAsrEngine.sanitizeTranscript("(Music)", "en-IN", durationMs = 1_000L))
        assertNull(OfflineAsrEngine.sanitizeTranscript("Subtitles by the Amara.org community", "en-IN", durationMs = 4_000L))
    }

    @Test
    fun `rejects repetition loops and non-Latin gibberish when English is requested`() {
        assertNull(OfflineAsrEngine.sanitizeTranscript("you you you", "en-IN", durationMs = 3_000L))
        assertNull(OfflineAsrEngine.sanitizeTranscript("the end the end the end", "en-IN", durationMs = 3_000L))
        assertNull(OfflineAsrEngine.sanitizeTranscript("ご視聴ありがとうございました", "en-IN", durationMs = 3_000L))
    }

    @Test
    fun `preserves genuine user commands and short yes-no confirmations`() {
        assertEquals(
            "Set a timer for 10 minutes",
            OfflineAsrEngine.sanitizeTranscript("Set a timer for 10 minutes", "en-IN", durationMs = 2_100L),
        )
        assertEquals(
            "What is on my shopping list",
            OfflineAsrEngine.sanitizeTranscript("(cough) What is on my shopping list", "en-IN", durationMs = 2_000L),
        )
        assertEquals(
            "yes",
            OfflineAsrEngine.sanitizeTranscript("yes", "en-IN", durationMs = 700L, confirmation = true),
        )
    }
}
