package com.example.myassistant.voice

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.service.AssistantRecognitionService
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Only run when the owner is present and has opted in. Never routes a transcript to a skill. */
@RunWith(AndroidJUnit4::class)
class MicReadyPhoneTest {
    @Test fun reports_ready_before_results_or_levels() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Requires owner-coordinated mic opt-in", args.getString("allowMicReadyProbe") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assertEquals("Jarvis needs its existing mic permission", PackageManager.PERMISSION_GRANTED,
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO))
        val locale = args.getString("lang", "en-IN") ?: "en-IN"
        val prefix = normalized(args.getString("expectedPrefix").orEmpty())
        val done = CountDownLatch(1)
        var recognizer: SpeechRecognizer? = null
        var requestedAt = 0L
        var readyCount = 0
        var earlyEvent = false
        var hasExpectedPrefix = false
        var recognized = false
        var errorCode = 0
        try {
            instrumentation.runOnMainSync {
                val client = SpeechRecognizer.createSpeechRecognizer(
                    context, ComponentName(context, AssistantRecognitionService::class.java),
                )
                recognizer = client
                client.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        readyCount++
                        instrumentation.sendStatus(2, Bundle().apply {
                            putLong("micReadyMs", SystemClock.elapsedRealtime() - requestedAt)
                        })
                    }

                    override fun onBeginningOfSpeech() {
                        earlyEvent = earlyEvent || readyCount == 0
                    }

                    override fun onRmsChanged(rmsdB: Float) {
                        earlyEvent = earlyEvent || readyCount == 0
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        earlyEvent = earlyEvent || readyCount == 0
                    }

                    override fun onResults(results: Bundle?) {
                        earlyEvent = earlyEvent || readyCount == 0
                        val text = normalized(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull().orEmpty())
                        recognized = text.isNotEmpty()
                        hasExpectedPrefix = text == prefix || text.startsWith("$prefix ")
                        done.countDown()
                    }

                    override fun onError(error: Int) {
                        errorCode = error
                        done.countDown()
                    }

                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                requestedAt = SystemClock.elapsedRealtime()
                client.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                })
            }
            assertTrue("No terminal callback from the recognition service", done.await(40, TimeUnit.SECONDS))
            assertEquals("Ready cue count (Android error $errorCode)", 1, readyCount)
            assertTrue("Received a speech callback before ready", !earlyEvent)
            if (prefix.isNotEmpty()) {
                assertTrue("No recognized speech (Android error $errorCode)", recognized)
                assertTrue("Expected opening words were not preserved", hasExpectedPrefix)
            }
        } finally {
            recognizer?.let { client ->
                instrumentation.runOnMainSync {
                    client.cancel()
                    client.destroy()
                }
            }
        }
    }

    private fun normalized(text: String): String =
        text.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}\\p{M}]+"), " ").trim()
}
