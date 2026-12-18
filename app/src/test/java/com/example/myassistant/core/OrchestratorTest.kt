package com.example.myassistant.core

import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class FakeStt(private val results: ArrayDeque<SttResult>) : SttEngine {
    override suspend fun listen(): SttResult = results.removeFirst()
    override fun cancel() {}
}

class FakeTts : TtsEngine {
    val spoken = mutableListOf<String>()
    override suspend fun speak(text: String) { spoken += text }
    override fun stop() {}
}

class EchoSkill : Skill {
    override val id = "echo"
    override fun match(utterance: Utterance) =
        if (utterance.text.startsWith("echo ")) Match(1f, mapOf("t" to utterance.text.removePrefix("echo "))) else null
    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match) =
        AssistantResponse(match.slots.getValue("t"))
}

class AskSkill : Skill {   // exercises PendingAction + Confirm
    override val id = "ask"
    override fun match(utterance: Utterance) = if (utterance.text == "delete everything") Match(1f) else null
    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match) =
        AssistantResponse("Are you sure?", pending = Confirm(onYes = { AssistantResponse("Deleted.") }))
}

class SilentSkill : Skill {   // simulates a streaming skill that already spoke
    override val id = "silent"
    override fun match(utterance: Utterance) = if (utterance.text == "stream") Match(1f) else null
    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match) =
        AssistantResponse(spoken = "", display = "shown on screen")
}

val stubContext = object : SkillContext {
    override val appContext: Context get() = error("No Android context in unit tests")
}

@OptIn(ExperimentalCoroutinesApi::class)
class OrchestratorTest {
    @Test
    fun live_tap_interruption_resumes_two_followups_until_explicit_stop() = runTest {
        val speech = FakeStt(ArrayDeque(listOf(
            SttResult.Text("echo initial"),
            SttResult.Text("echo next"),
            SttResult.Text("echo another"),
            SttResult.Text("stop listening"),
        )))
        val spoken = mutableListOf<String>()
        val voice = object : TtsEngine {
            override suspend fun speak(text: String) {
                spoken += text
                if (text == "initial") awaitCancellation()
            }

            override fun stop() = Unit
        }
        val assistant = Orchestrator(speech, voice, SkillRouter(listOf(EchoSkill())), stubContext, this)
        assistant.startLiveVoice()
        runCurrent()
        assertEquals(AssistantState.SPEAKING, assistant.state.value)
        assistant.onTalk()
        runCurrent()
        assertTrue(assistant.liveVoiceActive.value)
        advanceUntilIdle()
        assertEquals(listOf("initial", "next", "another", "Okay."), spoken)
        assertFalse(assistant.liveVoiceActive.value)
    }

    @Test
    fun stale_mic_grants_cannot_restart_capture_or_interrupt_a_new_turn() = runTest {
        val clock = TestTimeSource()
        val mic = "android.permission.RECORD_AUDIO"
        val results = ArrayDeque<SttResult>(List(4) { SttResult.Failure(SttFailure.NO_PERMISSION) })
        val tts = FakeTts()
        val assistant = Orchestrator(FakeStt(results), tts, SkillRouter(listOf(EchoSkill())), stubContext, this, clock = clock)
        assistant.onTrigger()
        advanceUntilIdle()
        assistant.cancel()
        assistant.onPermissionResult(mic, true)
        advanceUntilIdle()
        assertEquals(3, results.size)
        assistant.onTrigger()
        advanceUntilIdle()
        clock += 45.seconds
        assistant.onPermissionResult(mic, true)
        advanceUntilIdle()
        assertEquals(2, results.size)
        assistant.onTrigger()
        advanceUntilIdle()
        assistant.onPermissionResult(mic, false)
        assistant.onPermissionResult(mic, true)
        advanceUntilIdle()
        assertEquals(1, results.size)
        assistant.onTrigger()
        advanceUntilIdle()
        val replies = mutableListOf<String>()
        backgroundScope.launch {
            assistant.events.collect { if (it is AssistantEvent.Responded) replies += it.response.display }
        }
        runCurrent()
        assistant.onText("echo typed")
        assistant.onPermissionResult(mic, true)
        runCurrent()
        assertEquals(listOf("typed"), replies)
        assertEquals(4, tts.spoken.size)
        assertEquals(AssistantState.IDLE, assistant.state.value)
    }

    @Test
    fun live_noise_and_timeouts_share_one_retry_until_a_real_turn() = runTest {
        val results = ArrayDeque(listOf(
            SttResult.Text("(Music)"), SttResult.Text("echo recovered"),
            SttResult.Failure(SttFailure.TIMEOUT), SttResult.Text("[BLANK_AUDIO]"),
            SttResult.Text("echo next"),
        ))
        val tts = FakeTts()
        val assistant = Orchestrator(FakeStt(results), tts, SkillRouter(listOf(EchoSkill())), stubContext, this)
        assistant.startLiveVoice()
        advanceUntilIdle()
        assertEquals(listOf("recovered"), tts.spoken)
        assertEquals(1, results.size)
        assertFalse(assistant.liveVoiceActive.value)
        assistant.onTalk()
        advanceUntilIdle()
        assertEquals(listOf("recovered", "next"), tts.spoken)
    }

