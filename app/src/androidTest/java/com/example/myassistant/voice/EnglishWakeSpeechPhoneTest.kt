package com.example.myassistant.voice

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.skills.CalculatorSkill
import com.example.myassistant.skills.DeviceSkill
import com.example.myassistant.skills.MediaSkill
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EnglishWakeSpeechPhoneTest {
    @Test
    fun recognizes_a_synthetic_call_request_without_opening_the_dialer() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testEnglishCallSpeech") == "true")
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val recognizer = app.container.englishCommandSpeechRecognition
        val samples = fixture(app, "english-call-test.pcm")
        assertEquals("The local model should preserve the call verb and name",
            "call amma", Utterance(recognizer.transcribe(samples)).text)
    }

    @Test
    fun routes_spoken_open_and_play_commands() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testEnglishCommandRoutes") == "true")
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val recognizer = app.container.englishCommandSpeechRecognition
        val open = recognizer.transcribe(fixture(app, "english-open-test.pcm"))
        val openMatch = checkNotNull(DeviceSkill().match(Utterance(open))) { "Open command was not recognized" }
        assertEquals("OPEN_APP", openMatch.slots["action"])
        assertEquals("settings", openMatch.slots["appName"])

        val play = recognizer.transcribe(fixture(app, "english-play-test.pcm"))
        val playMatch = checkNotNull(MediaSkill().match(Utterance(play))) { "Music command was not recognized" }
        assertEquals("PLAY", playMatch.slots["action"])
    }

    @Test
    fun starts_the_saved_opentune_queue() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testOpenTunePlayback") == "true")
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val context = object : SkillContext { override val appContext = app }
        val media = MediaSkill { "OpenTune" }
        val utterance = Utterance("play music")
        val match = checkNotNull(media.match(utterance))
        val response = withContext(Dispatchers.Main) { media.run(context, utterance, match) }
        assertEquals("Music is playing.", response.display)
    }

    @Test
    fun recognizes_a_calculator_command_offline() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testEnglishWakeSpeech") == "true")
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val recognizer = app.container.englishCommandSpeechRecognition
        assertTrue("Stage the English wake-command pack", recognizer.isInstalled())
        val samples = fixture(app, "english-wake-test.pcm")
        val skill = CalculatorSkill()
        val context = object : SkillContext { override val appContext = app }
        for (gain in listOf(1f, 0.12f)) {
            val command = recognizer.transcribe(FloatArray(samples.size) { samples[it] * gain })
            val utterance = Utterance(command)
            val match = checkNotNull(skill.match(utterance)) { "Speech at gain $gain did not produce a calculator command" }
            assertEquals("Calculator result at gain $gain", "2+2=4", skill.run(context, utterance, match).display.replace(" ", ""))
        }
    }

    @Test
    fun sherpa_segments_speech_for_offline_asr() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testUnifiedSpeech") == "true")
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val samples = fixture(app, "english-call-test.pcm")
        val padded = ShortArray(samples.size + 32000)
        for (i in samples.indices) padded[i] = (samples[i] * 32768f).toInt().toShort()
        val scorer = OnnxSileroVadScorer.openOrFallback(app.cacheDir.resolve("bundled-vad-test"), app.assets)
        val pcm = scorer.use {
            assertTrue("Expected native Sherpa VAD", it.isSileroOnnx)
            val segmenter = VadSegmenter(scorer = it)
            (0..padded.size - 512 step 512).firstNotNullOfOrNull { i ->
                (segmenter.process(padded.copyOfRange(i, i + 512)) as? VadSegmenter.Decision.SpeechEnd)?.utterancePcm
            }
        }
        val request = com.example.myassistant.core.SpeechRequest(languageCode = "en-IN")
        val text = OfflineAsrEngine(app.filesDir).transcribe(checkNotNull(pcm), request)
        assertEquals("call amma", Utterance(checkNotNull(text)).text)
    }

    @Test
    fun microphone_service_captures_and_releases_pcm() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testUnifiedSpeech") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val activity = instrumentation.startActivitySync(
            android.content.Intent(app, com.example.myassistant.ui.MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        try {
            val engine = app.container.stt
            var frameCount = 0
            engine.listenWithConfig(
                com.example.myassistant.core.SpeechRequest(languageCode = "en-IN", preferOffline = true,
                    startTimeoutMs = 384, maxUtteranceMs = 768),
                onRmsChanged = { if (engine.audioCapture.isCapturing.value) frameCount++ },
            )
            assertTrue("Expected real 16 kHz microphone frames", frameCount > 0)
            assertTrue("Recorder should be released", !engine.audioCapture.isCapturing.value)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test
    fun whisper_recovers_same_recording_after_empty_decode() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testWhisperRecovery") == "true")
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        fun pcm(name: String): ShortArray = fixture(app, name).let { samples ->
            ShortArray(samples.size) { (samples[it] * 32768f).toInt().toShort() }
        }
        val settingsPcm = pcm("english-open-test.pcm")
        val musicPcm = pcm("english-play-test.pcm")
        val request = com.example.myassistant.core.SpeechRequest(languageCode = "en-IN")
        var attempts = 0
        val emptyDecoder = object : OfflineAsrBackend {
            override val name = "empty_fixture_decoder"
            override fun supports(languageCode: String) = true
            override suspend fun transcribe(samples16k: ShortArray, request: com.example.myassistant.core.SpeechRequest): String {
                assertTrue(samples16k === if (attempts == 0) settingsPcm else musicPcm)
                attempts++
                return ""
            }
        }
        val whisper = SherpaWhisperAsr(app.filesDir.resolve("asr/sherpa-onnx-whisper-tiny"))
        assertTrue("Install the Whisper recovery pack", whisper.supports(request.languageCode))
        val engine = OfflineAsrEngine(app.cacheDir.resolve("no-other-models"), listOf(emptyDecoder, whisper))
        val settings = engine.transcribe(settingsPcm, request).orEmpty()
        val open = DeviceSkill().match(Utterance(settings))
        assertEquals("Expected the fixture to open an app", "OPEN_APP", open?.slots?.get("action"))
        assertEquals("Expected the fixture to identify Settings", "settings", open?.slots?.get("appName"))
        val music = engine.transcribe(musicPcm, request).orEmpty()
        assertEquals("Expected independent playback fixture to route correctly", "PLAY",
            MediaSkill().match(Utterance(music))?.slots?.get("action"))
        assertEquals(2, attempts)
    }

    /** Opt-in native decoder diagnostics on seeded synthetic fixtures; never logs transcripts. */
    @Test
    fun whisper_fixture_decode_probe() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testWhisperProbe") == "true")
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val raw = fixture(app, "english-open-test.pcm").map { (it * 32768f).toInt().toShort() }.toShortArray()
        val play = fixture(app, "english-play-test.pcm").map { (it * 32768f).toInt().toShort() }.toShortArray()
        val prepared = prepareWhisperWaveform(raw)
        val modes = listOf(
            Triple(1000, 6, raw),
            Triple(1000, 6, prepared),
            Triple(1000, 12, raw),
            Triple(1000, 12, prepared),
            Triple(100, 6, raw),
            Triple(3000, 6, raw),
        )
        val tag = "WhisperFixtureProbe"
        fun probe(model: String, tail: Int, limit: Int, audio: ShortArray, withControl: Boolean) {
            val dir = app.filesDir.resolve("asr/sherpa-onnx-whisper-$model")
            if (!SherpaWhisperAsr(dir, model).supports("en-IN")) return
            val config = com.k2fsa.sherpa.onnx.OfflineRecognizerConfig(
                modelConfig = com.k2fsa.sherpa.onnx.OfflineModelConfig(
                    whisper = com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig(
                        encoder = dir.resolve("$model-encoder.int8.onnx").path,
                        decoder = dir.resolve("$model-decoder.int8.onnx").path,
                        language = "en",
                        task = "transcribe",
                        tailPaddings = tail,
                    ),
                    modelType = "whisper", tokens = dir.resolve("$model-tokens.txt").path, numThreads = 3,
                ),
            )
            val recognizer = com.k2fsa.sherpa.onnx.OfflineRecognizer(config = config)
            try {
                fun decode(pcm: ShortArray): com.k2fsa.sherpa.onnx.OfflineRecognizerResult {
                    val stream = recognizer.createStream()
                    try {
                        stream.setOption("max_tokens_per_second", limit.toString())
                        stream.acceptWaveform(FloatArray(pcm.size) { pcm[it] / 32768f }, 16000)
                        recognizer.decode(stream)
                        return recognizer.getResult(stream)
                    } finally {
                        stream.release()
                    }
                }
                val result = decode(audio)
                val usable = OfflineAsrEngine.sanitizeTranscript(result.text, "en-IN", raw.size / 16L)
                val route = usable?.let { DeviceSkill().match(Utterance(it)) }
                val settings = route?.slots?.get("action") == "OPEN_APP" && route.slots["appName"] == "settings"
                val control = if (withControl && settings) {
                    val controlAudio = if (audio === prepared) prepareWhisperWaveform(play) else play
                    val controlText = OfflineAsrEngine.sanitizeTranscript(decode(controlAudio).text, "en-IN", play.size / 16L)
                    controlText?.let { MediaSkill().match(Utterance(it)) }?.slots?.get("action") == "PLAY"
                } else null
                android.util.Log.i(tag, "model=$model tail=$tail limit=$limit samples=${audio.size} rawBlank=${result.text.isBlank()} tokens=${result.tokens.size} usable=${usable != null} settings=$settings playControl=$control")
            } finally {
                recognizer.release()
            }
        }
        withContext(Dispatchers.IO) {
            for ((tail, limit, pcm) in modes) probe("tiny", tail, limit, pcm, withControl = true)
            probe("base", 1000, 6, raw, withControl = true)
        }
    }

    @Test
    fun recognizes_and_routes_spoken_weather_question() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testUnifiedSpeech") == "true")
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets
            .open("weather-question.pcm").use { it.readBytes() }
        val input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val samples = ShortArray(input.remaining() + 32000)
        input.get(samples, 0, input.remaining())
        val pcm = OnnxSileroVadScorer.openOrFallback(app.filesDir, app.assets).use { scorer ->
            val vad = VadSegmenter(scorer = scorer)
            (0..samples.size - 512 step 512).firstNotNullOfOrNull { i ->
                (vad.process(samples.copyOfRange(i, i + 512)) as? VadSegmenter.Decision.SpeechEnd)?.utterancePcm
            }
        }
        val result = OfflineAsrEngine(app.filesDir).transcribe(checkNotNull(pcm),
            com.example.myassistant.core.SpeechRequest(languageCode = "en-IN"))
        val text = Utterance(checkNotNull(result)).text
        assertTrue("Expected a weather question for today", "weather" in text && "today" in text)
        assertEquals(com.example.myassistant.nlu.WeatherQuery(null, false),
            com.example.myassistant.nlu.WeatherParser.parse(text))
    }

    private fun fixture(app: MyAssistantApp, name: String): FloatArray {
        val file = app.cacheDir.resolve(name)
        assertTrue("Stage the synthetic 16 kHz mono fixture $name", file.isFile)
        val pcm = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return FloatArray(pcm.remaining()) { pcm.get() / 32768f }
    }
}
