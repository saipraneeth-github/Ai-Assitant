package com.example.myassistant.voice

import android.content.Context
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.core.SpeechPreferences
import com.example.myassistant.data.SettingsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Does not edit the handset preferences, request permissions, or start microphone capture. */
@RunWith(AndroidJUnit4::class)
class PipelinePreviewPreferencePhoneTest {
    @Test
    fun fresh_speech_preferences_keep_preview_off_and_preserve_an_explicit_choice() {
        val defaults = SpeechPreferences()
        assertFalse("The default speech preferences must use the legacy path", defaults.normalized().localVoicePreview)
        assertTrue("Normalization must preserve opting in", defaults.copy(localVoicePreview = true).normalized().localVoicePreview)
        assertFalse("Normalization must preserve opting out", defaults.copy(localVoicePreview = false).normalized().localVoicePreview)
    }

    @Test
    fun reports_only_the_saved_preview_mode_without_changing_it() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val enabled = withTimeout(5_000L) {
            SettingsStore(context).speechPreferences.first().localVoicePreview
        }
        val status = Bundle().apply {
            putString("stream", "\nPIPELINE_PREVIEW_PREFERENCE local_voice_preview=$enabled\n")
        }
        InstrumentationRegistry.getInstrumentation().sendStatus(2, status)
    }
}
