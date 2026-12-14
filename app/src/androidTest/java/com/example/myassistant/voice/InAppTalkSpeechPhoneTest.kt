package com.example.myassistant.voice

import android.os.Bundle
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.BuildConfig
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.SttEngine
import com.example.myassistant.core.SttResult
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Runs the Talk button's installed speech binding without the orchestrator or any dispatch. */
@RunWith(AndroidJUnit4::class)
class InAppTalkSpeechPhoneTest {
    @Test
    fun scores_synthetic_speech_through_the_talk_binding() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(BuildConfig.DEBUG && args.getString("allowInAppTalkProbe") == "true")
        val onset = normalize(args.getString("expectedOnset").orEmpty())
        val detail = normalize(args.getString("expectedDetail").orEmpty())
        val reference = normalize(args.getString("expectedFull").orEmpty())
        require(onset.isNotEmpty() && onset.length <= 100 && detail.length <= 100 && reference.length <= 240)
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val container = app.container
        // Bind the exact existing engine without an app rebuild or a public diagnostic endpoint.
        val field = container.javaClass.getDeclaredField("previewAssistantSpeech\$delegate")
        field.isAccessible = true
        val engine = (field.get(container) as Lazy<*>).value as SttEngine
        val inst = InstrumentationRegistry.getInstrumentation()
        fun report(key: String, value: String) = inst.sendStatus(2, Bundle().apply { putString(key, value) })
        val levels = AtomicInteger()
        val partials = AtomicInteger()
        val peak = AtomicInteger()
        val startedAt = SystemClock.elapsedRealtime()
        val result = withTimeoutOrNull(50_000L) {
            withContext(Dispatchers.Main.immediate) {
                report("tap_probe_armed", "true")
                engine.listen(
                    onPartial = { text -> if (text.isNotBlank()) partials.incrementAndGet() },
                    onRmsChanged = { level ->
                        peak.accumulateAndGet((level.coerceIn(0f, 1f) * 100).toInt()) { a, b -> maxOf(a, b) }
                        if (levels.incrementAndGet() == 1) {
                            report("tap_probe_first_level_ms", (SystemClock.elapsedRealtime() - startedAt).toString())
                        }
                    },
                )
            }
        }
        val spoken = normalize((result as? SttResult.Text)?.text.orEmpty())
        val onsetMatches = spoken == onset || spoken.startsWith(onset + " ")
        val row = JSONObject()
            .put("has_text", spoken.isNotEmpty()).put("opening", onsetMatches)
            .put("detail", detail.isNotEmpty() && spoken.contains(detail))
            .put("full_exact", reference.isNotEmpty() && spoken == reference)
            .put("veto", listOf("do not play", "dont play", "don t play").any { spoken.contains(it) })
            .put("levels", levels.get()).put("level_peak_percent", peak.get()).put("partials", partials.get())
            .put("elapsed_ms", SystemClock.elapsedRealtime() - startedAt)
            .put("failure", (result as? SttResult.Failure)?.reason?.name ?: if (result == null) "TEST_TIMEOUT" else "")
        report("in_app_talk_score", row.toString())
    }

    private fun normalize(text: String) = text.lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}\\p{M}]+"), " ").trim()
}

