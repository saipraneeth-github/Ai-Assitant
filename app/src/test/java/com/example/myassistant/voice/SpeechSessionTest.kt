package com.example.myassistant.voice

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
    fun retries_busy_with_backoff_then_releases_all_recognizers() = runTest {
        val recognizer = FakeRecognizer()
        val turn = async { recognizer.session.listen(confirmation = false) }
        runCurrent()
        val error = RecognitionEvent.Error(SttFailure.BUSY, retryable = true)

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
    fun a_failed_continuation_discards_the_earlier_segment() = runTest {
        val recognizer = FakeRecognizer()
        val turn = async { recognizer.session.listen(confirmation = false) }
        runCurrent()
        recognizer.arms.single().emit(RecognitionEvent.Final("echo first"))
        advanceTimeBy(61)
        val second = recognizer.arms.last()
        second.emit(RecognitionEvent.Ready)
        second.emit(RecognitionEvent.SpeechStarted)
        second.emit(RecognitionEvent.Error(SttFailure.NO_MATCH))
        assertEquals(SttResult.Failure(SttFailure.NO_MATCH), turn.await())
        assertEquals(0, recognizer.active)
    }

    @Test
    fun continuation_that_never_arms_does_not_submit_an_incomplete_command() = runTest {
        val recognizer = FakeRecognizer()
        val turn = async { recognizer.session.listen(confirmation = false) }
        runCurrent()
        recognizer.arms.single().emit(RecognitionEvent.Final("echo first"))
        advanceUntilIdle()
        assertEquals(SttResult.Failure(SttFailure.BUSY), turn.await())
        assertEquals(4, recognizer.arms.size)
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
