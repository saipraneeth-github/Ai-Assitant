package com.example.myassistant.voice

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.SpeechRequest
import com.example.myassistant.core.CricketQuery
import com.example.myassistant.core.Orchestrator
import com.example.myassistant.core.SttResult
import com.example.myassistant.core.Utterance
import com.example.myassistant.skills.DeviceSkill
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opt-in native composition check for the Phase 1 preview. Replaces only Android mic capture with
 * the existing synthetic fixture; the controller, bundled VAD, and app-local model selector are real.
 * This does not obtain audio permissions, open the microphone, or execute the identified action.
 */
@RunWith(AndroidJUnit4::class)
class VoicePreviewOfflineFixturePhoneTest {
    @Test fun cricketFixtures() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testCricketAudio") == "true")
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val offline = OfflineAsrEngine(app.filesDir)
        val request = SpeechRequest(languageCode = "en-IN", preferOffline = true)
        val failed = mutableListOf<String>()
        for (kind in listOf("score", "winner", "award")) {
            val file = app.cacheDir.resolve("sa19_$kind.pcm")
            require(file.length() in 3200L..256000L)
            val data = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            val size = VoiceTurnController.FRAME_SAMPLES
            val sampleCount = data.remaining() / 2
            val audio = ShortArray(((sampleCount + size - 1) / size + 84) * size)
            repeat(sampleCount) { audio[6 * size + it] = data.short }
            val controller = VoiceTurnController(
                source = VoicePcmSource { _, onFrame ->
                    for (offset in audio.indices step size) {
                        val frame = audio.copyOfRange(offset, offset + size)
                        if (!onFrame(VoicePcmFrame(frame, rms = EnergyVadScorer.computeRawRms(frame)))) break
                    }
                },
                vadFactory = { OnnxSileroVadScorer.openOrFallback(app.filesDir, app.assets) },
                decoder = LocalVoiceTurnDecoder { turn, captured, _ ->
                    offline.transcribeLocalVoiceChat(captured, turn.speech)
                },
                conditionQuietTaps = true,
            )
            val mode = if (kind == "winner") VoiceCaptureMode.LIVE else VoiceCaptureMode.TAP
            val result = controller.listen(mode, request)
            val text = Utterance(Orchestrator.voiceCommand((result as? SttResult.Text)?.text.orEmpty())).text
            val pair = CricketQuery.teams(text).size == 2
            val second = CricketQuery.number(text) == 2 && CricketQuery.odi.containsMatchIn(text)
            val passed = when (kind) {
                "score" -> pair && "score" in text
                "winner" -> pair && second && "who won" in text
                else -> second && CricketQuery.matchAward.containsMatchIn(text)
            }
            if (!passed) failed += "$kind pair=$pair second=$second winner=${"who won" in text} award=${CricketQuery.matchAward.containsMatchIn(text)}"
        }
        assertTrue(failed.joinToString(), failed.isEmpty())
    }

    @Test
    fun nativeLocalPreviewRecognizesSyntheticOpenSettingsWithoutLaunchingIt() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("runVoicePreviewOfflineFixture") == "true")
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        if (InstrumentationRegistry.getArguments().getString("expectBundledEnglish") == "true") {
            val state = withTimeout(30_000) {
                app.container.englishPackState.first { it != EnglishPackState.CHECKING }
            }
            assertEquals(EnglishPackState.READY, state)
            val saved = app.container.settings.speechPreferences.first()
            assertTrue(saved.localVoicePreview)
            assertTrue(LocalVoiceChatPolicy.requestFor(saved, saved.locale(),
                OfflineAsrEngine(app.filesDir)::hasLocalVoiceChatModel) != null)
        }
        val fixture = app.cacheDir.resolve("english-open-test.pcm")
        val bytes = fixture.length()
        assertTrue(
            "Stage the known synthetic 16 kHz mono signed PCM fixture at cache/english-open-test.pcm",
            fixture.isFile && bytes in 3_200L..256_000L && bytes % 2L == 0L,
        )
        val data = ByteBuffer.wrap(fixture.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val pcm = ShortArray((bytes / 2).toInt()) { data.short }
        assertTrue("Synthetic fixture must contain speech energy", OfflineAsrEngine.hasSufficientSpeechEnergy(pcm))

        // Mirror AppContainer: the local model directory, VAD assets, and preview request settings
        // are production values. Only the source is synthetic, with zero-valued leading/trailing PCM.
        val offline = OfflineAsrEngine(app.filesDir)
        val request = SpeechRequest(
            languageCode = "en-IN",
            preferOffline = true,
            silenceDurationMs = 1_400,
            startTimeoutMs = 9_000,
            maxUtteranceMs = 25_000,
        )
        assertTrue("Install an English offline model in the app's real model directory", offline.hasModelFor(request.languageCode))
        val size = VoiceTurnController.FRAME_SAMPLES
        val leadingFrames = 6
        val audioFrames = (pcm.size + size - 1) / size
        val padded = ShortArray((leadingFrames + audioFrames + 64) * size)
        pcm.copyInto(padded, destinationOffset = leadingFrames * size)

        var sourceReleased = false
        var stoppedAtEndpoint = false
        var decodes = 0
        val controller = VoiceTurnController(
            source = VoicePcmSource { mode, onFrame ->
                assertEquals(VoiceCaptureMode.TAP, mode)
                try {
                    for (offset in padded.indices step size) {
                        val frame = padded.copyOfRange(offset, offset + size)
                        if (!onFrame(VoicePcmFrame(frame, rms = EnergyVadScorer.computeRawRms(frame)))) {
                            stoppedAtEndpoint = true
                            break
                        }
                    }
                } finally {
                    sourceReleased = true
                }
            },
            vadFactory = {
                OnnxSileroVadScorer.openOrFallback(app.filesDir, app.assets).also { scorer ->
                    if (!scorer.isSileroOnnx) {
                        scorer.close()
                        error("Native Silero VAD is unavailable; this acceptance test cannot pass using energy fallback")
                    }
                }
            },
            decoder = LocalVoiceTurnDecoder { turn, captured, _ ->
                assertTrue("Capture has to release before native decoding", sourceReleased)
                assertTrue("VAD should terminate the synthetic stream after its silence tail", stoppedAtEndpoint)
                assertTrue(turn.speech.preferOffline)
                assertEquals(1, ++decodes)
                offline.transcribe(captured, turn.speech)
            },
        )

        val result = withTimeout(40_000L) { controller.listen(VoiceCaptureMode.TAP, request) }
        assertTrue("Expected a local final from the synthetic fixture; got $result", result is SttResult.Text)
        val transcript = (result as SttResult.Text).text
        val route = DeviceSkill().match(Utterance(transcript))
        assertEquals("Synthetic local transcript: $transcript", "OPEN_APP", route?.slots?.get("action"))
        assertEquals("Synthetic local transcript: $transcript", "settings", route?.slots?.get("appName"))
        assertEquals(1, decodes)
        assertEquals(VoiceTurnPhase.FINAL, controller.state.value.phase)
    }
}

