package com.example.myassistant.ui

import com.example.myassistant.data.ChatHistoryStore
import com.example.myassistant.data.SavedChatMessage
import com.example.myassistant.data.testLocalFileCipher
import com.example.myassistant.llm.LensMode
import com.example.myassistant.llm.LensResult
import com.example.myassistant.llm.PrivateLensEngine
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LensTurnTest {
    @Test fun share_preserves_note_tail_and_rejects_partial_translation() {
        val text = "x".repeat(4000) + "!"
        org.junit.Assert.assertEquals(text, sharedNoteText(null, text))
        org.junit.Assert.assertEquals("[File] $text", sharedNoteText("File", text))
        org.junit.Assert.assertTrue(canTranslateShare("x".repeat(1500)))
        org.junit.Assert.assertFalse(canTranslateShare("x".repeat(1500) + " not"))
    }

    @Test fun url_cleanup_only_trims_unpaired_closers() {
        val address = "https://example.org/Title_(film)"
        org.junit.Assert.assertEquals(address, extractCleanUrl("read ($address)."))
        org.junit.Assert.assertEquals(address, extractCleanUrl(address))
        org.junit.Assert.assertEquals("https://example.org/page", extractCleanUrl("read https://example.org/page."))
    }

    @get:Rule val folder = TemporaryFolder()
    private val input = TranscriptEntry(TranscriptEntry.Kind.HEARD, "fixture input")
    private val output = TranscriptEntry(TranscriptEntry.Kind.RESPONDED, "fixture answer")
    private val result = LensResult.Ok(output.text, "fixture", LensMode.IMAGE_VISION, "fixture")

    private fun checkChats(block: suspend CoroutineScope.(ChatTimeline, ChatHistoryStore) -> Unit) = runBlocking {
        withTimeout(10_000) {
            val store = ChatHistoryStore(folder.root, testLocalFileCipher)
            for (id in listOf("A", "B")) {
                store.upsertSession(id, listOf(SavedChatMessage(true, "chat $id")))
            }
            val chat = ChatTimeline(store, this, {}, {}, {})
            chat.sessions.first { it.size == 2 }
            chat.open("A")
            block(chat, store)
        }
    }

    @Test fun switchingChatsCancelsImageAnalysisAndCleansTheOwnedInput() = checkChats { chat, store ->
        val turn = LensTurn(chat, "fixture", true)
        val started = CompletableDeferred<File>()
        val work = launch {
            turn.run(analyze = {
                PrivateLensEngine.withCachedImage(prepare = {
                    val file = PrivateLensEngine.writeImageCache(folder.root, "fixture_", ".img") {
                        it.write(42)
                        true
                    }
                    file to "fixture"
                }) { file, _ ->
                    appendEntry(input)
                    started.complete(file)
                    awaitCancellation()
                }
            }) { error("Must not start saving a stale result") }
        }
        val image = started.await()
        chat.open("B")
        work.join()
        assertTrue(work.isCancelled)
        assertFalse(image.exists())
        assertEquals(listOf("chat B"), chat.transcript.value.map { it.text })
        chat.sessions.first { rows -> rows.first { it.id == "A" }.messages.size == 2 }
        assertEquals(listOf("chat B"), store.loadSessions().first { it.id == "B" }.messages.map { it.text })
    }

    @Test fun returningToSameIdCannotAcceptAnOldResultEvenBeforeWatcherRuns() = checkChats { chat, _ ->
        val turn = LensTurn(chat, "fixture", true)
        val work = launch {
            turn.run(analyze = {
                chat.open("B")
                chat.open("A")
                result
            }) { error("An old result must not be saved after A to B to A") }
        }
        work.join()
        assertTrue(work.isCancelled)
        assertEquals(listOf("chat A"), chat.transcript.value.map { it.text })
    }

    @Test fun deletingTheOriginCannotRecreateItOrCreateAnUnrelatedChat() = checkChats { chat, store ->
        val turn = LensTurn(chat, "fixture", false)
        val work = launch {
            turn.run(analyze = {
                chat.delete("A")
                LensResult.Error("fixture")
            }) { appendEntry(output) }
        }
        work.join()
        chat.sessions.first { rows -> rows.none { it.id == "A" } }
        assertTrue(work.isCancelled)
        assertNull(chat.activeSessionId.value)
        assertTrue(chat.transcript.value.isEmpty())
        assertEquals(listOf("B"), store.loadSessions().map { it.id })
    }

    @Test fun stalePickerCannotAttachToASecondEmptyChat() = checkChats { chat, _ ->
        chat.startNew()
        val pending = LensTurn(chat, "fixture", false)
        chat.startNew()
        assertFalse(pending.isCurrent)
        val work = launch {
            pending.run(analyze = { error("Must not open stale input") }) { error("Must not deliver") }
        }
        work.join()
        assertTrue(work.isCancelled)
        assertNull(chat.activeSessionId.value)
    }

    @Test fun delayedSaveCannotPublishIntoAnotherChat() = checkChats { chat, _ ->
        val turn = LensTurn(chat, "fixture", true)
        val work = launch {
            turn.run(analyze = { result }) {
                // Simulate switching while the optional local document write was in flight.
                chat.open("B")
                appendEntry(output)
            }
        }
        work.join()
        assertTrue(work.isCancelled)
        assertEquals(listOf("chat B"), chat.transcript.value.map { it.text })
    }

    @Test fun cancellingAnalysisWithoutSwitchingDoesNotDeliver() = checkChats { chat, _ ->
        val started = CompletableDeferred<Unit>()
        val work = launch {
            LensTurn(chat, "fixture", false).run(analyze = {
                started.complete(Unit)
                awaitCancellation()
            }) { error("Cancelled work must not publish") }
        }
        started.await()
        work.cancelAndJoin()
        assertEquals(listOf("chat A"), chat.transcript.value.map { it.text })
    }

    @Test fun staleCleanupDoesNotBlockOrClearTheNextChatsProgress() = checkChats { chat, _ ->
        val progress = LensProgress()
        val started = CompletableDeferred<Unit>()
        val finishCleanup = CompletableDeferred<Unit>()
        val old = launch {
            progress.run(LensTurn(chat, "fixture", false), analyze = {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) { finishCleanup.await() }
                }
            }) { error("Stale work must not publish") }
        }
        started.await()
        assertTrue(progress.busy.value)
        chat.open("B")
        try {
            progress.busy.first { !it }
            assertFalse(progress.isBusy)
            progress.run(LensTurn(chat, "fixture", false), analyze = {
                finishCleanup.complete(Unit)
                old.join()
                assertTrue(progress.busy.value)
                result
            }) { appendEntry(output) }
            assertFalse(progress.busy.value)
            assertEquals(listOf("chat B", output.text), chat.transcript.value.map { it.text })
        } finally {
            finishCleanup.complete(Unit)
        }
    }

    @Test fun firstInputAssigningAnIdStillDeliversExactlyOnceInThatChat() = checkChats { chat, store ->
        chat.startNew()
        val current = LensTurn(chat, "fixture", false)
        current.run(analyze = {
            appendEntry(input)
            result
        }) { appendEntry(output) }
        val id = chat.activeSessionId.value
        chat.sessions.first { rows -> rows.any { it.id == id && it.messages.size == 2 } }
        assertEquals(listOf(input.text, output.text), store.loadSessions().single { it.id == id }.messages.map { it.text })
    }
}
