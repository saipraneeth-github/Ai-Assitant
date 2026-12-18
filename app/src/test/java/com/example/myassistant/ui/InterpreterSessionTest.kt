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
        var successful = true
        suspend fun speak(text: String, language: InterpreterLanguage): Boolean {
            phaseAtSpeak = session?.phase?.value
            calls += text to language
            gate?.await()
            return successful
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

    @Test fun background_translation_restarts_silently_once_and_never_reopens_the_mic() = runTest {
        val stt = FakeStt(SttResult.Text("నమస్కారం"))
        val speaker = FakeSpeak()
        var calls = 0
        val model = object : LlmEngine {
            override val isLoaded = true
            override suspend fun load() = Unit
            override fun unload() = Unit
            override fun generateStream(prompt: String, maxTokens: Int) = flow {
                if (++calls == 1) kotlinx.coroutines.awaitCancellation()
                emit("Hello")
            }
        }
        val s = session(stt, speaker, model, scope = this)
        s.setAutoTurn(true)
        s.startTurn(te)
        runCurrent()
        s.background()
        advanceUntilIdle()
        assertEquals("నమస్కారం", s.draft.value?.text)
        assertTrue(s.turns.value.isEmpty())
        s.foreground()
        s.foreground()
        advanceUntilIdle()
        assertEquals("Hello", s.turns.value.single().translated)
        assertTrue(speaker.calls.isEmpty())
        assertEquals(1, stt.calls.size)
        assertFalse(s.autoTurn.value)
        assertEquals(2, calls)
    }

    @Test fun rejected_source_can_be_edited_without_recapture_and_clears_on_pair_switch() = runTest {
        val mic = FakeStt(SttResult.Text("wrong alphabet"))
        val session = session(mic, FakeSpeak(), scope = this)
        session.startTurn(te)
        advanceUntilIdle()
        assertEquals(InterpreterSession.Draft(te, "wrong alphabet"), session.draft.value)
        assertTrue(session.turns.value.isEmpty())
        assertTrue(session.typeInstead(te, "Namaskaram"))
        advanceUntilIdle()
        assertEquals(listOf(te), mic.calls)
        assertEquals("Namaskaram", session.turns.value.single().source)
        assertEquals(null, session.draft.value)
        session.typeInstead(en, "Cannot translate")
        advanceUntilIdle()
        assertEquals("Cannot translate", session.draft.value?.text)
        session.swapLanguages()
        assertEquals(null, session.draft.value)
    }

    @Test fun exiting_discards_replay_auto_turn_and_late_capture_callbacks() = runTest {
        var partial: (String) -> Unit = {}
        var level: (Float) -> Unit = {}
        val s = InterpreterSession(
            listen = { _, text, rms ->
                partial = text
                level = rms
                kotlinx.coroutines.awaitCancellation()
            },
            speak = { _, _ -> true },
            translator = LocalTranslator(FakeLlmEngine(listOf("Hello")), { true }),
            scope = this,
        )
        s.typeInstead(te, "Namaskaram")
        advanceUntilIdle()
        val old = s.turns.value.single()
        s.setAutoTurn(true)
        s.startTurn(te)
        runCurrent()
        s.dispose()
        partial("stale")
        level(0.9f)
        advanceUntilIdle()
        assertTrue(s.turns.value.isEmpty())
        assertFalse(s.replay(old))
        assertFalse(s.autoTurn.value)
        assertEquals("", s.partial.value)
        assertEquals(0f, s.voiceLevel.value)
        assertEquals(null, s.displayedTurn.value)
        assertEquals(null, s.draft.value)
        assertEquals(InterpreterSession.Phase.IDLE, s.phase.value)
    }

    @Test fun note_label_follows_recorded_pairs_not_current_selector() {
        val a = InterpreterSession.Turn(te, en, "a", "b")
        val b = InterpreterSession.Turn(en, te, "c", "d")
        val c = InterpreterSession.Turn(en, InterpreterLanguage.ODIA, "e", "f")
        assertTrue(formatInterpreterTranscript(listOf(a, b)).startsWith("Interpreter (Telugu <-> English)"))
        val mixed = formatInterpreterTranscript(listOf(a, c))
        assertTrue(mixed.startsWith("Interpreter (multiple language pairs)"))
        assertTrue(mixed.contains("Telugu: a"))
        assertTrue(mixed.contains("Odia: f"))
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
        assertEquals(en, s.activeSpeaker.value)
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
                emit(if ("to Telugu" in prompt) "\u0C39\u0C32\u0C4B" else "Hello")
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
        val stt = FakeStt(SttResult.Text("\u0C39\u0C32\u0C4B"), SttResult.Text("Hello"))
        val speak = FakeSpeak()
        val llm = object : LlmEngine {
            override val isLoaded: Boolean = true
            override suspend fun load() = Unit
            override fun unload() = Unit
            override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flow {
                emit(if ("to Telugu" in prompt) "\u0C39\u0C32\u0C4B" else "Hello")
            }
        }
        val s = session(stt, speak, llm, scope = this)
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

    @Test fun wrong_script_speech_stops_auto_turn_without_translation_or_recording_again() = runTest {
        val stt = FakeStt(SttResult.Text("A different English sentence"))
        val speak = FakeSpeak()
        val llm = FakeLlmEngine(listOf("unused"))
        val s = session(stt, speak, llm, scope = this)
        s.setBottomLanguage(InterpreterLanguage.ODIA)
        s.setAutoTurn(true)
        s.startTurn(te)
        advanceUntilIdle()
        assertEquals(listOf(te), stt.calls)
        assertEquals(0, llm.loadCount)
        assertTrue(s.turns.value.isEmpty())
        assertTrue(speak.calls.isEmpty())
        assertTrue(s.message.value.orEmpty().contains("Telugu"))
        assertTrue(s.message.value.orEmpty().contains("Type"))
    }

    @Test fun mixed_native_speech_and_typed_transliteration_both_work() = runTest {
        val stt = FakeStt(SttResult.Text("Ravi \u0C0E\u0C15\u0C4D\u0C15\u0C21?"))
        val s = session(stt, FakeSpeak(), FakeLlmEngine(listOf("Where is Ravi?")), scope = this)
        s.startTurn(te)
        advanceUntilIdle()
        assertTrue(s.typeInstead(te, "Ravi ekkada?"))
        advanceUntilIdle()
        assertEquals(listOf(te), stt.calls)
        assertEquals(2, s.turns.value.size)
    }

    @Test fun failed_second_part_keeps_whole_spoken_draft_without_partial_playback() = runTest {
        val source = "నమస్కారం. ధర 250."
        val speak = FakeSpeak()
        val model = object : LlmEngine {
            override val isLoaded = true
            override suspend fun load() = Unit
            override fun unload() = Unit
            override fun generateStream(prompt: String, maxTokens: Int) = flow {
                emit(if ("250" in prompt) "ମୂଲ୍ୟ 25" else "ନମସ୍କାର।")
            }
        }
        val s = session(FakeStt(SttResult.Text(source)), speak, model, scope = this)
        s.setBottomLanguage(InterpreterLanguage.ODIA)
        s.startTurn(te)
        advanceUntilIdle()
        assertEquals(source, s.draft.value?.text)
        assertTrue(s.message.value.orEmpty().contains("2/2"))
        assertTrue(s.turns.value.isEmpty())
        assertTrue(speak.calls.isEmpty())
    }

    @Test fun wrong_translation_never_enters_history_replay_or_auto_turn() = runTest {
        val stt = FakeStt(SttResult.Text("\u0C39\u0C32\u0C4B"))
        val speak = FakeSpeak()
        val s = session(stt, speak, FakeLlmEngine(listOf("Hello there")), scope = this)
        s.setBottomLanguage(InterpreterLanguage.ODIA)
        s.setAutoTurn(true)
        s.startTurn(te)
        advanceUntilIdle()
        assertTrue(s.turns.value.isEmpty())
        assertTrue(speak.calls.isEmpty())
        assertTrue(s.message.value.orEmpty().contains("Odia"))
        assertEquals(listOf(te), stt.calls)
    }

    @Test fun changed_pair_clears_the_panels_warning_and_retry_but_preserves_the_log() = runTest {
        val stt = FakeStt(SttResult.Text("\u0C39\u0C32\u0C4B"))
        val s = session(stt, FakeSpeak(), voiceAvailable = false, scope = this)
        s.startTurn(te)
        advanceUntilIdle()
        assertEquals(te, s.displayedTurn.value?.speaker)
        assertEquals(en, s.displayedTurn.value?.target)
        assertTrue(s.message.value != null)
        s.setTopLanguage(InterpreterLanguage.ODIA)
        assertEquals(null, s.displayedTurn.value)
        assertEquals(null, s.message.value)
        assertFalse(s.retry())
        assertFalse(s.startTurn(te))
        assertFalse(s.typeInstead(te, "Old speaker"))
        assertEquals(listOf(te), stt.calls)
        assertEquals(1, s.turns.value.size)
    }

    @Test fun english_lower_mic_translates_into_odia_and_failed_playback_does_not_restart_mic() = runTest {
        val stt = FakeStt(SttResult.Text("Hello"))
        val voice = FakeSpeak().apply { successful = false }
        val s = session(stt, voice, FakeLlmEngine(listOf("\u0B28\u0B2E\u0B38\u0B4D\u0B15\u0B3E\u0B30")), scope = this)
        s.setTopLanguage(InterpreterLanguage.ODIA)
        s.setAutoTurn(true)
        assertTrue(s.startTurn(s.pair.b))
        advanceUntilIdle()
        assertEquals(listOf(en), stt.calls)
        assertEquals(InterpreterLanguage.ODIA, voice.calls.single().second)
        assertEquals(InterpreterLanguage.ODIA, s.displayedTurn.value?.target)
        assertTrue(s.message.value.orEmpty().contains("playback failed"))
        s.swapLanguages()
        assertEquals(null, s.displayedTurn.value)
        assertEquals(InterpreterLanguage.ODIA, s.pair.b)
    }

    @Test fun consecutive_synchronous_failures_do_not_leave_a_stuck_mic() = runTest {
        val s = session(
            FakeStt(SttResult.Failure(SttFailure.UNAVAILABLE), SttResult.Failure(SttFailure.NO_MATCH)),
            FakeSpeak(), scope = kotlinx.coroutines.CoroutineScope(coroutineContext + kotlinx.coroutines.Dispatchers.Unconfined),
        )
        repeat(2) {
            assertTrue(s.startTurn(te))
            assertEquals(InterpreterSession.Phase.IDLE, s.phase.value)
            assertEquals(null, s.activeSpeaker.value)
        }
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
            speak = { text, lang -> spoken += text to lang; true },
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
            speak = { _, _ -> true },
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
