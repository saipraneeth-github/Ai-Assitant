package com.example.myassistant.data

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Explicitly and automatically saved memories in `files/memory.md` inside app-private storage,
 * encrypted at rest via [LocalFileCrypto] on Android devices.
 *
 * Entries are stored oldest-first (file order). [recall] returns newest-first for spoken recall;
 * the memory-manager UI (T-083) uses [all] plus index-based [replaceAt]/[deleteAt] so an edit or
 * deletion targets a stable position. Every mutation writes to a temp file and moves atomically
 * (with a non-atomic fallback when unsupported by the filesystem).
 */
class PersonalMemoryStore(directory: File) {
    private val file = File(directory, "memory.md").toPath()
    private val temporary = File(directory, "memory.md.tmp").toPath()
    private val mutex = Mutex()

    suspend fun remember(text: String) = withContext(Dispatchers.IO) {
        val entry = sanitize(text)
        require(entry.isNotBlank())
        mutex.withLock {
            val current = readEntries()
            writeEntries((current + entry).takeLast(MAX_ENTRIES))
        }
    }

    /**
     * Saves [text] into `memory.md` only if an equivalent entry does not already exist.
     * Used by automatic post-chat learning so memory grows cleanly without duplicates.
     */
    suspend fun rememberIfNew(text: String): Boolean = withContext(Dispatchers.IO) {
        val entry = sanitize(text)
        if (entry.length !in 4..240) return@withContext false
        val normalized = normalizeForDedup(entry)
        mutex.withLock {
            val current = readEntries()
            if (current.any { normalizeForDedup(it) == normalized }) return@withLock false
            writeEntries((current + entry).takeLast(MAX_ENTRIES))
            true
        }
    }

    suspend fun recall(keyword: String = "", limit: Int = 5): List<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            readEntries().asReversed().asSequence()
                .filter { it.contains(keyword, ignoreCase = true) }
                .take(limit)
                .toList()
        }
    }

    /** All entries in file order (oldest first). The index is the stable id used by the UI. */
    suspend fun all(): List<String> = withContext(Dispatchers.IO) {
        mutex.withLock { readEntries() }
    }

    /** Replaces the entry at [index] (file order). Returns false for a bad index or blank text. */
    suspend fun replaceAt(index: Int, newText: String): Boolean = withContext(Dispatchers.IO) {
        val entry = sanitize(newText)
        if (entry.isBlank()) return@withContext false
        mutex.withLock {
            val entries = readEntries().toMutableList()
            if (index !in entries.indices) return@withLock false
            entries[index] = entry
            writeEntries(entries)
            true
        }
    }

    /** Deletes the entry at [index] (file order). Returns false for a bad index. */
    suspend fun deleteAt(index: Int): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val entries = readEntries().toMutableList()
            if (index !in entries.indices) return@withLock false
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

    private fun normalizeForDedup(text: String): String =
        text.lowercase().replace(Regex("[^\\p{L}\\p{N}\\s]"), "").replace(Regex("\\s+"), " ").trim()

    private fun writeEntries(entries: List<String>) {
        file.parent?.let { Files.createDirectories(it) }
        val content = buildString {
            appendLine("# MyAssistant memory")
            entries.forEach { appendLine("- $it") }
        }
        try {
            Files.write(temporary, LocalFileCrypto.encryptToBytes(content))
            LocalFileCrypto.atomicMoveWithFallback(temporary, file)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun readEntries(): List<String> {
        if (Files.notExists(file)) return emptyList()
        val raw = runCatching { Files.readAllBytes(file) }.getOrNull() ?: return emptyList()
        val text = runCatching { LocalFileCrypto.decryptFromBytes(raw) }.getOrElse {
            quarantineCorruptFile()
            return emptyList()
        }
        return text.lineSequence()
            .filter { it.startsWith("- ") }
            .map { it.removePrefix("- ") }
            .toList()
    }

    private fun quarantineCorruptFile() {
        runCatching {
            val backup = file.resolveSibling("memory.md.corrupt.${System.currentTimeMillis()}")
            LocalFileCrypto.atomicMoveWithFallback(file, backup)
        }
    }

    private companion object {
        const val MAX_ENTRIES = 80
    }
}
