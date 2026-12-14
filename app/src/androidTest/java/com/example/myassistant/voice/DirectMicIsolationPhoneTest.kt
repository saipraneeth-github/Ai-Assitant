package com.example.myassistant.voice

import android.os.Bundle
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.BuildConfig
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.SpeechRequest
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in synthetic-only probe. No microphone, commands, network, or transcript output. */
@RunWith(AndroidJUnit4::class)
class DirectMicIsolationPhoneTest {
    @Test
    fun compares_whole_pcm_and_production_style_vad_on_identical_fixtures() = runBlocking {
        val inst = InstrumentationRegistry.getInstrumentation()
        assumeTrue(BuildConfig.DEBUG && InstrumentationRegistry.getArguments().getString("runDirectMicIsolation") == "true")
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val work = app.cacheDir.resolve("direct-mic-isolation-v1")
        val offline = OfflineAsrEngine(app.filesDir)
        val request = SpeechRequest(languageCode = "en-IN", preferOffline = true)
        assertTrue("Install an English offline model before running the diagnostic", offline.hasModelFor(request.languageCode))
        withContext(Dispatchers.IO) {
            for (case in cases) {
                val source = if (case.id == "silence") ShortArray(32_000) else {
                    val file = work.resolve(case.id + ".pcm")
                    require(file.isFile && file.length() in 3200L..384000L && file.length() % 2L == 0L) {
                        "Missing or malformed synthetic fixture: " + case.id
                    }
                    val data = file.readBytes()
                    try {
                        val input = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                        ShortArray(data.size / 2) { input.short }
                    } finally {
                        data.fill(0)
                    }
                }
                try {
                    for (arm in listOf("whole_pcm", "silero", "boost_then_silero")) {
                        val selected = if (arm == "whole_pcm") source else endpoint(app, source, request, arm == "boost_then_silero")
                        val mark = SystemClock.elapsedRealtime()
                        try {
                            val decoded = selected?.let { offline.transcribe(it, request) }
                            val text = normalize(decoded.orEmpty())
                            val row = JSONObject()
                                .put("clip", case.id).put("arm", arm).put("samples", selected?.size ?: 0)
                                .put("decode_ms", SystemClock.elapsedRealtime() - mark)
                                .put("has_text", text.isNotEmpty())
                                .put("onset", text == case.onset || text.startsWith(case.onset + " "))
                                .put("detail", case.details.any { text.contains(it) })
                                .put("veto", listOf("do not play", "don t play", "dont play").any { text.contains(it) })
                                .put("full_exact", case.reference.isNotEmpty() && text == case.reference)
                            inst.sendStatus(2, Bundle().apply { putString("direct_mic_isolation", row.toString()) })
                            if (case.id == "silence") assertTrue("Silence must not produce text", text.isEmpty())
                        } finally {
                            if (selected !== source) selected?.fill(0)
                        }
                    }
                } finally {
                    source.fill(0)
                }
            }
        }
    }

    // Mirror UnifiedSpeechEngine's non-confirmation Tier 2 endpoint settings on fixture frames.
    // The capture path itself (device source, route, focus and hardware effects) is bypassed.
    private fun endpoint(app: MyAssistantApp, src: ShortArray, req: SpeechRequest, boost: Boolean): ShortArray? {
        val frameSize = AudioCaptureManager.DEFAULT_FRAME_SAMPLES
        OnnxSileroVadScorer.openOrFallback(app.filesDir, app.assets).use { scorer ->
            check(scorer.isSileroOnnx) { "Silero must be available; an energy fallback is not comparable" }
            val vad = VadSegmenter(
                scorer, speechThreshold = 0.45f, silenceDurationMs = req.silenceDurationMs,
                minSpeechDurationMs = 160, startTimeoutMs = req.startTimeoutMs, maxUtteranceMs = req.maxUtteranceMs,
            )
            try {
                // 192 ms of known leading silence and enough silence to close a detected segment.
                val lead = 6 * frameSize
                val maxSamples = maxOf(lead + src.size + 32_000, req.startTimeoutMs * 16 + frameSize)
                for (base in 0 until maxSamples step frameSize) {
                    val frame = ShortArray(frameSize) { src.getOrElse(base + it - lead) { 0 } }
                    val input = if (boost) AudioCaptureManager.boostLowLevelSpeech(frame) else frame
                    when (val step = vad.process(input, gated = false)) {
                        is VadSegmenter.Decision.SpeechEnd -> return step.utterancePcm
                        VadSegmenter.Decision.StartTimeout -> return null
                        else -> Unit
                    }
                }
                return null
            } finally {
                vad.reset()
            }
        }
    }

    private fun normalize(text: String) = text.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    private data class Case(val id: String, val onset: String, val details: List<String>, val reference: String = "")
    private val cases = listOf(
        Case("fresh-question-dry", "why does a cricket", listOf("warm evening"),
            "why does a cricket chirp faster on a warm evening"),
        Case("fresh-question-room", "why does a cricket", listOf("warm evening"),
            "why does a cricket chirp faster on a warm evening"),
        Case("new-question-dry", "why does a compass needle move", listOf("near a magnet"),
            "why does a compass needle move when it is held near a magnet"),
        Case("indian-name-dry", "search for", listOf("ravi shankar", "ravishankar"),
            "search for raga jog by ravi shankar in open tune prototype but do not play it"),
        Case("silence", "", emptyList()),
    )
}

