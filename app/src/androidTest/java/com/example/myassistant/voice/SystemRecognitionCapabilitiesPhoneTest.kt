package com.example.myassistant.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Passive capability probe, not an accuracy or microphone test. It never starts a recognition
 * session, calls a remote recognizer, or requests language downloads. In particular, a service
 * may ignore EXTRA_AUDIO_SOURCE and use the microphone instead; support here does not prove
 * that the installed service honors that extra.
 */
@SdkSuppress(minSdkVersion = 33)
@RunWith(AndroidJUnit4::class)
class SystemRecognitionCapabilitiesPhoneTest {
    @Test
    fun reports_on_device_support_for_english_locales_without_listening() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        for (locale in listOf("en-IN", "en-US", "en-GB")) {
            val state = probe(context, locale)
            val status = Bundle().apply {
                putString("stream", "\nSYSTEM_ASR_CAPABILITY locale=$locale result=$state\n")
            }
            instrumentation.sendStatus(2, status) // Diagnostic output, not a recognition result.
        }
    }

    private fun probe(context: Context, locale: String): String {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val result = AtomicReference<String>()
        val ready = CountDownLatch(1)
        var recognizer: SpeechRecognizer? = null
        fun complete(state: String) {
            if (result.compareAndSet(null, state)) ready.countDown()
        }

        try {
            instrumentation.runOnMainSync {
                if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                    complete("on_device_service_unavailable")
                    return@runOnMainSync
                }
                try {
                    val created = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                    recognizer = created
                    val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale)
                        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    created.checkRecognitionSupport(request, context.mainExecutor, object : RecognitionSupportCallback {
                        override fun onSupportResult(support: RecognitionSupport) {
                            complete(classify(locale, support))
                        }

                        override fun onError(error: Int) {
                            complete(when (error) {
                                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "not_installed_on_device"
                                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "locale_not_supported"
                                SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT -> "service_does_not_report_support"
                                else -> "support_query_error_$error"
                            })
                        }
                    })
                } catch (_: RuntimeException) {
                    complete("support_query_failed")
                }
            }
            return if (ready.await(5, TimeUnit.SECONDS)) checkNotNull(result.get()) else "support_query_timed_out"
        } finally {
            instrumentation.runOnMainSync { recognizer?.destroy() }
        }
    }

    private fun classify(locale: String, support: RecognitionSupport): String {
        fun List<String>.includes(tag: String) = any { it.replace('_', '-').equals(tag, ignoreCase = true) }

        return when {
            support.installedOnDeviceLanguages.includes(locale) -> "installed_on_device"
            support.pendingOnDeviceLanguages.includes(locale) -> "not_installed_download_pending"
            support.supportedOnDeviceLanguages.includes(locale) -> "not_installed_download_available"
            support.onlineLanguages.includes(locale) -> "reported_online_only_not_tested"
            support.installedOnDeviceLanguages.includes("en") -> "generic_en_installed_exact_locale_not_reported"
            else -> "not_reported_for_exact_locale"
        }
    }
}
