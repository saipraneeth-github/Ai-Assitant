package com.example.myassistant.ui

import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.ResponsePanel
import com.example.myassistant.data.ChatEdit
import com.example.myassistant.data.ChatHistoryFull
import com.example.myassistant.data.ChatHistoryStore
import com.example.myassistant.data.SavedChatMessage
import com.example.myassistant.data.SavedChatSession
import com.example.myassistant.data.testLocalFileCipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChatUpgradeTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun legacy_chat_metadata_round_trips_and_survives_a_new_reply() = runTest {
        val file = folder.root.resolve("chat_history.json")
        val legacy = """[{"id":"one","title":"Old","createdAtMs":11,"updatedAtMs":12,"messages":[{"text":"Hello","isUser":true}]}]"""
        file.writeBytes(testLocalFileCipher.encryptToBytes(legacy))
        val store = ChatHistoryStore(folder.root, testLocalFileCipher)
        val original = store.loadSessions().single()
        assertFalse(original.pinned || original.archived || original.customTitle)
        store.editSession("one", ChatEdit.Rename("   Cedar    project   "))
        store.editSession("one", ChatEdit.Pin(true))
        val archived = store.editSession("one", ChatEdit.Archive(true)).single()
        assertEquals(12L, archived.updatedAtMs)
        assertEquals(original.messages, archived.messages)
        assertTrue(archived.archived && archived.pinned)
        assertFalse(file.readBytes().decodeToString().contains("Cedar project"))
        store.editSession("one", ChatEdit.Archive(false))
        store.upsertSession("one", original.messages + SavedChatMessage(false, "Welcome"))
        val saved = ChatHistoryStore(folder.root, testLocalFileCipher).loadSessions().single()
        assertEquals("Cedar project", saved.title)
        assertEquals(11L, saved.createdAtMs)
        assertEquals(listOf("Hello", "Welcome"), saved.messages.map { it.text })
        assertTrue(saved.pinned && !saved.archived)
        assertEquals(saved, store.editSession("one", ChatEdit.Rename("   ")).single())
        store.deleteSession("one")
        assertTrue(store.editSession("one", ChatEdit.Pin(true)).isEmpty())
        assertTrue(store.loadSessions().isEmpty())
    }

    @Test fun filtering_and_pinning_do_not_reorder_the_store_or_mix_the_archive() {
        val latest = SavedChatSession("a", "Delta", 1, 3, listOf(SavedChatMessage(true, "Cedar")))
        val pinned = latest.copy(id = "b", title = "Orchid", pinned = true, updatedAtMs = 2)
        val archive = latest.copy(id = "c", title = "Lemon", archived = true, updatedAtMs = 1)
        val input = listOf(latest, pinned, archive)
        assertEquals(listOf(pinned, latest), visibleChats(input, "  ceDAR ", false))
        assertEquals(listOf(archive), visibleChats(input, "cedar", true))
        assertEquals(listOf(pinned), visibleChats(input, "orchid", false))
        assertEquals("a", input.first().id)
    }

    private fun fullStore(allProtected: Boolean): ChatHistoryStore {
        val rows = (1..100).joinToString(",", "[", "]") { id ->
            val pinned = id == 1 || (allProtected && id % 2 == 1)
            val archived = id == 2 || (allProtected && id % 2 == 0)
            """{"id":"$id","title":"Demo","updatedAtMs":$id,"pinned":$pinned,"archived":$archived,"messages":[{"isUser":true,"text":"Hello"}]}"""
        }
        folder.root.resolve("chat_history.json").writeBytes(testLocalFileCipher.encryptToBytes(rows))
        return ChatHistoryStore(folder.root, testLocalFileCipher)
    }

    @Test fun storage_eviction_preserves_both_pins_and_archives_and_reports_replacement() = runTest {
        val store = fullStore(allProtected = false)
        val saved = store.saveWithRetention("new", listOf(SavedChatMessage(true, "New chat")))
        assertTrue(saved.replacedOldest)
        assertEquals(100, saved.sessions.size)
        assertEquals("new", saved.sessions.first().id)
        assertEquals(saved.sessions, store.loadSessions())
        assertTrue(saved.sessions.single { it.id == "1" }.pinned)
        assertTrue(saved.sessions.single { it.id == "2" }.archived)
        assertFalse(saved.sessions.any { it.id == "3" })
        assertTrue(saved.sessions.any { it.id == "4" })
    }

    @Test fun protected_capacity_rejects_new_chat_without_a_write_but_edits_and_recovery_work() = runTest {
        val store = fullStore(allProtected = true)
        val file = folder.root.resolve("chat_history.json")
        val original = file.readBytes()
        val messages = listOf(SavedChatMessage(true, "Second turn"))
        val error = runCatching { store.saveWithRetention("new", messages) }.exceptionOrNull()
        assertTrue(error is ChatHistoryFull)
        assertTrue(original.contentEquals(file.readBytes()))
        val updated = store.saveWithRetention("1", messages)
        assertFalse(updated.replacedOldest)
        assertEquals(100, updated.sessions.size)
        assertEquals(messages, updated.sessions.first().messages)
        assertTrue(updated.sessions.first().pinned)
        store.deleteSession("2")
        val retry = store.saveWithRetention("new", messages)
        assertFalse(retry.replacedOldest)
        assertEquals(100, retry.sessions.size)
    }

    @Test fun composer_owner_changes_even_between_two_new_chats_but_not_on_first_insert() = runTest {
        val store = ChatHistoryStore(folder.root, testLocalFileCipher)
        val timeline = ChatTimeline(store, backgroundScope, {}, {}, {})
        timeline.startNew()
        val old = timeline.selectionGeneration.value
        timeline.startNew()
        val fresh = timeline.selectionGeneration.value
        assertTrue(old != fresh)
        assertNull(timeline.activeSessionId.value)
        timeline.append(TranscriptEntry(TranscriptEntry.Kind.HEARD, "Test draft"))
        assertEquals(fresh, timeline.selectionGeneration.value)
        assertTrue(timeline.activeSessionId.value != null)
        timeline.startNew()
        assertTrue(fresh != timeline.selectionGeneration.value)
        assertTrue(timeline.transcript.value.isEmpty())
    }

    @Test fun search_request_changes_on_snapshot_filter_and_query_and_cancelled_work_cannot_publish() = runTest {
        val caller = Thread.currentThread()
        val messages = object : AbstractList<SavedChatMessage>() {
            override val size = 1
            override fun get(index: Int): SavedChatMessage {
                check(Thread.currentThread() !== caller) { "History scan ran on the caller thread" }
                return SavedChatMessage(true, "Oak river")
            }
        }
        val rows = listOf(SavedChatSession("a", "Demo", 1, 2, messages))
        val current = ChatSearchRequest(rows, "oak", false)
        assertEquals(current, ChatSearchRequest(rows, "oak", false))
        assertFalse(current == ChatSearchRequest(rows, "oak", true))
        assertFalse(current == ChatSearchRequest(rows.toMutableList(), "oak", false))
        assertFalse(current == ChatSearchRequest(rows, "oak river", false))
        var published = false
        val obsolete = async(start = CoroutineStart.UNDISPATCHED) {
            ChatSearchRequest(rows, "old", false).search()
            published = true
        }
        obsolete.cancel()
        obsolete.join()
        assertFalse(published)
        assertEquals("a", current.search().single().id)
    }

    @Test fun only_a_local_chat_answer_can_offer_an_alternative() {
        val prompt = TranscriptEntry(TranscriptEntry.Kind.HEARD, "Tell me about rivers")
        val answer = TranscriptEntry(TranscriptEntry.Kind.RESPONDED, "Water", origin = AnswerOrigin.GEMMA)
        assertEquals(prompt.text, alternativeQuestion(listOf(prompt, answer)))
        assertNull(alternativeQuestion(listOf(prompt, answer.copy(origin = AnswerOrigin.LOCAL))))
        assertNull(alternativeQuestion(listOf(prompt, answer.copy(origin = AnswerOrigin.WEB))))
        assertNull(alternativeQuestion(listOf(prompt, answer.copy(panel = ResponsePanel.MEDIA))))
        assertNull(alternativeQuestion(listOf(answer, answer)))
        assertNull(alternativeQuestion(emptyList()))
    }

    @Test fun regenerating_uses_only_a_local_decoder_and_propagates_cancellation() = runTest {
        var calls = 0
        val fake = object : LlmEngine {
            override var isLoaded = false
            override suspend fun load() { isLoaded = true }
            override fun unload() { isLoaded = false }
            override fun generateStream(prompt: String, maxTokens: Int) = flowOf("A ", "river").also {
                assertTrue(isLoaded)
                assertTrue(prompt.endsWith("Tell me about rivers"))
                if (++calls > 1) throw CancellationException("cancelled")
            }
        }
        assertEquals("A river", localAlternative(fake, "Tell me about rivers"))
        val error = runCatching { localAlternative(fake, "Tell me about rivers") }.exceptionOrNull()
        assertTrue(error is CancellationException)
    }

    @Test fun headings_tables_and_fences_keep_code_literal_and_unknown_syntax_visible() {
        val text = "# Demo\n| Name | Value |\n| :--- | ---: |\n| Oak | 12 |\n```kt\n# literal | **raw**\n```"
        assertEquals(
            listOf(
                AnswerBlock.Heading("Demo"),
                AnswerBlock.Table(listOf(listOf("Name", "Value"), listOf("Oak", "12"))),
                AnswerBlock.Code("# literal | **raw**"),
            ),
            answerBlocks(text),
        )
        val incomplete = "```\n# unfinished"
        assertEquals(listOf(AnswerBlock.Body(incomplete)), answerBlocks(incomplete))
        val tooLong = "- entry\n".repeat(200)
        assertEquals(listOf(AnswerBlock.Body(tooLong)), answerBlocks(tooLong))
    }
}
