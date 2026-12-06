package com.example.myassistant.ui

import com.example.myassistant.core.FakeLlmEngine
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.SttFailure
import com.example.myassistant.core.SttResult
import com.example.myassistant.llm.InterpreterLanguage
import com.example.myassistant.llm.LocalTranslator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InterpreterSessionTest {
    private val te = InterpreterLanguage.TELUGU
    private val en = InterpreterLanguage.ENGLISH

    private class FakeStt(vararg results: SttResult) {
        val queue = ArrayDeque(results.toList())
        val calls = mutableListOf<InterpreterLanguage>()
        var gate: CompletableDeferred<Unit>? = null
        suspend fun listen(language: InterpreterLanguage, @Suppress("UNUSED_PARAMETER") onPartial: (String) -> Unit): SttResult {
            calls += language
            gate?.await()
            return if (queue.isEmpty()) SttResult.Failure(SttFailure.NO_MATCH) else queue.removeFirst()
        }
    }

    private class FakeSpeak {
        val calls = mutableListOf<Pair<String, InterpreterLanguage>>()
        var gate: CompletableDeferred<Unit>? = null
        var phaseAtSpeak: InterpreterSession.Phase? = null
        var session: InterpreterSession? = null
        suspend fun speak(text: String, language: InterpreterLanguage) {
            phaseAtSpeak = session?.phase?.value
            calls += text to language
            gate?.await()
        }
    }

    private fun session(
        stt: FakeStt,
        speak: FakeSpeak,
        llm: LlmEngine = FakeLlmEngine(listOf("Hello")),
        voiceAvailable: Boolean = true,
        scope: kotlinx.coroutines.CoroutineScope,
    ): InterpreterSession {
        val s = InterpreterSession(
            listen = { language, partial, _ -> stt.listen(language, partial) },
            speak = speak::speak,
            translator = LocalTranslator(llm, { true }),
            scope = scope,
            voiceAvailable = { voiceAvailable },
        )
        speak.session = s
        return s
    }

    @Test fun second_speaker_cannot_start_while_first_is_listening() = runTest {
        val stt = FakeStt(SttResult.Text("నమస్కారం"))
        stt.gate = CompletableDeferred()
        val speak = FakeSpeak()
        val s = session(stt, speak, scope = this)
        assertTrue(s.startTurn(te))
        runCurrent()
        assertEquals(InterpreterSession.Phase.LISTENING, s.phase.value)
        assertFalse(s.startTurn(en))
        stt.gate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, s.turns.value.size)
        assertEquals(InterpreterSession.Phase.IDLE, s.phase.value)
        assertTrue(s.startTurn(en))
        advanceUntilIdle()
        assertEquals(listOf(te, en), stt.calls)
    }

    @Test fun microphone_never_listens_while_speaking() = runTest {
        val stt = FakeStt(SttResult.Text("నమస్కారం"))
        val speak = FakeSpeak()
        speak.gate = CompletableDeferred()
        val s = session(stt, speak, scope = this)
        s.startTurn(te)
        advanceUntilIdle()
        assertEquals(InterpreterSession.Phase.SPEAKING, s.phase.value)
        assertEquals(InterpreterSession.Phase.SPEAKING, speak.phaseAtSpeak)
        assertFalse(s.startTurn(en))
        assertEquals(1, stt.calls.size)
        speak.gate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals("Hello" to en, speak.calls.single())
        assertEquals(1, stt.calls.size)
    }

    @Test fun stop_cancels_translation_and_re_enables_buttons() = runTest {
        val stt = FakeStt(SttResult.Text("నమస్కారం"), SttResult.Text("Hello"))
        val gate = CompletableDeferred<Unit>()
        val llm = object : LlmEngine {
            override val isLoaded: Boolean = true
            override suspend fun load() = Unit
            override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flow {
                gate.await()
                emit("Hello")
            }
            override fun unload() = Unit
        }
        val speak = FakeSpeak()
        val s = session(stt, speak, llm, scope = this)
        s.startTurn(te)
        runCurrent() // run to the gated generation without advancing virtual time into the timeout
        assertEquals(InterpreterSession.Phase.TRANSLATING, s.phase.value)
        s.stop()
        assertEquals(InterpreterSession.Phase.IDLE, s.phase.value)
        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(s.turns.value.isEmpty())
        assertTrue(s.startTurn(en))
        advanceUntilIdle()
        assertEquals(1, s.turns.value.size)
    }

    @Test fun clear_discards_every_turn_and_persists_nothing() = runTest {
        val stt = FakeStt(SttResult.Text("one"), SttResult.Text("two"))
        val speak = FakeSpeak()
        val s = session(stt, speak, scope = this)
        s.startTurn(te)
        advanceUntilIdle()
        s.startTurn(en)
        advanceUntilIdle()
        assertEquals(2, s.turns.value.size)
        s.clear()
        assertTrue(s.turns.value.isEmpty())
        s.dispose()
        assertTrue(s.turns.value.isEmpty())
        assertEquals(InterpreterSession.Phase.IDLE, s.phase.value)
    }

    @Test fun unavailable_stt_offers_type_instead_and_typed_turn_works() = runTest {
        val stt = FakeStt(SttResult.Failure(SttFailure.UNAVAILABLE))
        val speak = FakeSpeak()
        val s = session(stt, speak, scope = this)
        s.startTurn(te)
        advanceUntilIdle()
        assertTrue(s.message.value!!.contains("Type instead"))
        assertTrue(s.typeInstead(te, "నమస్కారం"))
        advanceUntilIdle()
        val turn = s.turns.value.single()
        assertEquals("నమస్కారం", turn.source)
        assertEquals("Hello", turn.translated)
        assertEquals(1, stt.calls.size)
    }

    @Test fun missing_voice_shows_banner_and_still_displays_text() = runTest {
        val stt = FakeStt(SttResult.Text("నమస్కారం"))
        val speak = FakeSpeak()
        val s = session(stt, speak, voiceAvailable = false, scope = this)
        s.startTurn(te)
        advanceUntilIdle()
        assertTrue(s.message.value!!.contains("offline voice"))
        assertEquals(1, s.turns.value.size)
        assertTrue(speak.calls.isEmpty())
    }

    @Test fun retry_re_listens_for_the_same_speaker() = runTest {
        val stt = FakeStt(SttResult.Failure(SttFailure.NO_MATCH), SttResult.Text("నమస్కారం"))
        val speak = FakeSpeak()
        val s = session(stt, speak, scope = this)
        s.startTurn(te)
        advanceUntilIdle()
        assertTrue(s.message.value!!.contains("Retry"))
        assertTrue(s.retry())
        advanceUntilIdle()
        assertEquals(listOf(te, te), stt.calls)
        assertEquals(1, s.turns.value.size)
    }

    @Test fun permission_failure_is_explained() = runTest {
        val stt = FakeStt(SttResult.Failure(SttFailure.NO_PERMISSION))
        val s = session(stt, FakeSpeak(), scope = this)
        s.startTurn(te)
        advanceUntilIdle()
        assertTrue(s.message.value!!.contains("Microphone permission"))
        assertEquals(InterpreterSession.Phase.IDLE, s.phase.value)
    }

    @Test
    fun replay_speaks_previous_translation_and_returns_idle() = runTest {
        val spoken = mutableListOf<Pair<String, InterpreterLanguage>>()
        val session = InterpreterSession(
            listen = { _, _, _ -> SttResult.Text("hello") },
            speak = { text, lang -> spoken += text to lang },
            translator = LocalTranslator(FakeLlmEngine(listOf("నమస్కారం")), { true }),
            scope = this,
        )
        session.typeInstead(InterpreterLanguage.ENGLISH, "hello")
        advanceUntilIdle()
        val turn = session.turns.value.single()
        assertTrue(session.replay(turn))
        advanceUntilIdle()
        assertEquals(2, spoken.size)
        assertEquals("నమస్కారం" to InterpreterLanguage.TELUGU, spoken.last())
        assertEquals(InterpreterSession.Phase.IDLE, session.phase.value)
    }

    @Test
    fun auto_turn_hands_off_to_opposite_speaker_after_spoken_turn() = runTest {
        val speakers = mutableListOf<InterpreterLanguage>()
        val session = InterpreterSession(
            listen = { lang, _, _ ->
                speakers += lang
                if (speakers.size == 1) SttResult.Text("hello") else SttResult.Failure(SttFailure.NO_MATCH)
            },
            speak = { _, _ -> },
            translator = LocalTranslator(FakeLlmEngine(listOf("నమస్కారం")), { true }),
            scope = this,
            autoTurnDelayMs = 0L,
        )
        session.setAutoTurn(true)
        session.startTurn(InterpreterLanguage.ENGLISH)
        advanceUntilIdle()
        assertEquals(listOf(InterpreterLanguage.ENGLISH, InterpreterLanguage.TELUGU), speakers)
        assertEquals(InterpreterSession.Phase.IDLE, session.phase.value)
    }
}
