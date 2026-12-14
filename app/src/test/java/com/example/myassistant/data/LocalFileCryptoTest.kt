package com.example.myassistant.data

import java.io.IOException
import java.security.KeyStoreException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalFileCryptoTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun writes_ciphertext_with_fresh_iv_and_reads_legacy_data() {
        val body = "Synthetic private entry"
        val first = testLocalFileCipher.encryptToBytes(body)
        val second = testLocalFileCipher.encryptToBytes(body)
        assertEquals("MYA1", first.copyOfRange(0, 4).decodeToString())
        assertFalse(first.copyOfRange(4, 16).contentEquals(second.copyOfRange(4, 16)))
        assertEquals(body, testLocalFileCipher.decryptFromBytes(first))
        assertEquals(body, testLocalFileCipher.decryptFromBytes(body.encodeToByteArray()))
    }

    @Test fun default_cipher_cannot_write_plaintext_on_a_host_without_android_keystore() {
        val result = runCatching { LocalFileCrypto.cipher.encryptToBytes("Synthetic marker") }
        assertTrue(result.exceptionOrNull() is LocalDataUnavailableException)
    }

    @Test fun cannot_create_key_when_opening_encrypted_store_or_accept_tampered_ciphertext() {
        val body = testLocalFileCipher.encryptToBytes("Synthetic marker")
        val calls = mutableListOf<Boolean>()
        val unavailable = LocalFileCipher { create ->
            calls.add(create)
            throw KeyStoreException("Synthetic unavailable key")
        }
        val read = runCatching { unavailable.decryptFromBytes(body) }
        assertTrue(read.exceptionOrNull() is LocalDataUnavailableException)
        assertEquals(listOf(false), calls)
        body[body.lastIndex] = (body.last().toInt() xor 1).toByte()
        val tampered = runCatching { testLocalFileCipher.decryptFromBytes(body) }
        assertTrue(tampered.exceptionOrNull() is LocalDataUnavailableException)
    }

    @Test fun routine_mutation_preserves_malformed_data_including_partially_valid_json() = runTest {
        val dir = folder.newFolder()
        val path = dir.resolve("custom_routines.json")
        val store = CustomRoutineStore(dir, testLocalFileCipher)
        assertTrue(store.list().isEmpty())
        for (invalid in listOf("not-a-json-list", """[{"id":"legacy","name":"Legacy","steps":["a"]},42]""")) {
            val original = invalid.encodeToByteArray()
            path.writeBytes(original)
            val read = runCatching { store.list() }
            val save = runCatching { store.save("Synthetic routine", listOf("test step")) }
            val delete = runCatching { store.delete("legacy") }
            assertTrue(read.exceptionOrNull() is IOException)
            assertTrue(save.exceptionOrNull() is IOException)
            assertTrue(delete.exceptionOrNull() is IOException)
            assertArrayEquals(original, path.readBytes())
            assertFalse(dir.resolve("custom_routines.json.tmp").exists())
        }
    }

    @Test fun unavailable_write_key_never_overwrites_valid_legacy_routines() = runTest {
        val dir = folder.newFolder()
        val path = dir.resolve("custom_routines.json")
        val original = """[{"id":"old","name":"Old","steps":["synthetic step"]}]""".encodeToByteArray()
        path.writeBytes(original)
        val store = CustomRoutineStore(dir, LocalFileCipher { throw KeyStoreException("Blocked") })
        assertEquals("Old", store.list().single().name)
        assertTrue(runCatching { store.save("Second", listOf("new step")) }.exceptionOrNull() is IOException)
        assertArrayEquals(original, path.readBytes())
        assertFalse(dir.resolve("custom_routines.json.tmp").exists())

        val recovered = CustomRoutineStore(dir, testLocalFileCipher)
        recovered.save("Second", listOf("new step"))
        assertEquals("MYA1", path.readBytes().copyOfRange(0, 4).decodeToString())
        assertEquals(listOf("Second", "Old"), recovered.list().map { it.name })
    }

    @Test fun committed_chat_snapshot_matches_reopened_history() = runTest {
        val dir = folder.newFolder()
        val store = ChatHistoryStore(dir, testLocalFileCipher)
        val first = SavedChatMessage(true, "First")
        store.upsertSession("one", listOf(first))
        store.upsertSession("two", listOf(SavedChatMessage(true, "Second")))
        val committed = store.saveAndList("one", listOf(first, SavedChatMessage(false, "Answer", panel = com.example.myassistant.core.ResponsePanel.REMINDERS)))
        assertEquals(listOf("one", "two"), committed.map { it.id })
        assertEquals(committed, ChatHistoryStore(dir, testLocalFileCipher).loadSessions())
    }

    @Test fun temporary_key_loss_preserves_all_encrypted_user_stores() = runTest {
        val dir = folder.newFolder()
        PersonalMemoryStore(dir, testLocalFileCipher).remember("First synthetic memory")
        ChatHistoryStore(dir, testLocalFileCipher).upsertSession(null, listOf(SavedChatMessage(true, "First synthetic message")))
        PersonalDocumentStore(dir, testLocalFileCipher).add("First document", "text", "Synthetic contents")
        CustomRoutineStore(dir, testLocalFileCipher).save("First routine", listOf("synthetic step"))
        val initial = dir.listFiles()!!.associate { it.name to it.readBytes() }
        val unavailable = LocalFileCipher { throw KeyStoreException("Temporarily unavailable") }

        assertTrue(runCatching {
            PersonalMemoryStore(dir, unavailable).remember("Second synthetic memory")
        }.exceptionOrNull() is LocalDataUnavailableException)
        assertTrue(runCatching {
            ChatHistoryStore(dir, unavailable).upsertSession(null, listOf(SavedChatMessage(true, "Second synthetic message")))
        }.exceptionOrNull() is LocalDataUnavailableException)
        assertTrue(runCatching {
            PersonalDocumentStore(dir, unavailable).add("Second document", "text", "New synthetic contents")
        }.exceptionOrNull() is LocalDataUnavailableException)
        assertTrue(runCatching {
            CustomRoutineStore(dir, unavailable).save("Second routine", listOf("new step"))
        }.exceptionOrNull() is LocalDataUnavailableException)

        assertEquals(initial.keys, dir.listFiles()!!.map { it.name }.toSet())
        initial.forEach { (name, bytes) -> assertArrayEquals(bytes, dir.resolve(name).readBytes()) }
        assertEquals("First synthetic memory", PersonalMemoryStore(dir, testLocalFileCipher).all().single())
        assertEquals("First synthetic message", ChatHistoryStore(dir, testLocalFileCipher).loadSessions().single().messages.single().text)
        assertEquals("First document", PersonalDocumentStore(dir, testLocalFileCipher).all().single().title)
        assertEquals("First routine", CustomRoutineStore(dir, testLocalFileCipher).list().single().name)
    }
}
