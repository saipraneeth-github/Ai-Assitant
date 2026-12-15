package com.example.myassistant.voice

import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.BuildConfig
import com.example.myassistant.core.SpeechRequest
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Isolated local recognition only. No action router, microphone or transcript output. */
class MixedSpeechPhoneTest {
    @Test fun compareTeluguWithEnglishTail() = runBlocking<Unit> {
        val inst = InstrumentationRegistry.getInstrumentation()
        assumeTrue(BuildConfig.DEBUG && inst.targetContext.packageName == "com.example.myassistant.englishqa")
        assumeTrue(InstrumentationRegistry.getArguments().getString("mixedFixture") == "1")
        val dir = inst.targetContext.cacheDir.resolve("mixed-qa")
        fun read(name: String): ShortArray {
            val file = dir.resolve(name)
            require(file.length() in 3200L..320000L && file.length() % 2 == 0L)
            val samples = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            return ShortArray(samples.remaining()).also { samples.get(it) }
        }
        val backend = IndicConformerOnnxBackend(dir)
        val request = SpeechRequest(languageCode = "te-IN", preferOffline = true)
        assertTrue(backend.supports(request.languageCode))
        val te = read("te.pcm")
        fun containsTelugu(text: String) = "రహస్య" in text && "సమయం" in text
        assertTrue("Telugu control failed", containsTelugu(backend.transcribeChecked(te, request).orEmpty()))
        val clip = te + ShortArray(3200) + read("en.pcm")
        val mixed = backend.transcribeChecked(clip, request).orEmpty()
        fun containsEnglish(text: String) = ("open" in text.lowercase() || "ఓపెన్" in text) &&
            ("settings" in text.lowercase() || "సెట్టింగ" in text)
        inst.sendStatus(2, Bundle().apply {
            putBoolean("telugu_retained", containsTelugu(mixed))
            putBoolean("english_retained", containsEnglish(mixed))
        })
        if (InstrumentationRegistry.getArguments().getString("compareSplit") != "1") {
            assertTrue("Mixed clip lost part of the request", containsTelugu(mixed) && containsEnglish(mixed))
            return@runBlocking
        }

        // Experimental known language order, unknown boundary. Never route either hypothesis.
        val split = longestPause(clip)
        assertTrue("No safe phrase boundary", split > 0)
        val head = clip.copyOfRange(0, split)
        val tail = clip.copyOfRange(split, clip.size)
        try {
            val first = backend.transcribeChecked(head, request).orEmpty()
            val second = OfflineAsrEngine(inst.targetContext.filesDir)
                .transcribeUniformEnglishFallback(tail, SpeechRequest(languageCode = "en", preferOffline = true))
                .orEmpty()
            inst.sendStatus(2, Bundle().apply {
                putBoolean("split_telugu_retained", containsTelugu(first))
                putBoolean("split_english_retained", containsEnglish(second))
            })
            assertTrue("Segmented Telugu failed", containsTelugu(first))
            assertTrue("Segmented English failed", containsEnglish(second))
        } finally {
            head.fill(0)
            tail.fill(0)
            clip.fill(0)
        }
    }

    private fun longestPause(samples: ShortArray): Int {
        val frame = 320 // 20 ms
        var quiet = 0
        var longest = 0
        var split = -1
        for (offset in 8000 until samples.size - 8000 step frame) {
            if ((offset until offset + frame).any { kotlin.math.abs(samples[it].toInt()) > 100 }) {
                quiet = 0
            } else {
                quiet += frame
                if (quiet >= 2560 && quiet > longest) {
                    longest = quiet
                    split = offset + frame - quiet / 2
                }
            }
        }
        return split
    }
}
