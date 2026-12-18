package com.example.myassistant.data

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class MemoryEditResult { SAVED, DUPLICATE, STALE, INVALID }

/**
 * Explicitly and automatically saved memories in `files/memory.md` inside app-private storage,
 * encrypted at rest via [LocalFileCrypto] on Android devices.
 *
 * Entries are stored oldest-first (file order). [recall] returns newest-first for spoken recall;
 * the memory-manager UI (T-083) uses [all] plus index-based [replaceAt]/[deleteAt] so an edit or
 * deletion can check the value at that position before writing. Every mutation writes to a temp file and moves atomically
 * (with a non-atomic fallback when unsupported by the filesystem).
 */
class PersonalMemoryStore internal constructor(
    directory: File,
    private val crypto: LocalFileCipher,
) {
    constructor(directory: File) : this(directory, LocalFileCrypto.cipher)

    private val file = File(directory, "memory.md").toPath()
    private val temporary = File(directory, "memory.md.tmp").toPath()
    private val mutex = Mutex()

    suspend fun remember(text: String) {
        require(addResult(text) != MemoryEditResult.INVALID)
    }

    internal suspend fun addResult(text: String): MemoryEditResult = withContext(Dispatchers.IO) {
        val entry = sanitize(text)
        if (entry.isBlank()) return@withContext MemoryEditResult.INVALID
        mutex.withLock {
            val current = readEntries()
            val key = LocalRecall.identity(entry)
            if (current.any { LocalRecall.identity(it) == key }) return@withLock MemoryEditResult.DUPLICATE
            writeEntries((current + entry).takeLast(MAX_ENTRIES))
            MemoryEditResult.SAVED
        }
    }

    /**
     * Saves [text] into `memory.md` only if an equivalent entry does not already exist.
     * Used by automatic post-chat learning so memory grows cleanly without duplicates.
     */
    suspend fun rememberIfNew(text: String): Boolean = rememberIfNew(text) { true }

    /** The final check must only read local policy; never infer, call out or re-enter this store. */
    internal suspend fun rememberIfNew(text: String, mayWrite: suspend () -> Boolean): Boolean = withContext(Dispatchers.IO) {
        val entry = sanitize(text)
        if (entry.length !in 4..240) return@withContext false
        val normalized = LocalRecall.identity(entry)
        mutex.withLock {
            val current = readEntries()
            if (current.any { LocalRecall.identity(it) == normalized }) return@withLock false
            if (!mayWrite()) return@withLock false
            writeEntries((current + entry).takeLast(MAX_ENTRIES))
            true
        }
    }

    suspend fun recall(keyword: String = "", limit: Int = 5): List<String> = withContext(Dispatchers.IO) {
        mutex.withLock { LocalRecall.recall(keyword, readEntries(), limit) }
    }

    /** All entries in file order (oldest first). Pair the index with the displayed text for edits. */
    suspend fun all(): List<String> = withContext(Dispatchers.IO) {
        mutex.withLock { readEntries() }
    }

    suspend fun replaceAt(index: Int, newText: String, expectedText: String? = null): Boolean =
        replaceAtResult(index, newText, expectedText) == MemoryEditResult.SAVED

    /** Resolve conflicts under the same lock as the write. A stale selection takes precedence. */
    internal suspend fun replaceAtResult(
        index: Int, newText: String, expectedText: String?,
    ): MemoryEditResult = withContext(Dispatchers.IO) {
        val entry = sanitize(newText)
        if (entry.isBlank()) return@withContext MemoryEditResult.INVALID
        mutex.withLock {
            val entries = readEntries().toMutableList()
            if (index !in entries.indices || (expectedText != null && entries[index] != expectedText)) {
                return@withLock MemoryEditResult.STALE
            }
            if (entries[index] == entry) return@withLock MemoryEditResult.SAVED
            val key = LocalRecall.identity(entry)
            if (entries.indices.any { it != index && LocalRecall.identity(entries[it]) == key }) {
                return@withLock MemoryEditResult.DUPLICATE
            }
            entries[index] = entry
            writeEntries(entries)
            MemoryEditResult.SAVED
        }
    }

    /** A shifted or edited selection is never a reason to delete a different value. */
    suspend fun deleteAt(index: Int, expectedText: String? = null): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val entries = readEntries().toMutableList()
            if (index !in entries.indices || (expectedText != null && entries[index] != expectedText)) return@withLock false
            entries.removeAt(index)
            writeEntries(entries)
            true
        }
    }

    suspend fun clear(): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            Files.deleteIfExists(temporary)
            Files.deleteIfExists(file)
        }
    }

    private fun sanitize(text: String): String = text.trim().replace(Regex("""[\r\n]+"""), " ")

    private fun writeEntries(entries: List<String>) {
        file.parent?.let { Files.createDirectories(it) }
        val content = buildString {
            appendLine("# MyAssistant memory")
            entries.forEach { appendLine("- $it") }
        }
        try {
            Files.write(temporary, crypto.encryptToBytes(content))
            LocalFileCrypto.atomicMoveWithFallback(temporary, file)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun readEntries(): List<String> {
        if (Files.notExists(file)) return emptyList()
        val text = crypto.decryptFromBytes(Files.readAllBytes(file))
        return text.lineSequence()
            .filter { it.startsWith("- ") }
            .map { it.removePrefix("- ") }
            .toList()
    }

    private companion object {
        const val MAX_ENTRIES = 80
    }
}