    @Test
    fun a_grant_retries_only_once_even_when_the_device_still_denies_recording() = runTest {
        val results = ArrayDeque<SttResult>(List(2) { SttResult.Failure(SttFailure.NO_PERMISSION) })
        val tts = FakeTts()
        val assistant = Orchestrator(FakeStt(results), tts, SkillRouter(listOf(EchoSkill())), stubContext, this)
        assistant.onTalk()
        advanceUntilIdle()
        repeat(2) {
            assistant.onPermissionResult("android.permission.RECORD_AUDIO", true)
            advanceUntilIdle()
        }
        assertEquals(listOf(Spoken.NEED_MIC, Spoken.NEED_MIC), tts.spoken)
        assertEquals(AssistantState.IDLE, assistant.state.value)
    }

    @Test
    fun live_interruption_reuses_captured_speech_without_reopening_the_mic() = runTest {
        var listenCount = 0
        val stt = object : SttEngine {
            override suspend fun listen(): SttResult {
                listenCount++
                return if (listenCount == 1) SttResult.Text("echo long answer") else SttResult.Failure(SttFailure.TIMEOUT)
            }
            override fun cancel() = Unit
        }
        val spoken = mutableListOf<String>()
        val tts = object : TtsEngine {
            override suspend fun speak(text: String) {
                spoken += text
                if (text == "long answer") awaitCancellation()
            }
            override fun stop() = Unit
        }
        val pcm = shortArrayOf(10, 20, 30)
        val assistant = Orchestrator(
            stt, tts, SkillRouter(listOf(EchoSkill())), stubContext, this,
            bargeInMonitor = { _, interrupt -> if (interrupt()) pcm else null },
            decodeInterruption = { recording ->
                assertTrue(recording === pcm)
                assertEquals(1, listenCount)
                SttResult.Text("stop listening")
            },
        )
        assistant.startLiveVoice()
        advanceUntilIdle()
        assertEquals(listOf("long answer", "Okay."), spoken)
        assertTrue(pcm.all { it == 0.toShort() })
        assertEquals(1, listenCount)
    }

    @Test
    fun live_approval_does_not_accept_overlapping_audio_but_keeps_post_prompt_voice() = runTest {
        val promptStarted = CompletableDeferred<Unit>()
        val finishPrompt = CompletableDeferred<Unit>()
        var promptFinished = false
        var acceptedAfterPrompt = false
        var listenCount = 0
        var overlappedCapture = false
        val stt = object : SttEngine {
            override suspend fun listen(): SttResult =
                if (listenCount++ == 0) SttResult.Text("delete everything") else SttResult.Text("stop listening")

            override suspend fun listenForConfirmation(): SttResult {
                acceptedAfterPrompt = promptFinished
                return SttResult.Text("yes")
            }

            override fun cancel() = Unit
        }
        val spoken = mutableListOf<String>()
        val tts = object : TtsEngine {
            override suspend fun speak(text: String) {
                spoken += text
                if (text == "Are you sure?") {
                    promptStarted.complete(Unit)
                    finishPrompt.await()
                    promptFinished = true
                }
            }

            override fun stop() = Unit
        }
        val assistant = Orchestrator(
            stt, tts, SkillRouter(listOf(AskSkill())), stubContext, this,
            bargeInMonitor = { _, interrupt ->
                if (!promptFinished) overlappedCapture = true
                if (interrupt()) shortArrayOf(1, 2, 3) else null
            },
            decodeInterruption = { SttResult.Text("yes") },
        )
        assistant.startLiveVoice()
        promptStarted.await()
        runCurrent()
        assertFalse(overlappedCapture)
        assertFalse(acceptedAfterPrompt)
        finishPrompt.complete(Unit)
        advanceUntilIdle()
        assertTrue(acceptedAfterPrompt)
        assertEquals(listOf("Are you sure?", "Deleted.", "Okay."), spoken)
    }

    @Test
    fun mic_transcript_edit_is_explicit_and_submits_once_as_a_new_turn() = runTest {
        val speech = FakeStt(ArrayDeque(listOf(SttResult.Text("echo original transcript"))))
        val assistant = Orchestrator(speech, FakeTts(), SkillRouter(listOf(EchoSkill())), stubContext, this)
        val events = mutableListOf<AssistantEvent>()
        backgroundScope.launch { assistant.events.collect { events += it } }
        runCurrent()

        assistant.onTrigger()
        advanceUntilIdle()
        runCurrent()
        val correction = checkNotNull(assistant.transcriptCorrection.value)
        assertEquals("echo original transcript", correction.text)
        assertEquals(correction, assistant.beginTranscriptCorrection(correction.id))
        assertFalse(assistant.submitTranscriptCorrection(correction.id, " "))
        assertEquals(listOf(AssistantEvent.Heard(correction.text)), events.filterIsInstance<AssistantEvent.Heard>())

        assertTrue(assistant.submitTranscriptCorrection(correction.id, "echo edited transcript"))
        assertFalse(assistant.submitTranscriptCorrection(correction.id, "echo duplicate"))
        advanceUntilIdle()
        runCurrent()
        assertEquals(listOf("echo original transcript", "echo edited transcript"),
            events.filterIsInstance<AssistantEvent.Heard>().map { it.text })
        assertEquals("edited transcript", events.filterIsInstance<AssistantEvent.Responded>().last().response.display)
        assertNull(assistant.transcriptCorrection.value)
    }

