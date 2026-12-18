package com.example.myassistant.skills

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.ChatEdit
import com.example.myassistant.data.ChatHistoryStore
import com.example.myassistant.data.LocalDataUnavailableException
import com.example.myassistant.data.LocalFileCipher
import com.example.myassistant.data.PersonalKnowledgeIndex
import com.example.myassistant.data.PersonalMemoryStore
import com.example.myassistant.data.SavedChatMessage
import com.example.myassistant.ui.ChatTimeline
import com.example.myassistant.ui.visibleChats
import java.io.File
import java.nio.file.Files
import java.security.KeyStore
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Preview only. Real stores and AES-GCM; no production alias, saved records or real provider. */
@RunWith(AndroidJUnit4::class)
class ConversationStoragePhoneTest {
    private val context = object : SkillContext {
        override val appContext: Context = ApplicationProvider.getApplicationContext()
    }

    private fun scratch(block: suspend (File, LocalFileCipher) -> Unit) = runBlocking {
        val app = context.appContext
        check(app.packageName == "com.example.myassistant.englishqa") { "Preview build required" }
        val provider = "AndroidKeyStore"
        val keys = KeyStore.getInstance(provider).apply { load(null) }
        val alias = "jarvis_synthetic_" + UUID.randomUUID()
        check(!keys.containsAlias(alias))
        val root = Files.createTempDirectory(app.cacheDir.toPath(), "conversation-qa-").toFile()
        try {
            val spec = KeyGenParameterSpec.Builder(
                alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build()
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, provider).apply {
                init(spec)
                generateKey()
            }
            block(root, LocalFileCipher { keys.getKey(alias, null) as SecretKey })
        } finally {
            try {
                if (keys.containsAlias(alias)) keys.deleteEntry(alias)
                check(!keys.containsAlias(alias))
            } finally {
                check(root.deleteRecursively()) { "Scratch cleanup failed" }
            }
        }
    }

    private fun verifyEncrypted(file: File, cipher: LocalFileCipher, marker: String) {
        val bytes = file.readBytes()
        assertEquals("MYA1", String(bytes, 0, 4, Charsets.US_ASCII))
        assertFalse(String(bytes, Charsets.UTF_8).contains(marker))
        assertTrue(cipher.decryptFromBytes(bytes).contains(marker))
        // Only corrupt the in-memory copy. Authentication must reject a changed tag.
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        val failure = runCatching { cipher.decryptFromBytes(bytes) }.exceptionOrNull()
        assertTrue(failure is LocalDataUnavailableException)
    }

    @Test fun encrypted_chat_metadata_search_archive_and_delete_survive_reopen() = scratch { dir, cipher ->
        val store = ChatHistoryStore(dir, cipher)
        val message = SavedChatMessage(true, "Fixture cedar-maple-207")
        val a = store.upsertSession(null, listOf(message))
        store.editSession(a.id, ChatEdit.Rename("  Amber   route  "))
        store.editSession(a.id, ChatEdit.Pin(true))
        val pair = listOf(message, SavedChatMessage(false, "Station nine."))
        store.upsertSession(a.id, pair)
        val b = store.upsertSession(null, listOf(SavedChatMessage(true, "Unrelated control")))
        verifyEncrypted(dir.resolve("chat_history.json"), cipher, "cedar-maple-207")
        val reopened = ChatHistoryStore(dir, cipher)
        val all = reopened.loadSessions()
        assertEquals(a.id, visibleChats(all, "", false).first().id)
        val found = visibleChats(all, "CEDAR-maple", false).single()
        assertEquals("Amber route", found.title)
        assertTrue(found.customTitle && found.pinned)
        assertEquals(pair, found.messages)
        reopened.editSession(a.id, ChatEdit.Archive(true))
        val archived = ChatHistoryStore(dir, cipher).loadSessions()
        assertEquals(b.id, visibleChats(archived, "", false).single().id)
        assertEquals(a.id, visibleChats(archived, "amber", true).single().id)
        reopened.editSession(a.id, ChatEdit.Archive(false))
        assertEquals(a.id, visibleChats(reopened.loadSessions(), "", false).first().id)
        reopened.deleteSession(a.id)
        assertEquals(b.id, ChatHistoryStore(dir, cipher).loadSessions().single().id)
    }

