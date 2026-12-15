package com.example.myassistant.voice

import android.speech.SpeechRecognizer
import com.example.myassistant.core.SttFailure
import com.example.myassistant.core.SttResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpeechSessionTest {
    @Test
    fun readiness_requires_real_audio_or_platform_ready_and_resets_on_cancel() = runTest {
        val stages = mutableListOf<com.example.myassistant.core.CaptureStage>()
        val cue = com.example.myassistant.core.CaptureCue { stages += it }
        cue.frame(512, gated = true)
        cue.frame(0, gated = false)
        val recognizer = FakeRecognizer()
        val turn = async(cue) { recognizer.session.listen(confirmation = false) }
        runCurrent()
        assertEquals(0, stages.size)
        recognizer.arms.single().emit(RecognitionEvent.Ready)
        runCurrent()
        cue.frame(512, gated = false)
        assertEquals(listOf("READY"), stages.map { it.name })
        turn.cancelAndJoin()
        assertEquals(listOf("READY", "PROCESSING"), stages.map { it.name })
    }

    @Test
    fun stitches_after_a_pause_and_ignores_callbacks_from_the_old_segment() = runTest {
        val recognizer = FakeRecognizer()
        val partials = mutableListOf<String>()
        val turn = async { recognizer.session.listen(confirmation = false, onPartial = { partials += it }) }
        runCurrent()

        val first = recognizer.arms.single()
        first.emit(RecognitionEvent.Ready)
        first.emit(RecognitionEvent.SpeechStarted)
        first.emit(RecognitionEvent.Final("set a timer"))
        advanceTimeBy(61)
        val second = recognizer.arms.last()
        second.emit(RecognitionEvent.Ready)
        assertFalse(first.emit(RecognitionEvent.Error(SttFailure.BUSY)))

        advanceTimeBy(2_500)
        second.emit(RecognitionEvent.SpeechStarted)
        second.emit(RecognitionEvent.Partial("for five"))
        advanceTimeBy(2_000)
        assertFalse(turn.isCompleted)
        assertEquals("set a timer for five", partials.last())
        second.emit(RecognitionEvent.Final("for five minutes"))

        advanceTimeBy(61)
        recognizer.arms.last().emit(RecognitionEvent.Ready)
        advanceUntilIdle()
        assertEquals(SttResult.Text("set a timer for five minutes"), turn.await())
        assertEquals(3, recognizer.arms.size)
        assertEquals(0, recognizer.active)
    }

    @Test
    fun explicit_finish_uses_the_visible_transcript_and_releases_the_microphone() = runTest {
        val recognizer = FakeRecognizer()
        val turn = async { recognizer.session.listen(confirmation = false) }
        runCurrent()
        val arm = recognizer.arms.single()
        arm.emit(RecognitionEvent.Ready)
        arm.emit(RecognitionEvent.Partial("echo hello"))
        runCurrent()
        recognizer.session.finishNow()
        assertEquals(SttResult.Text("echo hello"), turn.await())
        assertEquals(0, recognizer.active)
    }

    @Test
    fun timeout_does_not_submit_unfinished_speech() = runTest {
        val recognizer = FakeRecognizer()
        val turn = async { recognizer.session.listen(confirmation = false) }
        runCurrent()
        recognizer.arms.single().emit(RecognitionEvent.Partial("call Asha"))
        advanceUntilIdle()
        assertEquals(SttResult.Failure(SttFailure.TIMEOUT), turn.await())
        assertEquals(0, recognizer.active)
    }

    @Test
    fun interpreter_returns_its_first_final_without_opening_a_second_microphone_session() = runTest {
        val recognizer = FakeRecognizer(stitch = false)
        val turn = async { recognizer.session.listen(confirmation = false) }
        runCurrent()
        recognizer.arms.single().emit(RecognitionEvent.Final("one sentence"))
        runCurrent()
        assertEquals(SttResult.Text("one sentence"), turn.await())
        assertEquals(1, recognizer.arms.size)
        assertEquals(0, recognizer.active)
    }

    @Test
    fun confirmation_waits_for_a_final_and_does_not_open_a_stitch_segment() = runTest {
        val recognizer = FakeRecognizer()
        val turn = async { recognizer.session.listen(confirmation = true) }
        runCurrent()

        val arm = recognizer.arms.single()
        arm.emit(RecognitionEvent.Ready)
        arm.emit(RecognitionEvent.SpeechStarted)
        runCurrent()
        assertFalse(turn.isCompleted)

        arm.emit(RecognitionEvent.Final("yes"))
        advanceUntilIdle()
        assertEquals(SttResult.Text("yes"), turn.await())
        assertEquals(1, recognizer.arms.size)
        assertEquals(0, recognizer.active)
    }

    @Test
    fun confirmation_setup_counts_toward_deadline_and_late_final_cannot_promote_partial_yes() = runTest {
        val recognizer = FakeRecognizer()
        val turn = async { recognizer.session.listen(confirmation = true) }
        runCurrent()
        val arm = recognizer.arms.single()
        advanceTimeBy(2_900)
        arm.emit(RecognitionEvent.Ready)
        arm.emit(RecognitionEvent.SpeechStarted)
        arm.emit(RecognitionEvent.Partial("yes"))
        runCurrent()
        recognizer.session.finishNow()
        advanceTimeBy(2_099)
        assertFalse(turn.isCompleted)
        advanceUntilIdle()
        assertEquals(5_000L, testScheduler.currentTime)
        assertEquals(SttResult.Failure(SttFailure.TIMEOUT), turn.await())
        assertFalse(arm.emit(RecognitionEvent.Final("yes")))
        assertEquals(0, recognizer.active)
    }

    @Test
    fun retries_busy_with_backoff_then_releases_all_recognizers() = runTest {
        val recognizer = FakeRecognizer()
        val turn = async { recognizer.session.listen(confirmation = false) }
        runCurrent()
        val error = RecognitionSetupGuard().error(SpeechRecognizer.ERROR_RECOGNIZER_BUSY)

        recognizer.arms.last().emit(error)
        advanceTimeBy(300)
        assertEquals(1, recognizer.arms.size)
        runCurrent()
        assertEquals(2, recognizer.arms.size)
        recognizer.arms.last().emit(error)
        advanceTimeBy(600)
        assertEquals(2, recognizer.arms.size)
        runCurrent()
        assertEquals(3, recognizer.arms.size)
        recognizer.arms.last().emit(error)

        assertEquals(SttResult.Failure(SttFailure.BUSY), turn.await())
        assertEquals(0, recognizer.active)
    }

    @Test
    fun a_failed_continuation_preserves_the_earlier_segment() = runTest {
        val recognizer = FakeRecognizer()
        val turn = async { recognizer.session.listen(confirmation = false) }
        runCurrent()
        recognizer.arms.single().emit(RecognitionEvent.Final("echo first"))
        advanceTimeBy(61)
        val second = recognizer.arms.last()
        second.emit(RecognitionEvent.Ready)
        second.emit(RecognitionEvent.SpeechStarted)
        second.emit(RecognitionEvent.Error(SttFailure.NO_MATCH))
        assertEquals(SttResult.Text("echo first"), turn.await())
        assertEquals(0, recognizer.active)
    }

    @Test
    fun continuation_that_never_arms_returns_the_finalized_segment() = runTest {
        val recognizer = FakeRecognizer()
        val turn = async { recognizer.session.listen(confirmation = false) }
        runCurrent()
        recognizer.arms.single().emit(RecognitionEvent.Final("echo first"))
        advanceUntilIdle()
        assertEquals(SttResult.Text("echo first"), turn.await())
        assertEquals(2, recognizer.arms.size)
        assertEquals(0, recognizer.active)
    }

    @Test
    fun confirmation_deadline_and_cancellation_both_release_the_microphone() = runTest {
        val recognizer = FakeRecognizer()
        val timed = async { recognizer.session.listen(confirmation = true) }
        runCurrent()
        recognizer.arms.single().emit(RecognitionEvent.Ready)
        recognizer.arms.single().emit(RecognitionEvent.SpeechStarted)
        advanceUntilIdle()
        assertEquals(5_000L, testScheduler.currentTime)
        assertEquals(SttResult.Failure(SttFailure.TIMEOUT), timed.await())
        assertEquals(0, recognizer.active)

        val cancelled = async { recognizer.session.listen(confirmation = false) }
        runCurrent()
        val arm = recognizer.arms.last()
        cancelled.cancelAndJoin()
        assertFalse(arm.emit(RecognitionEvent.Final("stale result")))
        assertEquals(0, recognizer.active)
    }

    @Test
    fun permission_denial_is_reported_without_rearming() = runTest {
        val recognizer = FakeRecognizer()
        val turn = async { recognizer.session.listen(confirmation = false) }
        runCurrent()
        recognizer.arms.single().emit(RecognitionEvent.Error(SttFailure.NO_PERMISSION))
        assertEquals(SttResult.Failure(SttFailure.NO_PERMISSION), turn.await())
        assertEquals(1, recognizer.arms.size)
        assertEquals(0, recognizer.active)
    }

    private class Arm(val emit: (RecognitionEvent) -> Boolean)

    @Test fun permission_loss_during_dictation_discards_even_a_finalized_prefix() = runTest {
        val recognizer = FakeRecognizer()
        val partials = mutableListOf<String>()
        val turn = async { recognizer.session.listen(false, onPartial = { partials += it }) }
        runCurrent()
        val first = recognizer.arms.single()
        first.emit(RecognitionEvent.Final("unfinished request"))
        advanceTimeBy(61)
        val second = recognizer.arms.last()
        second.emit(RecognitionEvent.Error(SttFailure.NO_PERMISSION, retryable = true))
        assertEquals(SttResult.Failure(SttFailure.NO_PERMISSION), turn.await())
        assertEquals("", partials.last())
        assertEquals(2, recognizer.arms.size)
        assertFalse(first.emit(RecognitionEvent.Final("late")))
        assertFalse(second.emit(RecognitionEvent.Final("late")))
        assertEquals(0, recognizer.active)
    }

    @Test fun terminal_outcomes_never_start_another_capture_even_if_marked_retryable() = runTest {
        for (reason in listOf(SttFailure.NO_MATCH, SttFailure.TIMEOUT, SttFailure.NO_PERMISSION)) {
            val recognizer = FakeRecognizer()
            val turn = async { recognizer.session.listenAttempt(confirmation = true) }
            runCurrent()
            recognizer.arms.single().emit(RecognitionEvent.Error(reason, retryable = true))
            val outcome = turn.await()
            assertEquals(SttResult.Failure(reason), outcome.result)
            assertFalse(outcome.setupFailed)
            assertEquals(1, recognizer.arms.size)
            assertEquals(0, recognizer.active)
        }
    }

    @Test fun cancelled_backoff_never_arms_another_recognizer() = runTest {
        val recognizer = FakeRecognizer()
        val turn = async { recognizer.session.listen(false) }
        runCurrent()
        val arm = recognizer.arms.single()
        arm.emit(RecognitionSetupGuard().error(SpeechRecognizer.ERROR_RECOGNIZER_BUSY))
        advanceTimeBy(150)
        turn.cancelAndJoin()
        advanceUntilIdle()
        assertFalse(arm.emit(RecognitionEvent.Final("late")))
        assertEquals(1, recognizer.arms.size)
        assertEquals(0, recognizer.active)
    }

    @Test fun explicit_setup_failure_can_use_an_installed_region_but_capture_cannot() = runTest {
        val setupError = RecognitionSetupGuard().error(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
        for (signal in listOf(
            null, RecognitionEvent.Ready, RecognitionEvent.Rms(0f),
            RecognitionEvent.SpeechStarted, RecognitionEvent.Partial("sample"),
        )) {
            val recognizer = FakeRecognizer()
            val turn = async { recognizer.session.listenAttempt(confirmation = false) }
            runCurrent()
            val arm = recognizer.arms.single()
            if (signal != null) arm.emit(signal)
            arm.emit(setupError)
            val outcome = turn.await()
            assertEquals(SttResult.Failure(SttFailure.UNAVAILABLE), outcome.result)
            assertEquals(signal == null, outcome.setupFailed)
            assertEquals(signal == null, outcome.needsRegionalFallback())
            assertEquals(1, recognizer.arms.size)
            assertEquals(0, recognizer.active)
        }
    }

    @Test fun callback_latch_survives_dropped_events_and_prevents_both_retry_paths() = runTest {
        for (code in listOf(
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
            SpeechRecognizer.ERROR_AUDIO, SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_CLIENT,
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
        )) {
            val recognizer = FakeRecognizer()
            val turn = async { recognizer.session.listenAttempt(confirmation = true) }
            runCurrent()
            // Only the terminal event reaches the collector, as with an overwritten start
            // or an end-of-speech callback delivered without a corresponding beginning.
            val guard = RecognitionSetupGuard()
            guard.markCapture()
            val error = guard.error(code)
            recognizer.arms.single().emit(error)
            val outcome = turn.await()
            assertEquals(SttResult.Failure(error.reason), outcome.result)
            assertFalse(outcome.setupFailed)
            assertFalse(outcome.needsRegionalFallback())
            assertEquals(1, recognizer.arms.size)
            assertEquals(0, recognizer.active)
        }
    }

    @Test fun no_ready_timeout_and_ambiguous_failures_are_not_setup_evidence() = runTest {
        val recognizer = FakeRecognizer()
        val turn = async { recognizer.session.listenAttempt(confirmation = false) }
        advanceUntilIdle()
        val timeout = turn.await()
        assertEquals(SttResult.Failure(SttFailure.BUSY), timeout.result)
        assertFalse(timeout.setupFailed)
        assertEquals(1, recognizer.arms.size)
        assertEquals(0, recognizer.active)
        for (code in listOf(
            SpeechRecognizer.ERROR_AUDIO, SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED, SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_TOO_MANY_REQUESTS, -42,
        )) {
            val event = RecognitionSetupGuard().error(code)
            assertFalse(event.setupFailure)
            assertFalse(event.retryable)
        }
    }

    private class FakeRecognizer(stitch: Boolean = true) {
        val arms = mutableListOf<Arm>()
        var active = 0
            private set

        val session = SpeechSession(stitch) {
            callbackFlow {
                assertEquals(0, active)
                active++
                arms += Arm { trySend(it).isSuccess }
                awaitClose { active-- }
            }
        }
    }
}
