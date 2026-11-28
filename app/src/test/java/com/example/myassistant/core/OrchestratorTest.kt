package com.example.myassistant.core

import android.content.Context
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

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

val stubContext = object : SkillContext {
    override val appContext: Context get() = error("No Android context in unit tests")
}

@OptIn(ExperimentalCoroutinesApi::class)
class OrchestratorTest {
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
    fun stt_failure_speaks_error() = runTest {
        val tts = FakeTts()
        val o = Orchestrator(
            FakeStt(ArrayDeque(listOf(SttResult.Failure(SttFailure.NO_MATCH)))), tts,
            SkillRouter(emptyList()), stubContext, this,
        )
        o.onTrigger(); advanceUntilIdle()
        assertEquals(listOf(Spoken.DIDNT_CATCH), tts.spoken)
    }
}