    @Test fun restored_turns_and_fresh_facts_ground_only_the_selected_chat() = scratch { dir, cipher ->
        val chats = ChatHistoryStore(dir, cipher)
        val history = listOf("First stop Pune, second stop Vizag on 17 July." to "Train 915.") +
            (1..10).map { "Other subject $it" to "Other response $it" }
        val trip = chats.upsertSession(null, history.flatMap { (q, a) ->
            listOf(SavedChatMessage(true, q), SavedChatMessage(false, a))
        })
        val control = chats.upsertSession(null, listOf(
            SavedChatMessage(true, "Previous stop on a different trip was Hampi."),
            SavedChatMessage(false, "Separate itinerary."),
        ))
        val facts = PersonalMemoryStore(dir, cipher)
        val old = "Bicycle warranty ends in April."
        val changed = "Bicycle warranty ends in August."
        facts.remember(old)
        facts.remember("Grocery list code lime-226.")
        verifyEncrypted(dir.resolve("memory.md"), cipher, "Bicycle warranty")
        val index = PersonalKnowledgeIndex(loadMemories = facts::all, loadChats = chats::loadSessions)
        val prompts = mutableListOf<String>()
        val fake = object : LlmEngine {
            override val isLoaded = true
            override suspend fun load() = Unit
            override fun unload() = Unit
            override fun generateStream(prompt: String, maxTokens: Int) =
                flowOf("Synthetic answer.").also { prompts.add(prompt) }
        }
        val answer = OfflineAnswer(
            fake, lookupsEnabled = { false }, lookup = { _, _ -> error("No network allowed") },
            personalMemories = facts::all, retrievePersonalContext = { index.formatForGemma(it) },
        )
        suspend fun ask(question: String): String {
            val before = prompts.size
            answer.answer(context, Utterance(question))
            assertEquals(before + 1, prompts.size)
            return prompts.last()
        }
        coroutineScope {
            val timeline = ChatTimeline(
                ChatHistoryStore(dir, cipher), this, interruptTurn = {},
                clearContext = answer::clearContext, hydrateContext = answer::hydrateContext,
            )
            withTimeout(10_000) { timeline.sessions.first { it.size == 2 } }
            timeline.open(trip.id)
            val question = "Which stop was second?"
            val p = ask(question)
            val payload = JSONObject(p.substringAfterLast('\n'))
            assertEquals(0, payload.getJSONArray("recent").length())
            assertFalse(p.contains("Other subject"))
            assertTrue(payload.getJSONArray("older").toString().contains("Vizag on 17 July"))
            assertFalse(p.contains("Hampi"))
            timeline.open(control.id)
            val switched = ask(question)
            assertTrue(switched.contains("Hampi"))
            assertFalse(switched.contains("Vizag"))
            timeline.startNew()
            val fresh = ask(question)
            assertFalse(fresh.contains("Hampi") || fresh.contains("Vizag"))
        }
        val query = "When does my bicycle warranty end?"
        val original = ask(query)
        assertTrue(original.contains(old))
        assertFalse(original.contains("lime-226"))
        assertTrue(facts.replaceAt(0, changed, old))
        assertFalse(facts.deleteAt(0, old))
        val edited = ask(query)
        assertTrue(edited.contains(changed))
        assertFalse(edited.contains(old))
        assertTrue(facts.deleteAt(0, changed))
        assertFalse(facts.replaceAt(0, old, changed))
        val after = ask(query)
        assertFalse(after.contains(old) || after.contains(changed) || after.contains("lime-226"))
        assertEquals(listOf("Grocery list code lime-226."), PersonalMemoryStore(dir, cipher).all())
    }
}