    @Test
    fun correction_never_answers_new_approval_or_permission_and_typed_text_is_not_a_mic_turn() = runTest {
        val speech = FakeStt(ArrayDeque(listOf(
            SttResult.Text("echo original transcript"),
            SttResult.Text("request access"),
        )))
        val requestPermission = object : Skill {
            override val id = "request-access"
            override fun match(utterance: Utterance) = Match(1f).takeIf { utterance.text == "request access" }
            override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match) =
                AssistantResponse("Access needed", needsPermission = "example.permission.TEST")
        }
        val assistant = Orchestrator(
            speech, FakeTts(), SkillRouter(listOf(EchoSkill(), AskSkill(), requestPermission)), stubContext, this,
            clock = TestTimeSource(),
        )
        assistant.onText("echo typed first")
        runCurrent()
        assertNull(assistant.transcriptCorrection.value)
        assistant.onTrigger()
        runCurrent()
        val correction = checkNotNull(assistant.transcriptCorrection.value)
        assistant.onText("delete everything")
        runCurrent()
        val approval = checkNotNull(assistant.approval.value)
        assertNull(assistant.beginTranscriptCorrection(correction.id))
        assertFalse(assistant.submitTranscriptCorrection(correction.id, "yes"))
        assertEquals(approval, assistant.approval.value)
        assistant.onApproval(approval.id, false)
        runCurrent()
        assertNull(assistant.transcriptCorrection.value)

