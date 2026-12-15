package com.example.myassistant.llm

import android.content.Intent
import android.os.Bundle
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.ui.MainActivity
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Diagnostic only. The APK under test uses its installed local model.
 * The only prompts are fixed fictional fixtures. Nothing uses the microphone or user text.
 */
@RunWith(AndroidJUnit4::class)
class OdiaRawFidelityPhoneTest {
    @Test
    fun compareRawAndValidatedSyntheticTranslations(): Unit = runBlocking {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val model = app.container.modelManager
        assertTrue("The local translation model must already be installed", model.isInstalled(model.active))
        val live = model.llm
        val activity = inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun emit(key: String, text: String) {
            val encoded = Base64.encodeToString(text.take(900).toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            inst.sendStatus(2, Bundle().apply { putString("qa_${key}_b64", encoded) })
        }

        try {
            val fare = "ପୁରୀ ଯିବାକୁ ଟିକେଟ୍ ଦାମ ୨୫୦ ଟଙ୍କା।"
            val quantity = "ମୋତେ ଦୁଇଟି ଟିକେଟ୍ ଦରକାର।"
            val direction = "ମୁଁ ବାମକୁ ଯିବି ନାହିଁ।"
            var attempts = 0
            val tapped = object : LlmEngine by live {
                override suspend fun generate(prompt: String, maxTokens: Int): String {
                    val index = ++attempts
                    emit("baseline_attempt_$index", "started")
                    val raw = live.generate(prompt, maxTokens)
                    emit("baseline_raw_$index", raw)
                    return raw
                }
            }
            val baseline = withTimeoutOrNull(65_000) {
                LocalTranslator(tapped, { true }).translate(fare, InterpreterLanguage.ODIA, InterpreterLanguage.ENGLISH)
            }
            emit("baseline_validated", when (baseline) {
                is Translation.Ok -> "Ok: ${baseline.text}"
                null -> "Diagnostic timed out"
                else -> baseline.toString()
            })

            suspend fun probe(id: String, source: String, anchors: String) {
                emit("${id}_phase", "started")
                val prompt = """
                    Translate this Odia sentence into one plain English sentence. Translate, do not summarize or explain.
                    Keep every explicit item, quantity, place, direction, and negative phrase.
                    Literal English terms to keep from this sentence: $anchors
                    Odia: $source
                    English:
                """.trimIndent()
                val raw = withTimeoutOrNull(24_000) {
                    if (!live.isLoaded) live.load()
                    live.generate(prompt, maxTokens = 96)
                }
                emit("${id}_raw", raw ?: "[probe timed out]")
            }
            if (baseline != null && baseline !is Translation.Timeout) {
                probe("fare", fare, "ticket, Puri, 250 rupees")
                probe("quantity", quantity, "need, two tickets")
                probe("direction", direction, "will not, go left")
            }
        } finally {
            inst.runOnMainSync { activity.finish() }
            // The instrumentation process owns this generation; do not force native teardown here.
        }
    }
}
