package com.example.myassistant.data

import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.Source
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONException

data class SavedChatMessage(
    val isUser: Boolean,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val origin: AnswerOrigin = AnswerOrigin.LOCAL,
    val keyPoints: List<String> = emptyList(),
    val sources: List<Source> = emptyList(),
    val lookupSuggestion: String? = null,
    val panel: com.example.myassistant.core.ResponsePanel? = null,
)

data class SavedChatSession(
    val id: String,
    val title: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val messages: List<SavedChatMessage>,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val customTitle: Boolean = false,
)

internal class ChatHistoryFull : IOException("All chat history slots are protected.")

internal data class ChatSaveResult(
    val sessions: List<SavedChatSession>,
    val replacedOldest: Boolean,
)

internal sealed interface ChatEdit {
    data class Rename(val name: String) : ChatEdit
    data class Pin(val pinned: Boolean) : ChatEdit
    data class Archive(val archived: Boolean) : ChatEdit
}

/**
 * Local, app-private persistent chat history (`files/chat_history.json`), encrypted at rest via
 * [LocalFileCrypto]. Corrupt files are quarantined rather than silently overwritten.
 */
class ChatHistoryStore internal constructor(
    filesDir: File,
    private val crypto: LocalFileCipher,
) {
    constructor(filesDir: File) : this(filesDir, LocalFileCrypto.cipher)

    private val file = File(filesDir, "chat_history.json")
    private val mutex = Mutex()

    suspend fun loadSessions(): List<SavedChatSession> = withContext(Dispatchers.IO) {
        mutex.withLock { readAllLocked() }
    }

    suspend fun upsertSession(
        sessionId: String?,
        messages: List<SavedChatMessage>,
    ): SavedChatSession = saveAndList(sessionId, messages).first()

    /** Reuse the committed snapshot instead of reopening and decrypting every chat after each message. */
    internal suspend fun saveAndList(
        sessionId: String?,
        messages: List<SavedChatMessage>,
    ): List<SavedChatSession> = saveWithRetention(sessionId, messages).sessions

    internal suspend fun saveWithRetention(
        sessionId: String?,
        messages: List<SavedChatMessage>,
    ): ChatSaveResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            val sessions = readAllLocked().toMutableList()
            val now = System.currentTimeMillis()
            val id = sessionId ?: UUID.randomUUID().toString()
            val existingIndex = sessions.indexOfFirst { it.id == id }
            val createdAt = if (existingIndex >= 0) sessions[existingIndex].createdAtMs else now
            val existing = sessions.getOrNull(existingIndex)
            val title = existing?.takeIf { it.customTitle }?.title ?: deriveTitle(messages)
            val updated = SavedChatSession(
                id = id,
                title = title,
                createdAtMs = createdAt,
                updatedAtMs = now,
                messages = messages.takeLast(MAX_MESSAGES_PER_SESSION),
                pinned = existing?.pinned ?: false,
                archived = existing?.archived ?: false,
                customTitle = existing?.customTitle ?: false,
            )
            // Newest first on disk. Pins and archives are equally protected. Never trim on an update.
            val atCapacity = existingIndex < 0 && sessions.size >= MAX_SESSIONS
            if (existingIndex >= 0) {
                sessions.removeAt(existingIndex)
            } else if (atCapacity) {
                val oldest = sessions.indexOfLast { !it.pinned && !it.archived }
                if (oldest < 0 || sessions.size > MAX_SESSIONS) throw ChatHistoryFull()
                sessions.removeAt(oldest)
            }
            sessions.add(0, updated)
            writeAllLocked(sessions)
            ChatSaveResult(sessions, replacedOldest = atCapacity)
        }
    }

    /** Change metadata on the latest committed snapshot, never a stale UI copy of its messages. */
    internal suspend fun editSession(sessionId: String, edit: ChatEdit): List<SavedChatSession> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val sessions = readAllLocked().toMutableList()
                val index = sessions.indexOfFirst { it.id == sessionId }
                if (index < 0) return@withLock sessions
                val current = sessions[index]
                sessions[index] = when (edit) {
                    is ChatEdit.Rename -> {
                        val name = edit.name.trim().replace(Regex("\\s+"), " ")
                        if (name.length !in 1..80) return@withLock sessions
                        current.copy(title = name, customTitle = true)
                    }
                    is ChatEdit.Pin -> current.copy(pinned = edit.pinned)
                    is ChatEdit.Archive -> current.copy(archived = edit.archived)
                }
                writeAllLocked(sessions)
                sessions
            }
        }

    suspend fun deleteSession(sessionId: String): List<SavedChatSession> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val remaining = readAllLocked().filterNot { it.id == sessionId }
            writeAllLocked(remaining)
            remaining
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        mutex.withLock {
            Files.deleteIfExists(file.toPath())
            Unit
        }
    }

    private fun deriveTitle(messages: List<SavedChatMessage>): String {
        val firstUser = messages.firstOrNull { it.isUser }?.text?.trim().orEmpty()
        if (firstUser.isEmpty()) return "New conversation"
        val singleLine = firstUser.replace(Regex("\\s+"), " ")
        return if (singleLine.length <= 54) singleLine else singleLine.take(51).trimEnd() + "…"
    }

    private fun readAllLocked(): List<SavedChatSession> {
        val bytes = try {
            Files.readAllBytes(file.toPath())
        } catch (_: NoSuchFileException) {
            return emptyList()
        }
        val text = crypto.decryptFromBytes(bytes)
        val array = try {
            JSONArray(text)
        } catch (_: JSONException) {
            quarantineCorruptFile()
            return emptyList()
        }
        return buildList {
            for (i in 0 until array.length()) {
                val parsed = runCatching { parseSession(array.optJSONObject(i)) }.getOrNull()
                if (parsed != null) add(parsed)
            }
        }.sortedByDescending { it.updatedAtMs }
    }

    private fun parseSession(obj: JSONObject?): SavedChatSession? {
        if (obj == null) return null
        val id = obj.optString("id").takeIf { it.isNotBlank() } ?: return null
        val title = obj.optString("title").ifBlank { "Conversation" }
        val created = obj.optLong("createdAtMs", 0L)
        val updated = obj.optLong("updatedAtMs", created)
        val msgsJson = obj.optJSONArray("messages") ?: JSONArray()
        val messages = buildList {
            for (j in 0 until msgsJson.length()) {
                val msg = runCatching { parseMessage(msgsJson.optJSONObject(j), updated) }.getOrNull()
                if (msg != null) add(msg)
            }
        }
        return if (messages.isEmpty()) null else SavedChatSession(
            id, title, created, updated, messages,
            pinned = obj.optBoolean("pinned", false),
            archived = obj.optBoolean("archived", false),
            customTitle = obj.optBoolean("customTitle", false),
        )
    }

    private fun parseMessage(m: JSONObject?, fallbackTs: Long): SavedChatMessage? {
        if (m == null) return null
        val text = m.optString("text")
        if (text.isEmpty()) return null
        val originName = m.optString("origin", AnswerOrigin.LOCAL.name)
        val origin = runCatching { AnswerOrigin.valueOf(originName) }.getOrDefault(AnswerOrigin.LOCAL)
        val kpArray = m.optJSONArray("keyPoints") ?: JSONArray()
        val keyPoints = List(kpArray.length()) { kpArray.optString(it) }.filter { it.isNotBlank() }
        val srcArray = m.optJSONArray("sources") ?: JSONArray()
        val sources = buildList {
            for (k in 0 until srcArray.length()) {
                val s = srcArray.optJSONObject(k) ?: continue
                val url = s.optString("url")
                if (url.isNotBlank()) add(Source(s.optString("title", url), url))
            }
        }
        return SavedChatMessage(
            isUser = m.optBoolean("isUser", false),
            text = text,
            timestampMs = m.optLong("timestampMs", fallbackTs),
            origin = origin,
            panel = com.example.myassistant.core.ResponsePanel.entries.firstOrNull { it.name == m.optString("panel") },
            keyPoints = keyPoints,
            sources = sources,
            lookupSuggestion = m.optString("lookupSuggestion").takeIf { it.isNotBlank() },
        )
    }

    private fun quarantineCorruptFile() {
        val backup = File(file.parentFile, "${file.name}.corrupt.${UUID.randomUUID()}")
        LocalFileCrypto.atomicMoveWithFallback(file.toPath(), backup.toPath())
    }

    private fun writeAllLocked(sessions: List<SavedChatSession>) {
        file.parentFile?.mkdirs()
        val array = JSONArray()
        sessions.forEach { session ->
            val msgsArray = JSONArray()
            session.messages.forEach { msg ->
                val kpArray = JSONArray()
                msg.keyPoints.forEach { kpArray.put(it) }
                val srcArray = JSONArray()
                msg.sources.forEach { src ->
                    srcArray.put(JSONObject().put("title", src.title).put("url", src.url))
                }
                msgsArray.put(
                    JSONObject()
                        .put("isUser", msg.isUser)
                        .put("text", msg.text)
                        .put("timestampMs", msg.timestampMs)
                        .put("origin", msg.origin.name)
                        .put("panel", msg.panel?.name ?: "")
                        .put("keyPoints", kpArray)
                        .put("sources", srcArray)
                        .put("lookupSuggestion", msg.lookupSuggestion ?: ""),
                )
            }
            array.put(
                JSONObject()
                    .put("id", session.id)
                    .put("title", session.title)
                    .put("pinned", session.pinned)
                    .put("archived", session.archived)
                    .put("customTitle", session.customTitle)
                    .put("createdAtMs", session.createdAtMs)
                    .put("updatedAtMs", session.updatedAtMs)
                    .put("messages", msgsArray),
            )
        }
        val tmp = File(file.parentFile, "${file.name}.tmp").toPath()
        try {
            Files.write(tmp, crypto.encryptToBytes(array.toString()))
            LocalFileCrypto.atomicMoveWithFallback(tmp, file.toPath())
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    private companion object {
        const val MAX_SESSIONS = 100
        const val MAX_MESSAGES_PER_SESSION = 2_000
    }
}
