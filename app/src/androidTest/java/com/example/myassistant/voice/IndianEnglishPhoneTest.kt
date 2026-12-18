package com.example.myassistant.voice

import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.*
import com.example.myassistant.skills.OfflineAnswer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Uses synthetic prompts only. Never opens the microphone, speakers, chat history or web. */
class IndianEnglishPhoneTest {
    private val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
    private fun enabled() = assumeTrue(InstrumentationRegistry.getArguments().getString("testIndianEnglish") == "true")

    @Test fun offlineAnswers() = runBlocking<Unit> {
        enabled()
        val manager = app.container.modelManager
        val ctx = object : SkillContext { override val appContext = app }
        val local = OfflineAnswer(manager.llm, lookupsEnabled = { false }, lookup = { _, _ -> error("Unexpected web") })
        try {
            val definition = local.answer(ctx, Utterance("What does it mean to prepone a meeting?"))
            assertEquals(AnswerOrigin.GEMMA, definition.origin)
            assertTrue("Expected an earlier time", Regex("(?i)earlier|sooner|advance|forward").containsMatchIn(definition.display))
            val amount = local.answer(ctx, Utterance("How many rupees are in one lakh? Answer in digits."))
            assertEquals(AnswerOrigin.GEMMA, amount.origin)
            assertTrue("Expected one lakh", "100000" in amount.display.replace(",", ""))
            assertFalse("Unrelated topic", amount.display.contains("meeting", true))
        } finally {
            manager.llm.unload()
        }
    }

    @Test fun indianEnglishDecoder() = runBlocking<Unit> {
        enabled()
        val offline = OfflineAsrEngine(app.filesDir)
        val request = SpeechRequest(languageCode = "en-IN", preferOffline = true)
        val speech = IndianEnglishSpeech()
        val samples = mutableListOf<Short>()
        val voice = IndicVoiceEngine(app.filesDir.resolve("voices")) { audio, rate ->
            require(rate == 24_000)
            val boosted = amplifySpeechPcm(audio)
            for (i in 0 until boosted.size - 2 step 3) {
                samples += ((2 * boosted[i] + boosted[i + 1]) / 3).toShort()
                samples += ((2 * boosted[i + 2] + boosted[i + 1]) / 3).toShort()
            }
            true
        }
        val prompts = listOf(
            "What is the weather in Hyderabad today?" to listOf("weather", "hyderabad"),
            "How many rupees are there in one lakh?" to listOf("rupee", "lakh"),
            "Who won the second O D I between India and Sri Lanka?" to listOf("who won", "odi", "india", "sri lanka"),
        )
        var before = 0
        var after = 0
        for ((index, fixture) in prompts.withIndex()) {
            samples.clear()
            assertTrue("Synthetic voice unavailable", voice.speak(fixture.first, "en"))
            val audio = ShortArray(samples.size + 8_000)
            samples.toShortArray().copyInto(audio, 2_400)
            val decoded = offline.transcribeLocalVoiceChat(audio, request).orEmpty()
            val corrected = speech.repair(Orchestrator.voiceCommand(decoded))
            val rawHits = fixture.second.count { it in Utterance(decoded).text }
            val hits = fixture.second.count { it in Utterance(corrected).text }
            if (index == 1) {
                val terms = Utterance(decoded).text.split(" ")
                val variant = listOf("lakh", "lack", "lac", "luck", "lock", "lark", "lak", "lacks", "laakh", "log", "lot", "lag", "lax").indexOf(terms.last())
                Log.i("IndianEnglishQA", "currency=${terms.any { it.startsWith("rupee") }} variant=$variant words=${terms.size}")
            }
            before += rawHits
            after += hits
            Log.i("IndianEnglishQA", "fixture=$index raw=$rawHits corrected=$hits total=${fixture.second.size}")
        }
        assertTrue("Lost terms after processing", after >= before)
        assertEquals("Expected all key terms", 8, after)
    }
}
