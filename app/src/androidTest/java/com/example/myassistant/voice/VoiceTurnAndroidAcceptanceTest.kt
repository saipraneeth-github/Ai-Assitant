package com.example.myassistant.voice

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.myassistant.core.AssistantEvent
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.AssistantState
import com.example.myassistant.core.Match
import com.example.myassistant.core.Orchestrator
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.SpeechRequest
import com.example.myassistant.core.SttEngine
import com.example.myassistant.core.SttFailure
import com.example.myassistant.core.SttResult
import com.example.myassistant.core.TtsEngine
import com.example.myassistant.core.Utterance
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the actual command turn controller and VAD segmenter on Android with synthetic PCM,
 * a deterministic frame scorer, and a fake local decoder. No microphone, models, or network.
 */
@RunWith(AndroidJUnit4::class)
class VoiceTurnAndroidAcceptanceTest {
    @Test
    fun permissionGrantDuringPromptResumesOnceAndIgnoresDuplicate() = runBlocking {
        withTimeout(8_000L) {
            val speaking = CompletableDeferred<Unit>()
            val listening = CompletableDeferred<Unit>()
            val released = CompletableDeferred<Unit>()
            var starts = 0
            val source = VoicePcmSource { _, _ ->
                if (++starts == 1) throw SecurityException()
                listening.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    released.complete(Unit)
                }
            }
            val controller = VoiceTurnController(source, ::MarkerScorer, LocalVoiceTurnDecoder { _, _, _ ->
                error("No speech to decode")
            })
            val legacy = object : SttEngine {
                override suspend fun listen(): SttResult = error("Unexpected second recognizer")
                override fun cancel() = Unit
            }
            val tts = object : TtsEngine {
                override suspend fun speak(text: String) {
                    speaking.complete(Unit)
                    awaitCancellation()
                }
                override fun stop() = Unit
            }
            val assistant = Orchestrator(
                PreviewVoiceSttEngine(legacy, controller) { speech }, tts, SkillRouter(emptyList()),
                object : SkillContext { override val appContext: android.content.Context get() = error("No actions") },
                this,
            )
            try {
                assistant.startLiveVoice()
                speaking.await()
                assistant.onPermissionResult("android.permission.RECORD_AUDIO", true)
                listening.await()
                assistant.onPermissionResult("android.permission.RECORD_AUDIO", true)
                assertTrue(assistant.liveVoiceActive.value)
                assertEquals(AssistantState.LISTENING, assistant.state.value)
                assertEquals(2, starts)
            } finally {
                assistant.stopLiveVoice()
            }
            released.await()
            assertEquals(AssistantState.IDLE, assistant.state.value)
        }
    }

    @Test
    fun capturesPrerollAndTailInOrderAndReleasesBeforeOneFinalDecode() = runBlocking {
        withTimeout(5_000L) {
            val capturing = AtomicBoolean(false)
            val sourceClosed = AtomicBoolean(false)
            val decoderCalls = AtomicInteger(0)
            val heard = mutableListOf<String>()
            val levels = mutableListOf<Float>()
            var submittedAudio: ShortArray? = null
            var decodedRequest: VoiceTurnRequest? = null
            val quietLead = (101..115).toList()
            val voiced = (1101..1105).toList()
            val quietTail = (201..210).toList()
            lateinit var controller: VoiceTurnController
            val source = VoicePcmSource { mode, onFrame ->
                assertEquals(VoiceCaptureMode.LIVE, mode)
                assertEquals(VoiceTurnPhase.CAPTURING, controller.state.value.phase)
                assertTrue(capturing.compareAndSet(false, true))
                try {
                    for (marker in quietLead + voiced.take(3)) assertTrue(onFrame(frame(marker)))
                    // Frame offered during a mute gate is intentionally unheard, not synthesized as silence.
                    assertTrue(onFrame(frame(7200, gated = true)))
                    for (marker in voiced.drop(3) + quietTail.dropLast(1)) assertTrue(onFrame(frame(marker)))
                    assertFalse("Endpoint must stop the source rather than reading a later turn", onFrame(frame(210)))
                } finally {
                    capturing.set(false)
                    sourceClosed.set(true)
                }
            }
            val decoder = LocalVoiceTurnDecoder { request, samples, onPartial ->
                assertTrue("Capture callback exited before local inference", sourceClosed.get())
                assertFalse("Capture and decoding must not overlap", capturing.get())
                assertEquals(VoiceTurnPhase.DECODING, controller.state.value.phase)
                assertEquals(controller.state.value.turnId, request.turnId)
                assertEquals(1, decoderCalls.incrementAndGet())
                decodedRequest = request
                submittedAudio = samples.copyOf()
                onPartial("Open")
                onPartial("")
                onPartial("Open")
                onPartial("Open Settings")
                "Open Settings"
            }
            controller = VoiceTurnController(source, ::MarkerScorer, decoder)
            val result = controller.listen(VoiceCaptureMode.LIVE, speech, onPartial = heard::add, onLevel = levels::add)

            assertEquals(SttResult.Text("Open Settings"), result)
            assertEquals(1, decoderCalls.get())
            assertEquals(speech, decodedRequest?.speech)
            // VAD starts on three voiced frames. A 12-frame roll preserves the last nine quiet
            // frames. Of 10 trailing quiet frames, the 250 ms retention policy discards two.
            assertArrayEquals(
                sampleStream((107..115).toList() + voiced + (201..208).toList()),
                checkNotNull(submittedAudio),
            )
            assertEquals(listOf("Open", "Open Settings"), heard)
            assertTrue("The metre has reflected actual input frames", levels.any { it > 0f })
            assertEquals(0f, levels.last(), 0f)
            assertEquals(VoiceTurnPhase.FINAL, controller.state.value.phase)
        }
    }

    @Test
    fun overlapIsBusyAndCancelledTurnCannotPublishIntoItsSuccessor() = runBlocking {
        withTimeout(5_000L) {
            val firstDecoding = CompletableDeferred<suspend (String) -> Unit>()
            val secondDecoding = CompletableDeferred<Long>()
            val allowSecondFinal = CompletableDeferred<Unit>()
            val firstExited = AtomicBoolean(false)
            val sources = AtomicInteger(0)
            val decodes = AtomicInteger(0)
            val firstPartials = mutableListOf<String>()
            val secondPartials = mutableListOf<String>()
            lateinit var controller: VoiceTurnController
            val source = VoicePcmSource { _, onFrame ->
                sources.incrementAndGet()
                for (marker in (1301..1305).toList() + (201..210).toList()) {
                    if (!onFrame(frame(marker))) break
                }
            }
            val decoder = LocalVoiceTurnDecoder { request, _, onPartial ->
                if (decodes.incrementAndGet() == 1) {
                    try {
                        onPartial("First partial")
                        firstDecoding.complete(onPartial)
                        awaitCancellation()
                    } finally {
                        firstExited.set(true)
                    }
                } else {
                    secondDecoding.complete(request.turnId)
                    allowSecondFinal.await()
                    onPartial("Second partial")
                    "Second final"
                }
            }
            controller = VoiceTurnController(source, ::MarkerScorer, decoder)

            val first = async { controller.listen(VoiceCaptureMode.TAP, speech, onPartial = firstPartials::add) }
            val stalePartial = firstDecoding.await()
            val firstId = controller.state.value.turnId
            assertNotNull(firstId)
            assertEquals(VoiceTurnPhase.DECODING, controller.state.value.phase)
            assertEquals(SttResult.Failure(SttFailure.BUSY), controller.listen(VoiceCaptureMode.LIVE, speech))
            assertEquals(firstId, controller.state.value.turnId)
            assertEquals(1, sources.get())

            controller.cancel()
            first.join()
            assertTrue("Cancelled work never completes successfully", first.isCancelled)
            assertTrue("Old local inference stopped", firstExited.get())
            assertEquals(VoiceTurnPhase.CANCELLED, controller.state.value.phase)

            val second = async { controller.listen(VoiceCaptureMode.TAP, speech, onPartial = secondPartials::add) }
            val secondId = secondDecoding.await()
            assertNotEquals(firstId, secondId)
            assertEquals(secondId, controller.state.value.turnId)
            // This is an escaped callback from a previous decoder, not another recognition.
            stalePartial("Stale text that must never reach either turn")
            allowSecondFinal.complete(Unit)
            assertEquals(SttResult.Text("Second final"), second.await())
            assertEquals(listOf("First partial"), firstPartials)
            assertEquals(listOf("Second partial"), secondPartials)
            assertEquals(2, sources.get())
            assertEquals(2, decodes.get())
            assertEquals(VoiceTurnPhase.FINAL, controller.state.value.phase)
        }
    }

    @Test
    fun finishUnblocksStalledSourceAndOrchestratorDispatchesOnlyTheFinal() = runBlocking {
        withTimeout(5_000L) {
            val captured = CompletableDeferred<Unit>()
            val partialPublished = CompletableDeferred<Unit>()
            val allowFinal = CompletableDeferred<Unit>()
            val sourceReleased = AtomicBoolean(false)
            val calls = mutableListOf<String>()
            val spoken = mutableListOf<String>()
            val events = mutableListOf<AssistantEvent>()
            val speechMarkers = (1401..1405).toList()
            val source = VoicePcmSource { mode, onFrame ->
                assertEquals(VoiceCaptureMode.TAP, mode)
                try {
                    for (marker in speechMarkers) assertTrue(onFrame(frame(marker)))
                    captured.complete(Unit)
                    // No future frame will arrive to observe finish; production must unblock this.
                    awaitCancellation()
                } finally {
                    sourceReleased.set(true)
                }
            }
            val decoder = LocalVoiceTurnDecoder { _, pcm, partial ->
                assertTrue(sourceReleased.get())
                assertArrayEquals(sampleStream(speechMarkers), pcm)
                partial("Open Camera") // A valid alternative action, but only a partial.
                partial("Open Camera")
                partialPublished.complete(Unit)
                allowFinal.await()
                "Open Settings"
            }
            val controller = VoiceTurnController(source, ::MarkerScorer, decoder)
            val failLegacy = object : SttEngine {
                override suspend fun listen(): SttResult = error("A selected preview turn must not open a legacy microphone")
                override fun cancel() = Unit
            }
            val adapter = PreviewVoiceSttEngine(failLegacy, controller, previewRequest = { speech })
            val skill = object : Skill {
                override val id = "acceptance_recording"
                override fun match(utterance: Utterance) =
                    if (utterance.text in setOf("open camera", "open settings")) Match(1f) else null
                override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
                    calls += utterance.text
                    return AssistantResponse("Synthetic action recorded.")
                }
            }
            val tts = object : TtsEngine {
                override suspend fun speak(text: String) { spoken += text }
                override fun stop() = Unit
            }
            val ctx = object : SkillContext {
                override val appContext: android.content.Context
                    get() = error("No app context or capability may be used by this synthetic acceptance case")
            }
            val assistant = Orchestrator(adapter, tts, SkillRouter(listOf(skill)), ctx, this)
            val responseObserved = CompletableDeferred<Unit>()
            val observer = launch(start = CoroutineStart.UNDISPATCHED) {
                assistant.events.collect {
                    events += it
                    if (it is AssistantEvent.Responded) responseObserved.complete(Unit)
                }
            }
            try {
                assistant.onTrigger()
                captured.await()
                assertEquals(AssistantState.LISTENING, assistant.state.value)
                assistant.onFinishSpeaking()
                partialPublished.await()
                assertEquals("Open Camera", assistant.liveTranscript.value)
                assertTrue("A partial must not be dispatched", calls.isEmpty())
                assertTrue("A partial must not be recorded as a completed utterance", events.none { it is AssistantEvent.Heard })

                allowFinal.complete(Unit)
                assistant.state.first { it == AssistantState.IDLE }
                responseObserved.await()
                assertEquals(listOf("open settings"), calls)
                assertEquals(listOf("Open Settings"), events.filterIsInstance<AssistantEvent.Heard>().map { it.text })
                assertEquals(listOf("Synthetic action recorded."), spoken)
                assertEquals("", assistant.liveTranscript.value)
                assertEquals(0f, assistant.voiceLevel.value, 0f)
                assertEquals(VoiceTurnPhase.FINAL, controller.state.value.phase)
            } finally {
                observer.cancelAndJoin()
            }
        }
    }

    @Test
    fun adapterSelectsOnceAndNeverReopensLegacyAfterPreviewNoMatch() = runBlocking {
        withTimeout(5_000L) {
            var previewAllowed = false
            var previewCaptures = 0
            var legacyCalls = 0
            var legacyConfirmations = 0
            val source = VoicePcmSource { _, _ -> previewCaptures++ } // synthetic device produced no frames
            val decoder = LocalVoiceTurnDecoder { _, _, _ -> error("No captured voice can reach the decoder") }
            val controller = VoiceTurnController(source, ::MarkerScorer, decoder)
            val legacy = object : SttEngine {
                override suspend fun listen(): SttResult {
                    legacyCalls++
                    return SttResult.Text("Legacy synthetic final")
                }
                override suspend fun listenForConfirmation(): SttResult {
                    legacyConfirmations++
                    return SttResult.Text("no")
                }
                override fun cancel() = Unit
            }
            val adapter = PreviewVoiceSttEngine(legacy, controller, previewRequest = { speech.takeIf { previewAllowed } })
            assertEquals(SttResult.Text("Legacy synthetic final"), adapter.listen())
            assertEquals(0, previewCaptures)

            previewAllowed = true
            assertEquals(SttResult.Failure(SttFailure.NO_MATCH), adapter.listen())
            assertEquals(1, previewCaptures)
            assertEquals(1, legacyCalls)
            assertEquals(VoiceTurnPhase.FAILED, controller.state.value.phase)

            assertEquals(SttResult.Text("no"), adapter.listenForConfirmation())
            assertEquals(1, legacyConfirmations)
            assertEquals(1, previewCaptures)
        }
    }

    private class MarkerScorer : VadFrameScorer {
        override val isSileroOnnx = false
        override fun score(frame512: ShortArray): Float = if (frame512.first() >= 1000) 0.9f else 0.01f
        override fun reset() = Unit
    }

    private companion object {
        val speech = SpeechRequest(
            languageCode = "en-IN",
            silenceDurationMs = 320,
            startTimeoutMs = 2_000,
            maxUtteranceMs = 3_000,
            preferOffline = true,
        )

        fun samplesFor(marker: Int): ShortArray = ShortArray(512) { index -> (marker xor index).toShort() }
        fun frame(marker: Int, gated: Boolean = false) =
            VoicePcmFrame(samplesFor(marker), rms = if (marker >= 1000) 0.2f else 0.01f, gated = gated)

        fun sampleStream(markers: List<Int>): ShortArray = ShortArray(markers.size * 512).also { buffer ->
            markers.forEachIndexed { index, marker -> samplesFor(marker).copyInto(buffer, index * 512) }
        }
    }
}

