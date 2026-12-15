package com.example.myassistant.voice

import android.content.ContextWrapper
import com.example.myassistant.core.AsrMode
import com.example.myassistant.core.AsrTier
import com.example.myassistant.core.SpeechRequest
import com.example.myassistant.core.VoiceState
import com.example.myassistant.core.VoiceStateMachine
import com.example.myassistant.service.VoiceForegroundService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class UnifiedSpeechCoreTest {
    @get:Rule val modelFiles = TemporaryFolder()

    @Test
    fun english_recovery_uses_the_original_recording_and_handles_missing_models() = runTest {
        val pcm = ShortArray(1600) { (it - 800).toShort() }
        var attempts = 0
        val fallback = object : OfflineAsrBackend {
            override val name = "fixture-recovery"
            override fun supports(languageCode: String) = languageCode == "en"
            override suspend fun transcribe(samples16k: ShortArray, request: SpeechRequest): String {
                assertArrayEquals(pcm, samples16k)
                attempts++
                return "open settings"
            }
        }

        val directory = modelFiles.newFolder()
        val engine = OfflineAsrEngine(directory, listOf(fallback))
        val original = FloatArray(pcm.size) { pcm[it] / 32768f }
        assertEquals("open settings", engine.recoverEnglishCommand(original))
        assertEquals(1, attempts)

        val incompletePack = directory.resolve("asr/sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25")
        incompletePack.resolve("tokenizer").mkdirs()
        for (name in listOf("conv_frontend.onnx", "encoder.int8.onnx", "decoder.int8.onnx")) {
            incompletePack.resolve(name).createNewFile()
        }
        assertNull(OfflineAsrEngine(directory).recoverEnglishCommand(original))
    }

    @Test
    fun interpreter_does_not_let_generic_asr_claim_a_missing_indic_pack() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val context = ContextWrapper(null)
            var pcmOpens = 0
            val generic = object : OfflineAsrBackend {
                override val name = "generic"
                override fun supports(languageCode: String) = true
                override suspend fun transcribe(samples16k: ShortArray, request: SpeechRequest) = "unrelated"
            }
            val engine = UnifiedSpeechEngine(
                context = context,
                stateMachine = VoiceStateMachine(),
                audioCapture = AudioCaptureManager(context),
                vadFactory = { pcmOpens++; error("Do not capture with a generic decoder") },
                tier1Client = null,
                tier2Offline = OfflineAsrEngine(modelFiles.newFolder(), listOf(generic)),
                tier3Fallback = null,
                isOnline = { true },
                speechLocale = { error("The assistant default must never replace the selected locale") },
            )
            for (tag in listOf("te-IN", "or-IN")) {
                assertEquals(
                    com.example.myassistant.core.SttResult.Failure(com.example.myassistant.core.SttFailure.UNAVAILABLE),
                    engine.listenIn(java.util.Locale.forLanguageTag(tag)),
                )
            }
            assertEquals(0, pcmOpens)
            assertFalse(UnifiedSpeechEngine.needsInterpreterPack("en-IN"))
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun connected_phone_still_selects_android_on_device_fallback() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val context = ContextWrapper(null)
            val engine = UnifiedSpeechEngine(
                context = context,
                stateMachine = VoiceStateMachine(),
                audioCapture = AudioCaptureManager(context),
                vadFactory = { error("Capture should use the Android recognizer") },
                tier1Client = null,
                tier2Offline = null,
                tier3Fallback = EmergencyAndroidSttFallback(context),
                isOnline = { true },
            )

            val result = engine.listenWithConfig(SpeechRequest(languageCode = "en-US", preferOffline = true))

            assertEquals(AsrTier.ANDROID_FALLBACK, result.tier)
            assertEquals(VoiceState.IDLE, engine.stateMachine.current)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun stopping_the_active_microphone_releases_ownership_for_the_next_turn() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var opened = false
            var released = false
            val turn = launch {
                VoiceForegroundService.withMicrophone {
                    opened = true
                    try {
                        awaitCancellation()
                    } finally {
                        released = true
                    }
                }
            }
            runCurrent()
            assertTrue(opened)

            VoiceForegroundService.cancelActiveMicrophone()
            turn.join()

            assertTrue(turn.isCancelled)
            assertTrue(released)
            assertEquals("next turn", VoiceForegroundService.withMicrophone { "next turn" })
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun moonshine_limits_generated_text_to_the_recording_length() {
        assertEquals(8, moonshineTokenLimit(samples = 8_000, maximum = 48))
        assertEquals(11, moonshineTokenLimit(samples = 27_200, maximum = 48))
        assertEquals(48, moonshineTokenLimit(samples = 192_000, maximum = 48))
    }

    @Test
    fun state_machine_enforces_canonical_lifecycle_and_rejects_illegal_jumps() {
        val sm = VoiceStateMachine()
        assertEquals(VoiceState.IDLE, sm.current)

        assertFalse(sm.transitionTo(VoiceState.COOLDOWN))
        assertEquals(VoiceState.IDLE, sm.current)

        assertTrue(sm.transitionTo(VoiceState.WAKE_LISTENING))
        assertFalse(sm.transitionTo(VoiceState.PROCESSING))
        assertTrue(sm.transitionTo(VoiceState.ACTIVE_LISTENING))
        assertTrue(sm.transitionTo(VoiceState.PROCESSING))
        assertTrue(sm.transitionTo(VoiceState.SPEAKING))
        assertTrue(sm.transitionTo(VoiceState.COOLDOWN))
        assertTrue(sm.transitionTo(VoiceState.ACTIVE_LISTENING))
        assertTrue(sm.transitionTo(VoiceState.IDLE))
    }

    @Test
    fun vad_segmenter_captures_preroll_trims_trailing_silence_and_respects_audio_gate() {
        val scriptedProbabilities = ArrayDeque<Float>()
        val scorer = object : VadFrameScorer {
            override val isSileroOnnx = false
            override fun score(frame512: ShortArray): Float = scriptedProbabilities.removeFirstOrNull() ?: 0f
            override fun reset() {}
        }

        val vad = VadSegmenter(
            scorer = scorer,
            speechThreshold = 0.5f,
            silenceDurationMs = 320, // 10 frames
            retainEndSilenceMs = 64, // keep only 2 trailing silence frames
            minSpeechDurationMs = 64, // 2 frames
            startTimeoutMs = 320,
            preRollFrames = 3,
            frameDurationMs = 32,
        )

        val frame = ShortArray(512) { 1000 }

        repeat(15) {
            assertEquals(VadSegmenter.Decision.WaitingForSpeech, vad.process(frame, gated = true))
        }
        assertFalse(vad.isSpeechActive)

        // 2 quiet pre-roll frames, 3 speech frames, 10 silence frames
        scriptedProbabilities.addAll(
            listOf(0.1f, 0.1f, 0.8f, 0.9f, 0.85f) + List(10) { 0.1f },
        )

        assertEquals(VadSegmenter.Decision.WaitingForSpeech, vad.process(frame))
        assertEquals(VadSegmenter.Decision.WaitingForSpeech, vad.process(frame))
        assertEquals(VadSegmenter.Decision.WaitingForSpeech, vad.process(frame))

        val start = vad.process(frame)
        assertTrue(start is VadSegmenter.Decision.SpeechStart)
        assertEquals(3, (start as VadSegmenter.Decision.SpeechStart).preRoll.size)
        assertTrue(vad.isSpeechActive)

        var end: VadSegmenter.Decision? = null
        repeat(11) {
            val d = vad.process(frame)
            if (d is VadSegmenter.Decision.SpeechEnd) end = d
        }
        assertTrue(end is VadSegmenter.Decision.SpeechEnd)
        // Total frames before trim = 3 pre-roll + 1 speech + 10 silence = 14 frames; trimmed by 8 frames -> 6 frames
        val pcm = (end as VadSegmenter.Decision.SpeechEnd).utterancePcm
        assertEquals(6 * 512, pcm.size)
        assertFalse(vad.isSpeechActive)
    }

    @Test
    fun vad_segmenter_times_out_when_no_speech_detected() {
        val silentScorer = object : VadFrameScorer {
            override val isSileroOnnx = false
            override fun score(frame512: ShortArray): Float = 0.05f
            override fun reset() {}
        }
        val vad = VadSegmenter(
            scorer = silentScorer,
            startTimeoutMs = 96,
            frameDurationMs = 32,
        )
        val zero = ShortArray(512)
        assertEquals(VadSegmenter.Decision.WaitingForSpeech, vad.process(zero))
        assertEquals(VadSegmenter.Decision.WaitingForSpeech, vad.process(zero))
        assertEquals(VadSegmenter.Decision.StartTimeout, vad.process(zero))
    }

    @Test
    fun maps_regional_english_to_supported_streaming_language() {
        val url = SaarasV4WebSocketClient.buildWsUrl(
            SaarasV4WebSocketClient.DEFAULT_ENDPOINT, SpeechRequest(languageCode = "en-US"), emptyList(),
        )
        assertTrue(url.contains("language_code=en-IN"))
    }

    @Test
    fun saaras_v4_url_builder_sets_verified_params_and_keyterms() {
        val url = SaarasV4WebSocketClient.buildWsUrl(
            baseEndpoint = SaarasV4WebSocketClient.DEFAULT_ENDPOINT,
            request = SpeechRequest(mode = AsrMode.CODEMIX, languageCode = "unknown"),
            keyterms = listOf("Amma", "Spotify", "amma", "  "),
        )
        assertTrue(url.startsWith("wss://api.sarvam.ai/speech-to-text-realtime/ws?"))
        assertTrue(url.contains("model=saaras%3Av4") || url.contains("model=saaras:v4"))
        assertTrue(url.contains("language_code=auto"))
        assertTrue(url.contains("mode=codemix"))
        assertTrue(url.contains("encoding=linear16"))
        assertTrue(url.contains("sample_rate=16000"))
        assertTrue(url.contains("keyterms="))
    }

    @Test
    fun saaras_v4_server_message_parser_handles_partial_final_and_errors() {
        val partial = SaarasV4WebSocketClient.parseServerMessage(
            """{"event":"transcript.partial","text":"call amma","language":"te-IN"}""",
        )
        assertTrue(partial is SaarasStreamEvent.Partial)
        assertEquals("call amma", (partial as SaarasStreamEvent.Partial).text)
        assertEquals("te-IN", partial.detectedLanguage)

        val finalEv = SaarasV4WebSocketClient.parseServerMessage(
            """{"event":"transcript.final","text":"Call Amma now","language":"en-IN","language_confidence":0.97}""",
        )
        assertTrue(finalEv is SaarasStreamEvent.Final)
        assertEquals("Call Amma now", (finalEv as SaarasStreamEvent.Final).text)
        assertEquals("en-IN", finalEv.detectedLanguage)
        assertEquals(0.97, finalEv.languageConfidence!!, 0.001)

        val err = SaarasV4WebSocketClient.parseServerMessage(
            """{"event":"error","code":"invalid_subscription_key","is_fatal":true,"message":"bad key"}""",
        )
        assertTrue(err is SaarasStreamEvent.Failure)
        assertTrue((err as SaarasStreamEvent.Failure).isFatal)
        assertEquals("invalid_subscription_key", err.code)

        assertNull(SaarasV4WebSocketClient.parseServerMessage("not-json"))
    }

    @Test
    fun pcm_little_endian_and_rms_helpers_work_accurately() {
        val samples = shortArrayOf(0x0102.toShort(), (-1).toShort())
        val bytes = SaarasV4WebSocketClient.pcm16ToLittleEndianBytes(samples)
        assertEquals(4, bytes.size)
        assertEquals(0x02.toByte(), bytes[0])
        assertEquals(0x01.toByte(), bytes[1])
        assertEquals(0xFF.toByte(), bytes[2])
        assertEquals(0xFF.toByte(), bytes[3])

        assertEquals(0f, AudioCaptureManager.computeNormalizedRms(ShortArray(512)), 0.0001f)
        val loud = AudioCaptureManager.computeNormalizedRms(ShortArray(512) { 12_000 })
        assertTrue(loud > 0.8f)
    }

    @Test
    fun keyterm_sanitizer_deduplicates_and_caps_to_50() {
        val raw = (1..70).map { "Contact $it" } + listOf("contact 1", "A", "x".repeat(80))
        val clean = KeytermProvider.sanitize(raw)
        assertEquals(50, clean.size)
        assertTrue(clean.none { it.length > 64 || it.length < 2 })
        assertNotNull(clean.firstOrNull { it == "Contact 1" })
    }

    @Test
    fun energy_vad_adapts_upward_on_stationary_background_noise() {
        val scorer = EnergyVadScorer()
        val fanNoise = ShortArray(512) { 210 } // ~0.0064 RMS > default 0.0045 threshold
        assertTrue(scorer.score(fanNoise) >= 0.5f)
        repeat(150) { scorer.score(fanNoise) }
        assertTrue("Stationary ambient noise should settle below speech threshold", scorer.score(fanNoise) < 0.5f)
    }

    @Test
    fun moonshine_normalizer_amplifies_quiet_speech_despite_brief_click() {
        val audio = FloatArray(8_000) { i ->
            if (i == 100) 0.8f else 0.01f
        }
        val normalized = checkNotNull(normalizeMoonshineWaveform(audio))
        assertTrue("Speech body should be amplified past 0.04", kotlin.math.abs(normalized[1000]) >= 0.04f)
        assertTrue("Transient click must stay within safe PCM range", kotlin.math.abs(normalized[100]) <= 0.98f)
    }

    @Test
    fun tts_complete_cooldown_does_not_clobber_active_listening() = runTest {
        val context = ContextWrapper(null)
        val engine = UnifiedSpeechEngine(
            context = context,
            stateMachine = VoiceStateMachine(),
            audioCapture = AudioCaptureManager(context),
            vadFactory = { EnergyVadScorer() },
            tier1Client = null,
            tier2Offline = null,
            tier3Fallback = null,
            isOnline = { false },
        )
        engine.onTtsStart()
        val cooldown = launch { engine.onTtsComplete(cooldownMs = 300L) }
        runCurrent()
        assertEquals(VoiceState.COOLDOWN, engine.stateMachine.current)

        engine.prepareForListen()
        assertTrue(engine.stateMachine.transitionTo(VoiceState.ACTIVE_LISTENING, "interrupted"))
        assertTrue(engine.audioCapture.isGateOpen)

        cooldown.join()
        assertEquals(VoiceState.ACTIVE_LISTENING, engine.stateMachine.current)
        assertTrue(engine.audioCapture.isGateOpen)
    }

    @Test
    fun indic_ctc_decoder_collapses_blanks_and_duplicates() {
        val vocab = mapOf(0 to "<unk>", 1 to "\u2581ప", 2 to "ని", 3 to "<blk>")
        assertEquals("పని పని", IndicConformerOnnxBackend.decodeCtcTokens(intArrayOf(1, 1, 2, 3, 1, 2, 0), vocab, 3))
        assertEquals("", IndicConformerOnnxBackend.decodeCtcTokens(intArrayOf(3, 3), vocab, 3))
    }

    @Test
    fun listen_offline_already_locked_returns_null_when_model_missing() = runTest {
        val context = ContextWrapper(null)
        val engine = UnifiedSpeechEngine(
            context = context,
            stateMachine = VoiceStateMachine(),
            audioCapture = AudioCaptureManager(context),
            vadFactory = { EnergyVadScorer() },
            tier1Client = null,
            tier2Offline = OfflineAsrEngine(modelFiles.newFolder()),
            tier3Fallback = null,
            isOnline = { false },
        )
        val res = engine.listenOfflineAlreadyLocked(
            locale = java.util.Locale.forLanguageTag("en-IN"),
            confirmation = false,
            onPartial = {},
            onRmsChanged = {},
        )
        assertNull(res)
    }
}
