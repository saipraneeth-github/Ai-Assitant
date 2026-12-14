package com.example.myassistant.voice

import com.example.myassistant.core.AssistantEvent
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.AssistantState
import com.example.myassistant.core.EchoSkill
import com.example.myassistant.core.FakeTts
import com.example.myassistant.core.Orchestrator
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.VoicePhase
import com.example.myassistant.core.stubContext
import com.example.myassistant.core.LiveVoiceCapture
import com.example.myassistant.core.SpeechRequest
import com.example.myassistant.core.SttEngine
import com.example.myassistant.core.SttFailure
import com.example.myassistant.core.SttResult
import com.example.myassistant.core.WakeCommandCapture
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PreviewVoiceSttEngineTest {
    @Test
    fun finish_during_selection_does_not_open_either_microphone() = runTest {
        val choosing = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val legacy = CountingLegacy()
        val controller = unusedController()
        val engine = PreviewVoiceSttEngine(legacy, controller) {
            choosing.complete(Unit)
            release.await()
            SpeechRequest(languageCode = "en-IN")
        }
        val current = async { engine.listen() }
        choosing.await()
        engine.finishListening()
        release.complete(Unit)
        assertEquals(SttResult.Failure(SttFailure.NO_MATCH), current.await())
        assertEquals(0, legacy.ordinary)
        assertEquals(0, legacy.finishes)
        assertEquals(VoiceTurnPhase.FAILED, controller.state.value.phase)
    }

    @Test
    fun wake_and_confirm_are_legacy_and_live_uses_one_local_final() = runTest {
        val legacy = CountingLegacy()
        var mode: VoiceCaptureMode? = null
        var decodeCount = 0
        var transferred: ShortArray? = null
        val controller = VoiceTurnController(
            source = VoicePcmSource { selected, emit ->
                mode = selected
                repeat(6) { if (!emit(VoicePcmFrame(ShortArray(512) { 1_200 }))) return@VoicePcmSource }
            },
            vadFactory = ::MarkerVad,
            decoder = { turn, pcm, partial ->
                assertTrue(turn.speech.preferOffline)
                decodeCount++
                transferred = pcm
                partial("A draft")
                partial("A draft")
                "A complete answer"
            },
        )
        val engine = PreviewVoiceSttEngine(legacy, controller) { SpeechRequest(languageCode = "en-IN") }
        assertEquals(SttResult.Text("legacy"), withContext(WakeCommandCapture) { engine.listen() })
        assertEquals(SttResult.Text("no"), engine.listenForConfirmation())
        val drafts = mutableListOf<String>()
        val result = withContext(LiveVoiceCapture) { engine.listen(onPartial = { drafts.add(it) }) }
        assertEquals(SttResult.Text("A complete answer"), result)
        assertEquals(VoiceCaptureMode.LIVE, mode)
        assertEquals(1, legacy.ordinary)
        assertEquals(1, legacy.confirmations)
        assertEquals(1, decodeCount)
        assertEquals(listOf("A draft"), drafts)
        assertTrue(checkNotNull(transferred).all { it == 0.toShort() })
    }

    @Test
    fun cancelling_selection_stays_scoped_and_successor_uses_legacy() = runTest {
        val selecting = CompletableDeferred<Unit>()
        val legacy = CountingLegacy()
        var tryPreview = true
        val engine = PreviewVoiceSttEngine(legacy, unusedController()) {
            if (tryPreview) {
                selecting.complete(Unit)
                awaitCancellation()
            } else null
        }
        val previous = async { engine.listen() }
        selecting.await()
        engine.cancel()
        previous.join()
        assertTrue(previous.isCancelled)
        assertEquals(0, legacy.ordinary)
        tryPreview = false
        assertEquals(SttResult.Text("legacy"), engine.listen())
        assertEquals(1, legacy.ordinary)
        assertFalse(legacy.cancelled)
    }

    @Test
    fun cancelled_decode_releases_the_controller_before_the_next_turn() = runTest {
        val decoding = CompletableDeferred<Long>()
        var decodes = 0
        var closedScorers = 0
        val controller = VoiceTurnController(
            source = VoicePcmSource { _, emit ->
                repeat(6) { if (!emit(VoicePcmFrame(ShortArray(512) { 1_200 }))) return@VoicePcmSource }
            },
            vadFactory = {
                object : VadFrameScorer {
                    override val isSileroOnnx = false
                    override fun score(frame512: ShortArray): Float = 1f
                    override fun reset() = Unit
                    override fun close() { closedScorers++ }
                }
            },
            decoder = { turn, _, _ ->
                if (decodes++ == 0) {
                    decoding.complete(turn.turnId)
                    awaitCancellation()
                }
                "Successor final"
            },
        )
        val request = SpeechRequest(languageCode = "en-IN")
        val previous = async { controller.listen(VoiceCaptureMode.TAP, request) }
        val previousId = decoding.await()
        controller.cancel()
        previous.join()
        assertTrue(previous.isCancelled)
        assertEquals(1, closedScorers)
        assertEquals(VoiceTurnSnapshot(previousId, VoiceTurnPhase.CANCELLED), controller.state.value)
        assertEquals(SttResult.Text("Successor final"), controller.listen(VoiceCaptureMode.LIVE, request))
        assertEquals(VoiceTurnSnapshot(previousId + 1, VoiceTurnPhase.FINAL), controller.state.value)
        assertEquals(2, closedScorers)
    }

    @Test
    fun timed_out_decoder_releases_pcm_without_publishing_a_late_final() = runTest {
        var decodes = 0
        var oldPcm: ShortArray? = null
        val controller = VoiceTurnController(
            source = VoicePcmSource { _, emit ->
                repeat(6) { if (!emit(VoicePcmFrame(ShortArray(512) { 1_200 }))) return@VoicePcmSource }
            },
            vadFactory = ::MarkerVad,
            decoder = { _, pcm, _ ->
                if (decodes++ == 0) {
                    oldPcm = pcm
                    delay(16_000)
                    "Do not return this late transcript"
                } else "Successor final"
            },
        )
        val request = SpeechRequest(languageCode = "en-IN")
        assertEquals(SttResult.Failure(SttFailure.TIMEOUT), controller.listen(VoiceCaptureMode.TAP, request))
        assertEquals(VoiceTurnPhase.FAILED, controller.state.value.phase)
        assertTrue(checkNotNull(oldPcm).all { it == 0.toShort() })
        assertEquals(SttResult.Text("Successor final"), controller.listen(VoiceCaptureMode.TAP, request))
    }


    @Test
    fun stop_then_talk_reports_busy_until_a_noncooperative_decoder_releases_its_turn() = runTest {
        val decoding = CompletableDeferred<Unit>()
        val releaseDecoder = CompletableDeferred<Unit>()
        var opens = 0
        var decodes = 0
        val controller = VoiceTurnController(
            source = VoicePcmSource { _, emit ->
                opens++
                repeat(6) { if (!emit(VoicePcmFrame(ShortArray(512) { 1_200 }))) return@VoicePcmSource }
            },
            vadFactory = ::MarkerVad,
            decoder = { _, _, _ ->
                if (decodes++ == 0) {
                    decoding.complete(Unit)
                    withContext(NonCancellable) { releaseDecoder.await() }
                    "echo stale final"
                } else "echo recovered"
            },
        )
        val legacy = CountingLegacy()
        val engine = PreviewVoiceSttEngine(legacy, controller) { SpeechRequest(languageCode = "en-IN") }
        val tts = FakeTts()
        val assistant = Orchestrator(engine, tts, SkillRouter(listOf(EchoSkill())), stubContext, this)
        val finished = Channel<Unit>(Channel.UNLIMITED)
        assistant.onVoicePhase = { if (it == VoicePhase.IDLE_WAKEWORD) finished.trySend(Unit) }
        val events = mutableListOf<AssistantEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { assistant.events.collect { events += it } }

        assistant.onTalk()
        decoding.await()
        advanceTimeBy(16_000)
        assistant.cancel()
        try {
            assistant.onTalk()
            runCurrent()
            assertEquals(listOf(AssistantEvent.Responded(AssistantResponse(Spoken.BUSY))), events)
            assertEquals(AssistantState.IDLE, assistant.state.value)
            assertEquals(1, opens)
        } finally {
            releaseDecoder.complete(Unit)
        }
        finished.receive()
        assertEquals(1, opens)
        assistant.onTalk()
        finished.receive()
        assertEquals(2, opens)
        assertEquals(0, legacy.ordinary)
        assertEquals(listOf("echo recovered"), events.filterIsInstance<AssistantEvent.Heard>().map { it.text })
        assertEquals(listOf("recovered"), tts.spoken)
    }

    private fun unusedController() = VoiceTurnController(
        source = VoicePcmSource { _, _ -> error("Must not open a microphone") },
        vadFactory = ::MarkerVad,
        decoder = { _, _, _ -> error("Must not decode") },
    )

    private class MarkerVad : VadFrameScorer {
        override val isSileroOnnx = false
        override fun score(frame512: ShortArray): Float = if (frame512[0] == 0.toShort()) 0f else 1f
        override fun reset() = Unit
    }

    private class CountingLegacy : SttEngine {
        var ordinary = 0
        var confirmations = 0
        var finishes = 0
        var cancelled = false
        override suspend fun listen(): SttResult {
            ordinary++
            return SttResult.Text("legacy")
        }
        override suspend fun listenForConfirmation(): SttResult {
            confirmations++
            return SttResult.Text("no")
        }
        override fun finishListening() { finishes++ }
        override fun cancel() { cancelled = true }
    }
}
