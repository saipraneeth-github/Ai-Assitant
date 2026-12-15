package com.example.myassistant.data

import java.io.File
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

/**
 * One user-ingested document or Private Lens capture stored in the local Second Brain.
 */
data class PersonalDocument(
    val id: String,
    val title: String,
    val sourceType: String, // "pdf", "text", "lens"
    val text: String,
    val createdAtMs: Long,
    val pageCount: Int = 1,
)

/**
 * App-private, AES-256-GCM encrypted store (`files/personal_documents.json`) for documents,
 * PDFs, and Private Lens captures indexed into the on-device Second Brain RAG.
 */
class PersonalDocumentStore internal constructor(
    private val baseDir: File,
    private val crypto: LocalFileCipher,
) {
    constructor(baseDir: File) : this(baseDir, LocalFileCrypto.cipher)

    private val mutex = Mutex()
    private val file: File get() = File(baseDir, FILE_NAME)

    suspend fun all(): List<PersonalDocument> = mutex.withLock {
        withContext(Dispatchers.IO) { readLocked() }
    }

    suspend fun add(
        title: String,
        sourceType: String,
        text: String,
        pageCount: Int = 1,
    ): PersonalDocument? {
        val cleanTitle = title.trim().ifBlank { "Untitled document" }.take(120)
        val cleanText = text.trim()
        if (cleanText.isEmpty() || cleanText.length > MAX_DOC_CHARS) return null
        val doc = PersonalDocument(
            id = UUID.randomUUID().toString(),
            title = cleanTitle,
            sourceType = sourceType.trim().lowercase().ifBlank { "text" },
            text = cleanText,
            createdAtMs = System.currentTimeMillis(),
            pageCount = pageCount.coerceAtLeast(1),
        )
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                val existing = readLocked()
                existing.firstOrNull {
                    it.title == doc.title && it.sourceType == doc.sourceType && it.text == doc.text
                }?.let { return@withContext it }
                if (existing.size >= MAX_DOCUMENTS) return@withContext null
                writeLocked(listOf(doc) + existing)
                doc
            }
        }
    }

    suspend fun delete(id: String): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            val existing = readLocked()
            val updated = existing.filterNot { it.id == id }
            if (updated.size == existing.size) return@withContext false
            writeLocked(updated)
            true
        }
    }

    suspend fun clear() = mutex.withLock {
        withContext(Dispatchers.IO) {
            Files.deleteIfExists(file.toPath())
            Unit
        }
    }

    private fun readLocked(): List<PersonalDocument> {
        val bytes = try {
            Files.readAllBytes(file.toPath())
        } catch (_: NoSuchFileException) {
            return emptyList()
        }
        val raw = crypto.decryptFromBytes(bytes)
        return try {
            if (raw.isBlank()) return emptyList()
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    val title = obj.optString("title", "").trim()
                    val text = obj.optString("text", "").trim()
                    if (id.isEmpty() || text.isEmpty()) continue
                    add(
                        PersonalDocument(
                            id = id,
                            title = title.ifEmpty { "Document" },
                            sourceType = obj.optString("sourceType", "text"),
                            text = text,
                            createdAtMs = obj.optLong("createdAtMs", 0L),
                            pageCount = obj.optInt("pageCount", 1).coerceAtLeast(1),
                        ),
                    )
                }
            }
        } catch (_: JSONException) {
            quarantineCorruptFile()
            emptyList()
        }
    }

    private fun quarantineCorruptFile() {
        val backup = File(baseDir, "$FILE_NAME.corrupt.${UUID.randomUUID()}")
        LocalFileCrypto.atomicMoveWithFallback(file.toPath(), backup.toPath())
    }

    private fun writeLocked(docs: List<PersonalDocument>) {
        baseDir.mkdirs()
        val array = JSONArray()
        docs.forEach { doc ->
            array.put(
                JSONObject()
                    .put("id", doc.id)
                    .put("title", doc.title)
                    .put("sourceType", doc.sourceType)
                    .put("text", doc.text)
                    .put("createdAtMs", doc.createdAtMs)
                    .put("pageCount", doc.pageCount),
            )
        }
        val tmp = File(baseDir, "$FILE_NAME.tmp")
        try {
            tmp.writeBytes(crypto.encryptToBytes(array.toString()))
            LocalFileCrypto.atomicMoveWithFallback(tmp.toPath(), file.toPath())
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    companion object {
        private const val FILE_NAME = "personal_documents.json"
        const val MAX_DOCUMENTS = 50
        const val MAX_DOC_CHARS = 18_000

        /**
         * Splits a long document into overlapping semantic chunks so RAG retrieves
         * the exact relevant paragraph instead of truncating at the first 300 chars.
         */
        fun chunkText(
            text: String,
            maxChunkChars: Int = 360,
            overlapChars: Int = 60,
            maxChunks: Int = Int.MAX_VALUE,
        ): List<String> {
            val clean = text.replace(Regex("""\s+"""), " ").trim()
            if (clean.isEmpty()) return emptyList()
            if (clean.length <= maxChunkChars) return listOf(clean)

            val chunks = mutableListOf<String>()
            var start = 0
            require(maxChunkChars > 0 && overlapChars in 0 until maxChunkChars)
            while (start < clean.length && chunks.size < maxChunks) {
                var end = minOf(start + maxChunkChars, clean.length)
                if (end < clean.length) {
                    val lastBreak = clean.lastIndexOfAny(charArrayOf('.', '!', '?', ';', ' '), end - 1)
                    if (lastBreak > start + maxChunkChars / 2) {
                        end = lastBreak + 1
                    }
                }
                val slice = clean.substring(start, end).trim()
                if (slice.isNotEmpty()) chunks.add(slice)
                if (end >= clean.length) break
                // Advance from the actual punctuation break, not the nominal chunk size.
                start = maxOf(start + 1, end - overlapChars)
            }
            return chunks
        }
    }
}