        assistant.onTrigger()
        runCurrent()
        assertNull(assistant.transcriptCorrection.value)
        assertFalse(assistant.submitTranscriptCorrection(correction.id, "echo stale"))
    }

    @Test
    fun editing_in_live_voice_ends_capture_and_routes_nothing_until_explicit_send() = runTest {
        var listenCount = 0
        var captureStopped = false
        val speech = object : SttEngine {
            override suspend fun listen(): SttResult {
                if (listenCount++ == 0) return SttResult.Text("echo from mic")
                try { awaitCancellation() } finally { captureStopped = true }
            }
            override fun cancel() = Unit
        }
        val assistant = Orchestrator(speech, FakeTts(), SkillRouter(listOf(EchoSkill())), stubContext, this)
        val events = mutableListOf<AssistantEvent>()
        backgroundScope.launch { assistant.events.collect { events += it } }
        runCurrent()
        assistant.startLiveVoice()
        advanceTimeBy(250)
        runCurrent()
        assertTrue(assistant.liveVoiceActive.value)
        assertEquals(2, listenCount)
        val correction = checkNotNull(assistant.transcriptCorrection.value)
        assertFalse(assistant.submitTranscriptCorrection(correction.id, "echo should not send"))
        assertEquals(correction, assistant.beginTranscriptCorrection(correction.id))
        runCurrent()
        assertFalse(assistant.liveVoiceActive.value)
        assertTrue(captureStopped)
        assertEquals(listOf(AssistantEvent.Heard("echo from mic")), events.filterIsInstance<AssistantEvent.Heard>())
        assertTrue(assistant.submitTranscriptCorrection(correction.id, "echo fixed"))
        advanceUntilIdle()
        runCurrent()
        assertEquals(listOf("echo from mic", "echo fixed"), events.filterIsInstance<AssistantEvent.Heard>().map { it.text })
    }

    @Test
    fun missed_chat_speech_is_displayed_and_spoken() = runTest {
        val stt = FakeStt(ArrayDeque(listOf(SttResult.Failure(SttFailure.NO_MATCH))))
        val tts = FakeTts()
        val assistant = Orchestrator(stt, tts, SkillRouter(emptyList()), stubContext, this)
        val events = mutableListOf<AssistantEvent>()
        backgroundScope.launch { assistant.events.collect { events += it } }
        runCurrent()

        assistant.onTrigger()
        advanceUntilIdle()
        runCurrent()

        assertEquals(listOf(AssistantEvent.Responded(AssistantResponse(Spoken.DIDNT_CATCH))), events)
        assertEquals(listOf(Spoken.DIDNT_CATCH), tts.spoken)
    }

    @Test
    fun wake_turn_retries_one_missed_command_after_a_spoken_prompt() = runTest {
        val stt = object : SttEngine {
            var attempts = 0
            override suspend fun listen(): SttResult {
                assertNotNull(currentCoroutineContext()[WakeCommandCapture.Key])
                attempts++
                return if (attempts == 1) SttResult.Failure(SttFailure.TIMEOUT) else SttResult.Text("echo ready")
            }
            override fun cancel() = Unit
        }
        val tts = FakeTts()
        val assistant = Orchestrator(stt, tts, SkillRouter(listOf(EchoSkill())), stubContext, this)
        assistant.onWakeWord()?.join()
        assertEquals(2, stt.attempts)
        assertEquals(listOf("What's on your mind? Listening.", "Please say that again. Listening.", "ready"), tts.spoken)
    }

    @Test
    fun wake_turn_executes_in_order_and_rejects_a_second_wake_during_playback() = runTest {
        val speaking = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val tts = object : TtsEngine {
            override suspend fun speak(text: String) {
                speaking.complete(Unit)
                release.await()
            }
            override fun stop() = Unit
        }
        val stt = FakeStt(ArrayDeque(listOf(SttResult.Text("echo ready"))))
        val assistant = Orchestrator(stt, tts, SkillRouter(listOf(EchoSkill())), stubContext, this)
        val phases = mutableListOf(VoicePhase.IDLE_WAKEWORD)
        assistant.onVoicePhase = { phases += it }

        assertNotNull(assistant.onWakeWord())
        speaking.await()
        assertNull(assistant.onWakeWord())
        release.complete(Unit)
        advanceUntilIdle()

        assertEquals(
            listOf(VoicePhase.IDLE_WAKEWORD, VoicePhase.SPEAKING, VoicePhase.LISTENING_STT, VoicePhase.PROCESSING,
                VoicePhase.EXECUTING, VoicePhase.SPEAKING, VoicePhase.IDLE_WAKEWORD),
            phases,
        )
    }

    @Test
    fun communication_route_releases_before_playback() = runTest {
        val order = mutableListOf<String>()
        val audio = object : AudioSession {
            override suspend fun prepare() { order += "route" }
            override fun release() { order += "release" }
        }
        val speech = object : TtsEngine {
            override suspend fun speak(text: String) { order += text }
            override fun stop() = Unit
        }
        val input = FakeStt(ArrayDeque(listOf(SttResult.Text("echo ready"))))
        val orchestrator = Orchestrator(input, speech, SkillRouter(listOf(EchoSkill())), stubContext, this, audio)
        orchestrator.onTrigger()
        advanceUntilIdle()
        assertEquals(listOf("route", "release", "ready"), order)
    }

    @Test
    fun confirmed_call_resumes_once_after_phone_permission() = runTest {
        val tts = FakeTts()
        val stt = FakeStt(ArrayDeque(listOf(SttResult.Text("call contact"), SttResult.Text("yes"))))
        val o = Orchestrator(stt, tts, SkillRouter(listOf(CallPermissionSkill())), stubContext, this)
        o.onTrigger()
        advanceUntilIdle()
        assertEquals(listOf("Call contact?", "Allow Phone permission."), tts.spoken)
        o.onPermissionResult(PHONE_PERMISSION, granted = true)
        o.onPermissionResult(PHONE_PERMISSION, granted = true)
        advanceUntilIdle()
        assertEquals(listOf("Call contact?", "Allow Phone permission.", "Calling contact."), tts.spoken)
    }

    @Test
    fun denied_or_expired_phone_permission_cannot_place_the_call() = runTest {
        for (granted in listOf(false, true)) {
            val clock = TestTimeSource()
            val tts = FakeTts()
            val stt = FakeStt(ArrayDeque(listOf(SttResult.Text("call contact"), SttResult.Text("yes"))))
            val o = Orchestrator(stt, tts, SkillRouter(listOf(CallPermissionSkill())), stubContext, this, clock = clock)
            o.onTrigger()
            advanceUntilIdle()
            if (granted) clock += 46.seconds
            o.onPermissionResult(PHONE_PERMISSION, granted)
            advanceUntilIdle()
            val expected = if (granted) "Phone permission enabled. Ask me to call again."
                else "Phone permission was not granted. The call was cancelled."
            assertEquals(listOf("Call contact?", "Allow Phone permission.", expected), tts.spoken)
        }
    }

    @Test
    fun system_assist_greets_before_accepting_a_command() = runTest {
        val tts = FakeTts()
        val stt = FakeStt(ArrayDeque(listOf(SttResult.Text("Echo ready"))))
        val assistant = Orchestrator(stt, tts, SkillRouter(listOf(EchoSkill())), stubContext, this)
        assistant.onSystemAssist()
        advanceUntilIdle()
        assertEquals(listOf("Hello", "ready"), tts.spoken)
        assertEquals(AssistantState.IDLE, assistant.state.value)
    }

    @Test
    fun echo_turn_speaks_reply() = runTest {
        val tts = FakeTts()
        val o = Orchestrator(
            FakeStt(ArrayDeque(listOf(SttResult.Text("Echo hello")))), tts,
            SkillRouter(listOf(EchoSkill())), stubContext, this,
        )
        o.onTrigger(); advanceUntilIdle()
        assertEquals(listOf("hello"), tts.spoken)
        assertEquals(AssistantState.IDLE, o.state.value)
    }

    @Test
    fun confirm_flow_yes_runs_action() = runTest {
        val tts = FakeTts()
        val stt = FakeStt(ArrayDeque(listOf(SttResult.Text("delete everything"), SttResult.Text("yes"))))
        val o = Orchestrator(stt, tts, SkillRouter(listOf(AskSkill())), stubContext, this)
        o.onTrigger(); advanceUntilIdle()
        assertEquals(listOf("Are you sure?", "Deleted."), tts.spoken)
    }

    @Test
    fun approval_tap_interrupts_listening_and_can_claim_a_prompt_only_once() = runTest {
        val tts = FakeTts()
        val listening = CompletableDeferred<Unit>()
        val stt = object : SttEngine {
            override suspend fun listen() = SttResult.Text("delete everything")
            override suspend fun listenForConfirmation(): SttResult {
                listening.complete(Unit)
                awaitCancellation()
            }
            override fun cancel() {}
        }
        val router = SkillRouter(listOf(AskSkill()), localFallback = { _, _ -> error("Unexpected fallback") })
        val o = Orchestrator(stt, tts, router, stubContext, this, clock = testScheduler.timeSource)
        val events = mutableListOf<AssistantEvent>()
        backgroundScope.launch { o.events.collect { events += it } }
        o.onTrigger()
        runCurrent()
        listening.await()
        val prompt = checkNotNull(o.approval.value)
        assertEquals("Are you sure?", prompt.preview)
        o.onApproval(prompt.id, true)
        o.onApproval(prompt.id, true)
        runCurrent()
        assertEquals(1, events.filterIsInstance<AssistantEvent.Responded>().count { it.response.spoken == "Deleted." })
        assertEquals(null, o.approval.value)
        assertEquals(AssistantState.IDLE, o.state.value)
    }

    @Test
    fun stale_and_expired_cards_cannot_confirm_a_new_action() = runTest {
        val o = Orchestrator(
            FakeStt(ArrayDeque()), FakeTts(), SkillRouter(listOf(AskSkill())), stubContext, this,
            clock = testScheduler.timeSource,
        )
        o.onText("delete everything")
        runCurrent()
        val expired = checkNotNull(o.approval.value)
        advanceTimeBy(45_000)
        runCurrent()
        assertEquals(null, o.approval.value)
        o.onApproval(expired.id, true)
        o.onText("delete everything")
        runCurrent()
        val current = checkNotNull(o.approval.value)
        o.onApproval(expired.id, true)
        runCurrent()
        assertEquals(current, o.approval.value)
        o.onApproval(current.id, false)
        runCurrent()
        assertEquals(null, o.approval.value)
    }

    @Test
    fun keyboard_reply_during_spoken_prompt_updates_card_without_losing_preview() = runTest {
        val speechStarted = CompletableDeferred<Unit>()
        val tts = object : TtsEngine {
            override suspend fun speak(text: String) {
                speechStarted.complete(Unit)
                awaitCancellation()
            }
            override fun stop() {}
        }
        val o = Orchestrator(
            FakeStt(ArrayDeque(listOf(SttResult.Text("delete everything")))), tts,
            SkillRouter(listOf(AskSkill())), stubContext, this, clock = testScheduler.timeSource,
        )
        o.onTrigger()
        runCurrent()
        speechStarted.await()
        val first = checkNotNull(o.approval.value)
        o.onText("maybe")
        runCurrent()
        val replacement = checkNotNull(o.approval.value)
        assertEquals(first.preview, replacement.preview)
        o.onApproval(first.id, true)
        assertEquals(replacement, o.approval.value)
        o.onText("no")
        runCurrent()
        assertEquals(null, o.approval.value)
    }

    @Test
    fun talk_interrupts_playback_and_keeps_the_current_confirmation() = runTest {
        val spoken = mutableListOf<String>()
        val tts = object : TtsEngine {
            override suspend fun speak(text: String) {
                spoken += text
                if (text == "Are you sure?") awaitCancellation()
            }
            override fun stop() {}
        }
        val stt = FakeStt(ArrayDeque(listOf(SttResult.Text("delete everything"), SttResult.Text("yes"))))
        val o = Orchestrator(stt, tts, SkillRouter(listOf(AskSkill())), stubContext, this)
        o.onTalk()
        runCurrent()
        assertEquals(AssistantState.SPEAKING, o.state.value)
        o.onTalk()
        runCurrent()
        assertEquals(listOf("Are you sure?", "Deleted."), spoken)
        assertEquals(null, o.approval.value)
        assertEquals(AssistantState.IDLE, o.state.value)
    }

    @Test
    fun live_transcript_is_display_only_and_clears_when_listening_ends() = runTest {
        val finish = CompletableDeferred<SttResult>()
        lateinit var emitPartial: (String) -> Unit
        val stt = object : SttEngine {
            override suspend fun listen(): SttResult = error("Expected transcript-capable listener")
            override suspend fun listen(onPartial: (String) -> Unit): SttResult {
                emitPartial = onPartial
                onPartial("delete everything")
                return finish.await()
            }
            override fun cancel() {}
        }
        val tts = FakeTts()
        val o = Orchestrator(stt, tts, SkillRouter(listOf(AskSkill(), EchoSkill())), stubContext, this)
        o.onTrigger()
        runCurrent()
        assertEquals("delete everything", o.liveTranscript.value)
        assertEquals(null, o.approval.value)
        finish.complete(SttResult.Text("echo hello"))
        runCurrent()
        emitPartial("stale partial")
        assertEquals("", o.liveTranscript.value)
        assertEquals(listOf("hello"), tts.spoken)
    }

    @Test
    fun confirmation_rearms_only_after_tts_finishes_and_uses_its_own_listener() = runTest {
        val promptFinished = CompletableDeferred<Unit>()
        val spoken = mutableListOf<String>()
        var confirmations = 0
        val stt = object : SttEngine {
            override suspend fun listen() = SttResult.Text("delete everything")
            override suspend fun listenForConfirmation(): SttResult {
                confirmations++
                return SttResult.Text("no")
            }
            override fun cancel() {}
        }
        val tts = object : TtsEngine {
            override suspend fun speak(text: String) {
                spoken += text
                if (text == "Are you sure?") promptFinished.await()
            }
            override fun stop() {}
        }
        val o = Orchestrator(stt, tts, SkillRouter(listOf(AskSkill())), stubContext, this)
        o.onTrigger()
        runCurrent()
        assertEquals(AssistantState.SPEAKING, o.state.value)
        assertEquals(0, confirmations)
        promptFinished.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, confirmations)
        assertEquals(listOf("Are you sure?", Spoken.CANCELLED), spoken)
        assertEquals(AssistantState.IDLE, o.state.value)
    }

    @Test
    fun confirmation_that_expires_while_listening_cannot_start_a_different_action() = runTest {
        val clock = TestTimeSource()
        val tts = FakeTts()
        val stt = object : SttEngine {
            override suspend fun listen() = SttResult.Text("delete everything")
            override suspend fun listenForConfirmation(): SttResult {
                clock += 46.seconds
                return SttResult.Text("echo hello")
            }
            override fun cancel() {}
        }
        val o = Orchestrator(stt, tts, SkillRouter(listOf(AskSkill(), EchoSkill())), stubContext, this, clock = clock)
        o.onTrigger()
        advanceUntilIdle()
        assertEquals(listOf("Are you sure?", "That confirmation expired. Ask again to start over."), tts.spoken)
        assertEquals(AssistantState.IDLE, o.state.value)
    }

    @Test
    fun confirmation_retries_silence_and_accepts_yes() = runTest {
        val tts = FakeTts()
        val stt = FakeStt(ArrayDeque(listOf(
            SttResult.Text("delete everything"), SttResult.Failure(SttFailure.NO_MATCH),
            SttResult.Text("Yes please!"),
        )))
        val o = Orchestrator(stt, tts, SkillRouter(listOf(AskSkill())), stubContext, this)
        o.onTrigger()
        advanceUntilIdle()
        assertEquals(listOf("Are you sure?", "Say yes to confirm, no to cancel, or tap a button on screen.", "Deleted."), tts.spoken)
    }

    @Test
    fun live_busy_mic_reports_failure_once_without_retry() = runTest {
        val tts = FakeTts()
        val replies = ArrayDeque<SttResult>(listOf(SttResult.Failure(SttFailure.BUSY), SttResult.Text("unused")))
        val assistant = Orchestrator(FakeStt(replies), tts, SkillRouter(emptyList()), stubContext, this)
        assistant.startLiveVoice()
        advanceUntilIdle()
        assertEquals(listOf(Spoken.BUSY), tts.spoken)
        assertEquals(1, replies.size)
        assertEquals(AssistantState.IDLE, assistant.state.value)
    }

    @Test
    fun each_live_approval_gets_one_retry_and_a_cancel_does_not_approve_the_next_card() = runTest {
        val tts = FakeTts()
        val results = ArrayDeque(listOf(
            SttResult.Text("delete everything"), SttResult.Failure(SttFailure.TIMEOUT), SttResult.Text("no"),
            SttResult.Text("delete everything"), SttResult.Failure(SttFailure.NO_MATCH), SttResult.Text("yes"),
            SttResult.Text("stop listening"),
        ))
        val o = Orchestrator(FakeStt(results), tts, SkillRouter(listOf(AskSkill())), stubContext, this,
            clock = testScheduler.timeSource)
        o.startLiveVoice()
        advanceUntilIdle()
        assertEquals(2, tts.spoken.count { it.startsWith("Say yes to confirm") })
        assertEquals(1, tts.spoken.count { it == Spoken.CANCELLED })
        assertEquals(1, tts.spoken.count { it == "Deleted." })
        assertTrue(results.isEmpty())
        assertNull(o.approval.value)
    }

    @Test
    fun voice_failure_explains_tap_recovery_without_rearming_or_replacing_the_card() = runTest {
        for ((failure, hint) in listOf(
            SttFailure.NO_PERMISSION to "microphone access",
            SttFailure.BUSY to "busy",
            SttFailure.UNAVAILABLE to "recognition",
        )) {
            val replies = ArrayDeque<SttResult>(listOf(SttResult.Failure(failure)))
            val tts = FakeTts()
            val o = Orchestrator(FakeStt(replies), tts, SkillRouter(listOf(AskSkill())), stubContext, this,
                clock = testScheduler.timeSource)
            val events = mutableListOf<AssistantEvent>()
            backgroundScope.launch { o.events.collect { events += it } }
            o.onText("delete everything")
            runCurrent()
            val card = checkNotNull(o.approval.value)
            o.onTalk()
            runCurrent()
            assertEquals(AssistantState.IDLE, o.state.value)
            assertEquals(card, o.approval.value)
            assertTrue(tts.spoken.single().contains(hint))
            assertTrue(tts.spoken.single().contains("Tap Confirm or Cancel"))
            assertTrue(replies.isEmpty())
            assertFalse(events.any { it is AssistantEvent.PermissionNeeded })
            o.onApproval(card.id + 1, true)
            runCurrent()
            assertEquals(card, o.approval.value)
            val confirm = failure == SttFailure.BUSY
            o.onApproval(card.id, confirm)
            o.onApproval(card.id, true)
            runCurrent()
            val spoken = events.filterIsInstance<AssistantEvent.Responded>().map { it.response.spoken }
            assertEquals(if (confirm) 1 else 0, spoken.count { it == "Deleted." })
            assertEquals(if (confirm) 0 else 1, spoken.count { it == Spoken.CANCELLED })
            assertNull(o.approval.value)
        }
    }

    @Test
    fun late_yes_after_cancel_tap_cannot_win_or_authorize_a_replacement() = runTest {
        val stt = object : SttEngine {
            override suspend fun listen() = SttResult.Text("delete everything")
            override suspend fun listenForConfirmation(): SttResult = try {
                awaitCancellation()
            } catch (_: kotlinx.coroutines.CancellationException) {
                SttResult.Text("yes") // A provider delivers a late final despite cancellation.
            }
            override fun cancel() = Unit
        }
        val o = Orchestrator(stt, FakeTts(), SkillRouter(listOf(AskSkill())), stubContext, this,
            clock = testScheduler.timeSource)
        val replies = mutableListOf<String>()
        backgroundScope.launch {
            o.events.collect { if (it is AssistantEvent.Responded) replies += it.response.spoken }
        }
        o.onTrigger()
        advanceTimeBy(201)
        val first = checkNotNull(o.approval.value)
        assertEquals(AssistantState.LISTENING, o.state.value)
        o.onApproval(first.id, false)
        runCurrent()
        assertEquals(Spoken.CANCELLED, replies.last())
        o.onText("delete everything")
        runCurrent()
        val next = checkNotNull(o.approval.value)
        o.onApproval(first.id, true)
        runCurrent()
        assertEquals(next, o.approval.value)
        advanceTimeBy(45_000)
        runCurrent()
        o.onApproval(next.id, true)
        runCurrent()
        assertNull(o.approval.value)
        assertFalse("Deleted." in replies)
    }

    @Test
    fun noise_and_timeout_share_the_same_card_retry_even_after_manual_talk() = runTest {
        val tts = FakeTts()
        val results = ArrayDeque(listOf(
            SttResult.Text("(music)"), SttResult.Failure(SttFailure.TIMEOUT),
            SttResult.Failure(SttFailure.NO_MATCH), SttResult.Text("yes"),
        ))
        val o = Orchestrator(FakeStt(results), tts, SkillRouter(listOf(AskSkill())), stubContext, this,
            clock = testScheduler.timeSource)
        o.onText("delete everything")
        runCurrent()
        val card = checkNotNull(o.approval.value)
        repeat(2) {
            o.onTalk()
            runCurrent()
            assertEquals(card, o.approval.value)
        }
        assertEquals(1, tts.spoken.count { it.startsWith("Say yes to confirm") })
        assertEquals(1, results.size)
        o.onTalk()
        runCurrent()
        assertEquals(1, tts.spoken.count { it == "Deleted." })
        assertNull(o.approval.value)
    }

    @Test
    fun confirmation_survives_restart_after_two_missed_replies() = runTest {
        val tts = FakeTts()
        val stt = FakeStt(ArrayDeque(listOf(
            SttResult.Text("delete everything"), SttResult.Failure(SttFailure.TIMEOUT),
            SttResult.Failure(SttFailure.BUSY), SttResult.Text("yes"), SttResult.Text("yes"),
        )))
        val router = SkillRouter(listOf(AskSkill()), localFallback = { _, _ ->
            error("Confirmation replies must never reach Gemma")
        })
        val o = Orchestrator(stt, tts, router, stubContext, this, clock = testScheduler.timeSource)
        o.onTrigger()
        advanceTimeBy(1_000) // Restart while the 45-second card is still visible.
        assertEquals(AssistantState.IDLE, o.state.value)
        assertNotNull(o.approval.value)
        o.onTrigger()
        advanceUntilIdle()
        assertEquals("Deleted.", tts.spoken.last())
        o.onTrigger()
        advanceUntilIdle()
        assertEquals("There is no action waiting for confirmation.", tts.spoken.last())
        assertEquals(1, tts.spoken.count { it == "Deleted." })
    }

    @Test
    fun confirmation_never_approves_a_different_request() = runTest {
        for (reply in listOf("please", "call someone else", "send a different message", "yes but call someone else")) {
            val tts = FakeTts()
            val stt = FakeStt(ArrayDeque(listOf(
                SttResult.Text("delete everything"), SttResult.Text(reply), SttResult.Text("no, don't do it"),
            )))
            val o = Orchestrator(stt, tts, SkillRouter(listOf(AskSkill())), stubContext, this)
            o.onTrigger()
            advanceUntilIdle()
            assertEquals(reply, listOf("Are you sure?", "Please say yes to confirm or no to cancel.", Spoken.CANCELLED), tts.spoken)
        }
    }

    @Test
    fun expired_confirmation_cannot_run_action() = runTest {
        val clock = TestTimeSource()
        val tts = FakeTts()
        val stt = FakeStt(ArrayDeque(listOf(
            SttResult.Text("delete everything"), SttResult.Failure(SttFailure.TIMEOUT),
            SttResult.Failure(SttFailure.TIMEOUT), SttResult.Text("yes"),
        )))
        val o = Orchestrator(stt, tts, SkillRouter(listOf(AskSkill())), stubContext, this, clock = clock)
        o.onTrigger()
        advanceUntilIdle()
        clock += 46.seconds
        o.onTrigger()
        advanceUntilIdle()
        assertEquals("There is no action waiting for confirmation.", tts.spoken.last())
        assertEquals(0, tts.spoken.count { it == "Deleted." })
    }

    @Test
    fun stt_failure_speaks_error() = runTest {
        val tts = FakeTts()
        val o = Orchestrator(
            FakeStt(ArrayDeque(listOf(SttResult.Failure(SttFailure.NO_MATCH)))), tts,
            SkillRouter(emptyList()), stubContext, this,
        )
        o.onTrigger(); advanceUntilIdle()
        assertEquals(listOf(Spoken.DIDNT_CATCH), tts.spoken)
    }

    @Test
    fun blank_spoken_is_not_spoken() = runTest {
        val tts = FakeTts()
        val o = Orchestrator(
            FakeStt(ArrayDeque(listOf(SttResult.Text("stream")))), tts,
            SkillRouter(listOf(SilentSkill())), stubContext, this,
        )
        o.onTrigger(); advanceUntilIdle()
        assertEquals(emptyList<String>(), tts.spoken)
        assertEquals(AssistantState.IDLE, o.state.value)
    }

    @Test
    fun continuous_voice_chat_stays_open_across_turns_and_exits_quietly_on_silence() = runTest {
        val tts = FakeTts()
        val stt = FakeStt(ArrayDeque(listOf(
            SttResult.Text("Echo first"),
            SttResult.Text("Echo second"),
            SttResult.Failure(SttFailure.TIMEOUT),
        )))
        val o = Orchestrator(
            stt, tts, SkillRouter(listOf(EchoSkill())), stubContext, this,
            continuousVoice = { true },
        )
        o.onTrigger()
        advanceUntilIdle()
        assertEquals(listOf("first", "second"), tts.spoken)
        assertEquals(AssistantState.IDLE, o.state.value)
    }

    @Test
    fun custom_user_display_name_is_used_in_greetings() = runTest {
        val tts = FakeTts()
        val assistant = Orchestrator(
            FakeStt(ArrayDeque(listOf(SttResult.Text("Echo one"), SttResult.Text("Echo two")))),
            tts,
            SkillRouter(listOf(EchoSkill())),
            stubContext,
            this,
            userDisplayName = { "Sai" },
        )
        assistant.onWakeWord()?.join()
        assistant.onSystemAssist()
        advanceUntilIdle()
        assertEquals(
            listOf("Hey Sai. What's on your mind? Listening.", "one", "Hello Sai", "two"),
            tts.spoken,
        )
    }

    private class CallPermissionSkill : Skill {
        override val id = "call"
        override fun match(utterance: Utterance): Match = Match(1f)
        override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match) =
            AssistantResponse("Call contact?", pending = Confirm(onYes = {
                AssistantResponse(
                    "Allow Phone permission.", needsPermission = PHONE_PERMISSION,
                    afterPermissionGranted = { AssistantResponse("Calling contact.") },
                )
            }))
    }

    @Test
    fun ignores_non_speech_sound_tags_and_stops_continuous_loop() = runTest {
        assertTrue(Orchestrator.isNonSpeechNoise("(Music)"))
        assertTrue(Orchestrator.isNonSpeechNoise("(crickets chirping)"))
        assertTrue(Orchestrator.isNonSpeechNoise("(whistling)"))
        assertTrue(Orchestrator.isNonSpeechNoise("[BLANK_AUDIO]"))
        assertTrue(Orchestrator.isNonSpeechNoise("I"))
        assertFalse(Orchestrator.isNonSpeechNoise("play music"))
        assertFalse(Orchestrator.isNonSpeechNoise("call Vamsi"))
    }

    private companion object {
        const val PHONE_PERMISSION = "android.permission.CALL_PHONE"
    }
}
