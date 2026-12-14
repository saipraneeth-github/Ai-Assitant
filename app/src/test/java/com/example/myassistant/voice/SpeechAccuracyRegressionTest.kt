package com.example.myassistant.voice

import com.example.myassistant.core.AsrMode
import com.example.myassistant.core.SpeechRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechAccuracyRegressionTest {
    @Test
    fun `specialized recognizer preserves names only for an agreeing command`() {
        assertEquals("Call Amma", OfflineAsrEngine.preserveCommandTranscript("call mother", "Call Amma"))
        assertEquals("call mother", OfflineAsrEngine.preserveCommandTranscript("call mother", "open maps"))
        assertEquals("where is my phone", OfflineAsrEngine.preserveCommandTranscript("where is my phone", "call Mo"))
        assertEquals("call 5550100", OfflineAsrEngine.preserveCommandTranscript("call 5550100", "call Mo"))
        assertEquals("open maps", OfflineAsrEngine.preserveCommandTranscript("open maps", "open camera"))
    }

    @Test
    fun `short whispered fallback gets context and bounded gain without changing the recording`() {
        val samples = ShortArray(8_000) { if (it % 2 == 0) 600 else -600 }
        val prepared = prepareWhisperWaveform(samples)
        assertEquals(8_000 + 2_560 + 5_120, prepared.size)
        assertTrue(prepared.take(2_560).all { it == 0.toShort() })
        assertTrue(prepared.drop(10_560).all { it == 0.toShort() })
        assertTrue(prepared[2_560].toInt() in 601..1800)
        assertEquals(600, samples[0].toInt())
        val silence = ShortArray(8_000)
        assertSame(silence, prepareWhisperWaveform(silence))
    }

    @Test
    fun `short Tiny retry uses the original PCM only after an unusable decode`() = runBlocking {
        val english = SpeechRequest(languageCode = "en-IN")
        val pcm = ShortArray(24_000) { if (it % 2 == 0) 600 else -600 }
        val tails = mutableListOf<Int?>()
        val result = decodeWhisperTurn(pcm, english, "tiny", nowMs = { 0L }) { input, tail ->
            tails += tail
            if (tail == null) {
                assertSame(pcm, input)
                "a place a place a place"
            } else {
                assertSame(pcm, input)
                "Set a timer for five minutes"
            }
        }
        assertEquals(listOf(null, 100), tails)
        assertEquals("Set a timer for five minutes", result)
    }

    @Test
    fun short_tiny_keeps_a_valid_original_clip_without_synthetic_padding() = runBlocking {
        val pcm = ShortArray(22_400) { if (it % 2 == 0) 900 else -900 }
        var calls = 0
        val text = decodeWhisperTurn(pcm, SpeechRequest(languageCode = "en-IN"), "tiny", { 0L }) { input, tail ->
            calls++
            assertSame(pcm, input)
            assertEquals(null, tail)
            "Resume music"
        }
        assertEquals("Resume music", text)
        assertEquals(1, calls)
    }

    @Test
    fun `short tail retry does not override useful output or run outside its request scope`() = runBlocking {
        val english = SpeechRequest(languageCode = "en-IN")
        val pcm = ShortArray(24_000) { if (it % 2 == 0) 600 else -600 }
        val noise = "a place a place a place"
        suspend fun assertNoRetry(samples: ShortArray, request: SpeechRequest, model: String, first: String) {
            var calls = 0
            assertEquals(first, decodeWhisperTurn(samples, request, model, nowMs = { 0L }) { _, tail ->
                assertEquals(null, tail)
                calls++
                first
            })
            assertEquals(1, calls)
        }
        assertNoRetry(pcm, english, "tiny", "Read my shopping list")
        assertNoRetry(pcm, english, "base", noise)
        assertNoRetry(pcm, english.copy(confirmation = true), "tiny", noise)
        assertNoRetry(pcm, english.copy(mode = AsrMode.TRANSLATE), "tiny", noise)
        assertNoRetry(pcm, english.copy(mode = AsrMode.TRANSCRIBE), "tiny", noise)
        assertNoRetry(pcm, english.copy(languageCode = "auto"), "tiny", noise)
        assertNoRetry(pcm, english.copy(languageCode = "hi-IN"), "tiny", noise)
        assertNoRetry(ShortArray(50_000) { 800 }, english, "tiny", noise)
        assertNoRetry(ShortArray(24_000), english, "tiny", noise)
    }

    @Test
    fun `short tail retry keeps guardrails on elapsed time cancellation and bad output`() = runBlocking {
        val english = SpeechRequest(languageCode = "en-IN")
        val pcm = ShortArray(24_000) { if (it % 2 == 0) 600 else -600 }
        val noise = "a place a place a place"
        var now = 0L
        assertEquals(noise, decodeWhisperTurn(pcm, english, "tiny", { now }) { _, tail ->
            assertEquals(null, tail)
            now = 1_300L
            noise
        })

        now = 0L
        assertEquals(noise, decodeWhisperTurn(pcm, english, "tiny", { now }) { _, tail ->
            if (tail == null) noise else {
                now = 2_600L
                "Set a timer for five minutes"
            }
        })
        assertEquals(noise, decodeWhisperTurn(pcm, english, "tiny", { 0L }) { _, tail ->
            if (tail == null) noise else "[Music]"
        })

        var cancelled = false
        try {
            decodeWhisperTurn(pcm, english, "tiny", { 0L }) { _, tail ->
                assertEquals(null, tail)
                throw CancellationException("test")
            }
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }

    @Test
    fun `only a close real alternative with the same arithmetic repairs a bad lead-in`() {
        val malformed = "wattage 7 times 8"
        val correct = "What is seven times eight?"
        assertEquals(correct, bestRecognitionTranscript(listOf(malformed, correct), floatArrayOf(0.84f, 0.80f), true))
        assertEquals(malformed, bestRecognitionTranscript(listOf(malformed, "What is 7 times 9?"), floatArrayOf(0.84f, 0.80f), true))
        assertEquals(malformed, bestRecognitionTranscript(listOf(malformed, correct), floatArrayOf(0.84f, 0.61f), true))
        assertEquals(malformed, bestRecognitionTranscript(listOf(malformed, correct), floatArrayOf(0.84f, 0.80f), false))
        assertEquals(malformed, bestRecognitionTranscript(listOf(malformed, correct), null, true))
        val other = "voltage 3 plus 4"
        assertEquals("How much is three plus four?", bestRecognitionTranscript(
            listOf(other, "How much is three plus four?"), floatArrayOf(0.84f, 0.80f), true,
        ))
    }
}
