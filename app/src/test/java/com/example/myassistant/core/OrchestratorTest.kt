package com.example.myassistant.core

import android.content.Context
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
    fun confirmation_retries_silence_and_accepts_yes() = runTest {
        val tts = FakeTts()
        val stt = FakeStt(ArrayDeque(listOf(
            SttResult.Text("delete everything"), SttResult.Failure(SttFailure.NO_MATCH),
            SttResult.Text("Yes please!"),
        )))
        val o = Orchestrator(stt, tts, SkillRouter(listOf(AskSkill())), stubContext, this)
        o.onTrigger()
        advanceUntilIdle()
        assertEquals(listOf("Are you sure?", "I didn't catch that. Say yes to confirm or no to cancel.", "Deleted."), tts.spoken)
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
    fun confirmation_does_not_treat_please_as_approval() = runTest {
        val tts = FakeTts()
        val stt = FakeStt(ArrayDeque(listOf(
            SttResult.Text("delete everything"), SttResult.Text("please"),
            SttResult.Text("no, don't do it"),
        )))
        val o = Orchestrator(stt, tts, SkillRouter(listOf(AskSkill())), stubContext, this)
        o.onTrigger()
        advanceUntilIdle()
        assertEquals(listOf("Are you sure?", "Please say yes to confirm or no to cancel.", Spoken.CANCELLED), tts.spoken)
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

    private companion object {
        const val PHONE_PERMISSION = "android.permission.CALL_PHONE"
    }
}
