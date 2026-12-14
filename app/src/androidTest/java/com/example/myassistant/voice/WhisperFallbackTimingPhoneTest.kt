package com.example.myassistant.voice

import android.os.SystemClock
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.SpeechRequest
import com.example.myassistant.core.Utterance
import com.example.myassistant.skills.DeviceSkill
import com.example.myassistant.skills.MediaSkill
import com.example.myassistant.skills.TimerSkill
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Diagnostics only: fixed synthetic PCM, no microphone, no intent execution and no text logged. */
@RunWith(AndroidJUnit4::class)
class WhisperFallbackTimingPhoneTest {
    @Test
    fun comparesDirectAndFallbackWithoutExecutingCommands() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("testWhisperFallbackTiming") == "true")
        withContext(Dispatchers.IO) {
            val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
            val dir = app.filesDir.resolve("asr/sherpa-onnx-whisper-tiny")
            val actual = SherpaWhisperAsr(dir)
            val request = SpeechRequest(languageCode = "en-IN")
            assertTrue("Whisper Tiny pack is required", actual.supports(request.languageCode))
            val fixtures = linkedMapOf("settings" to "english-open-test.pcm", "music" to "english-play-test.pcm",
                "timer" to "whisper-timing-timer.pcm")
            val one = args.getString("whisperFixture")
            require(one == null || one in fixtures)
            val pcmByFixture = fixtures.filterKeys { one == null || it == one }.mapValues { (_, name) ->
                val file = app.cacheDir.resolve(name)
                check(file.isFile && file.length() in 3_200L..80_000L && file.length() % 2 == 0L) {
                    "Stage the known synthetic 16 kHz little-endian mono fixture: $name"
                }
                val pcm = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                ShortArray(pcm.remaining()).also { pcm.get(it) }
            }
            // Obtain the result on the unchanged production fallback before separate runs warm any model pages.
            for ((id, pcm) in pcmByFixture) {
                val started = now()
                val routed = forced(app, actual).transcribe(pcm, request)
                report(id, "actual", pcm.size, now() - started, routed)
            }
            for ((id, pcm) in pcmByFixture) {
                val start = now()
                var attempt = 0
                val traced = object : OfflineAsrBackend {
                    override val name = "fixture-timed-whisper"
                    override fun supports(languageCode: String) = actual.supports(languageCode)
                    override suspend fun transcribe(samples16k: ShortArray, request: SpeechRequest): String =
                        decodeWhisperTurn(samples16k, request, "tiny", ::now) { input, tail ->
                            traceNative(dir, id, "guarded-${++attempt}", input, tail, pcm.size)
                        }
                }
                val routed = forced(app, traced).transcribe(pcm, request)
                report(id, "traced", pcm.size, now() - start, routed)
                val prepared = prepareWhisperWaveform(pcm)
                traceNative(dir, id, "direct-default", prepared, null, pcm.size)
                if (prepared !== pcm) traceNative(dir, id, "direct-default-raw", pcm, null, pcm.size)
                traceNative(dir, id, "direct-short-tail", pcm, 100, pcm.size)
            }
        }
    }

    private fun forced(app: MyAssistantApp, backend: OfflineAsrBackend): OfflineAsrEngine {
        val empty = object : OfflineAsrBackend {
            override val name = "empty-fixture-decoder"
            override fun supports(languageCode: String) = true
            override suspend fun transcribe(samples16k: ShortArray, request: SpeechRequest) = ""
        }
        return OfflineAsrEngine(app.cacheDir.resolve("no-other-models"), listOf(empty, backend))
    }

    private fun now(): Long = SystemClock.elapsedRealtime()

    private fun report(id: String, stage: String, samples: Int, ms: Long, text: String?) {
        val u = text?.let(::Utterance)
        val expected = when (id) {
            "settings" -> u?.let { DeviceSkill().match(it) }?.slots?.let {
                it["action"] == "OPEN_APP" && it["appName"] == "settings"
            } == true
            "music" -> u?.let { MediaSkill().match(it) }?.slots?.get("action") == "PLAY"
            "timer" -> u?.let { TimerSkill().match(it) } != null
            else -> false
        }
        Log.i("WhisperTimingQA", "fixture=$id stage=$stage samples=$samples elapsedMs=$ms usable=${u != null} expectedRoute=$expected")
    }

    private fun traceNative(dir: java.io.File, id: String, stage: String, pcm: ShortArray,
        tail: Int?, originalSamples: Int): String {
        val base = OfflineWhisperModelConfig(encoder = dir.resolve("tiny-encoder.int8.onnx").path,
            decoder = dir.resolve("tiny-decoder.int8.onnx").path, language = "en", task = "transcribe")
        val config = OfflineRecognizerConfig(modelConfig = OfflineModelConfig(
            whisper = if (tail == null) base else base.copy(tailPaddings = tail),
            modelType = "whisper", tokens = dir.resolve("tiny-tokens.txt").path, numThreads = 3))
        val started = now()
        val recognizer = OfflineRecognizer(config = config)
        val created = now()
        val result = try {
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(FloatArray(pcm.size) { pcm[it] / 32768f }, 16000)
                val inferenceStarted = now()
                recognizer.decode(stream)
                Log.i("WhisperTimingQA", "fixture=$id stage=$stage tail=$tail setupMs=${created - started} inputMs=${inferenceStarted - created} inferenceMs=${now() - inferenceStarted}")
                recognizer.getResult(stream).text
            } finally {
                stream.release()
            }
        } finally {
            recognizer.release()
        }
        report(id, stage, pcm.size, now() - started,
            OfflineAsrEngine.sanitizeTranscript(result, "en-IN", originalSamples / 16L))
        return result
    }
}

