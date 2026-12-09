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
    fun confirmation_survives_restart_after_two_missed_replies() = runTest {
        val tts = FakeTts()
        val stt = FakeStt(ArrayDeque(listOf(
            SttResult.Text("delete everything"), SttResult.Failure(SttFailure.TIMEOUT),
            SttResult.Failure(SttFailure.BUSY), SttResult.Text("yes"), SttResult.Text("yes"),
        )))
        val router = SkillRouter(listOf(AskSkill()), localFallback = { _, _ ->
            error("Confirmation replies must never reach Gemma")
        })
        val o = Orchestrator(stt, tts, router, stubContext, this)
        o.onTrigger()
        advanceUntilIdle()
        assertEquals(AssistantState.IDLE, o.state.value)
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
