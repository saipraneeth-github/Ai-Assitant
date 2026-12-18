package com.example.myassistant.ui

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.FakeStt
import com.example.myassistant.core.FakeTts
import com.example.myassistant.core.Orchestrator
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.stubContext
import com.example.myassistant.data.ChatHistoryStore
import com.example.myassistant.data.testLocalFileCipher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ChatTimelineTest {
    @Test fun later_messages_do_not_persist_a_session_only_reply() = runTest {
        val store = ChatHistoryStore(folder.root, testLocalFileCipher)
        val timeline = ChatTimeline(store, backgroundScope, {}, {}, {})
        timeline.append(TranscriptEntry(TranscriptEntry.Kind.HEARD, "read clipboard"))
        timeline.append(TranscriptEntry(TranscriptEntry.Kind.RESPONDED, "private fixture", sessionOnly = true))
        timeline.append(TranscriptEntry(TranscriptEntry.Kind.HEARD, "next"))
        realWait { timeline.sessions.first { it.singleOrNull()?.messages?.lastOrNull()?.text == "next" } }
        assertEquals(listOf("read clipboard", "next"), store.loadSessions().single().messages.map { it.text })
    }
    @Test fun switching_to_an_existing_chat_drops_the_previous_repeat_command() = runTest {
        val store = ChatHistoryStore(folder.root, testLocalFileCipher)
        val memory = com.example.myassistant.nlu.WorkingMemory({ 1_000L })
        val timeline = ChatTimeline(store, backgroundScope, {}, memory::clear, {})
        timeline.append(TranscriptEntry(TranscriptEntry.Kind.HEARD, "Synthetic B"))
        val b = realWait { timeline.sessions.first { it.isNotEmpty() }.first().id }
        timeline.startNew()
        timeline.append(TranscriptEntry(TranscriptEntry.Kind.HEARD, "Synthetic A"))
        memory.record("coin", "flip a coin")
        assertEquals("flip a coin", memory.resolveFollowUp("again"))
        timeline.open(b)
        assertEquals(b, timeline.activeSessionId.value)
        org.junit.Assert.assertNull(memory.resolveFollowUp("again"))
    }

    @get:Rule val folder = TemporaryFolder()

    @Test fun completed_turn_is_saved_once_with_no_screen_left_to_collect_it() = runTest {
        val store = ChatHistoryStore(folder.root, testLocalFileCipher)
        val release = CompletableDeferred<Unit>()
        val enteredModel = CompletableDeferred<Unit>()
        val question = "Why are some rivers muddy after heavy rain?"
        val answer = "Runoff carries loose soil into the river."
        val assistant = Orchestrator(
            FakeStt(ArrayDeque()), FakeTts(),
            SkillRouter(emptyList(), offlineAnswer = { _, _ ->
                enteredModel.complete(Unit)
                release.await()
                AssistantResponse(answer)
            }), stubContext, this,
        )
        val timeline = ChatTimeline(store, backgroundScope, assistant::cancel, {}, {}).also {
            it.bind(assistant.events)
        }

        val screen: Job = backgroundScope.launch { timeline.transcript.collect {} }
        assistant.onText(question)
        enteredModel.await()
        assertEquals(listOf(question), timeline.transcript.value.map { it.text })
        screen.cancelAndJoin()
        release.complete(Unit)

        val saved = realWait {
            timeline.sessions.first { sessions -> sessions.any { it.messages.size == 2 } }.single()
        }
        assertEquals(listOf(question, answer), saved.messages.map { it.text })
        assertEquals(saved.id, timeline.activeSessionId.value)
        assertEquals(listOf(question, answer), timeline.transcript.first().map { it.text })
        assertEquals(saved, store.loadSessions().single())
    }

    @Test fun starting_a_new_chat_cancels_the_old_answer_without_appending_it_to_the_new_chat() = runTest {
        val store = ChatHistoryStore(folder.root, testLocalFileCipher)
        val entered = CompletableDeferred<Unit>()
        val stale = CompletableDeferred<Unit>()
        val assistant = Orchestrator(
            FakeStt(ArrayDeque()), FakeTts(),
            SkillRouter(emptyList(), offlineAnswer = { _, utterance ->
                if (utterance.raw == "Old topic") {
                    entered.complete(Unit)
                    stale.await()
                    AssistantResponse("Old answer")
                } else {
                    AssistantResponse("New answer")
                }
            }), stubContext, this,
        )
        val timeline = ChatTimeline(store, backgroundScope, assistant::cancel, {}, {}).also {
            it.bind(assistant.events)
        }

        assistant.onText("Old topic")
        entered.await()
        val oldId = timeline.activeSessionId.value
        timeline.startNew()
        stale.complete(Unit)
        runCurrent()
        assertTrue(timeline.transcript.value.isEmpty())
        assistant.onText("New topic")
        val sessions = realWait {
            timeline.sessions.first { rows -> rows.any { it.messages.any { message -> message.text == "New answer" } } }
        }
        assertEquals(listOf("New topic", "New answer"), timeline.transcript.value.map { it.text })
        assertEquals(listOf("Old topic"), sessions.single { it.id == oldId }.messages.map { it.text })
    }

    private suspend fun <T> realWait(block: suspend () -> T): T =
        withContext(Dispatchers.Default) { withTimeout(5_000) { block() } }
}
