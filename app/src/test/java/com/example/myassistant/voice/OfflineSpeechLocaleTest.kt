package com.example.myassistant.voice

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineSpeechLocaleTest {
    @Test
    fun american_english_can_be_tried_when_a_regional_english_pack_is_missing() {
        assertEquals(Locale.US, offlineEnglishFallback(Locale.forLanguageTag("en-IN")))
        assertNull(offlineEnglishFallback(Locale.US))
        assertNull(offlineEnglishFallback(Locale.forLanguageTag("te-IN")))
        assertEquals(
            Locale.UK,
            alternativeSpeechLocale(Locale.forLanguageTag("en-IN"), listOf("en-US", "en-GB", "te-IN"), Locale.US),
        )
    }

    @Test fun uses_the_installed_english_dialect() {
        assertEquals(
            Locale.US,
            alternativeSpeechLocale(Locale.forLanguageTag("en-IN"), listOf("hi-IN", "en-IN", "en-US")),
        )
    }

    @Test fun does_not_switch_to_another_language() {
        assertNull(alternativeSpeechLocale(Locale.forLanguageTag("en-IN"), listOf("hi-IN", "te-IN")))
    }
}
