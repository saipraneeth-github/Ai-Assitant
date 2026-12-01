package com.example.myassistant.data

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Explicitly saved memories, in a Markdown file inside the app's private storage.
 *
 * Entries are stored oldest-first (file order). [recall] returns newest-first for spoken recall;
 * the memory-manager UI (T-083) uses [all] plus index-based [replaceAt]/[deleteAt] so an edit or
 * deletion targets a stable position. Every mutation is an atomic temp-file move, so a crash mid
 * write never leaves a half-written memory file.
 */
class PersonalMemoryStore(directory: File) {
    private val file = File(directory, "memory.md").toPath()
    private val temporary = File(directory, "memory.md.tmp").toPath()
    private val mutex = Mutex()

    suspend fun remember(text: String) = withContext(Dispatchers.IO) {
        val entry = sanitize(text)
        require(entry.isNotBlank())
        mutex.withLock { writeEntries(readEntries() + entry) }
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

    private fun writeEntries(entries: List<String>) {
        try {
            Files.write(temporary, buildString {
                appendLine("# MyAssistant memory")
                entries.forEach { appendLine("- $it") }
            }.toByteArray(Charsets.UTF_8))
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun readEntries(): List<String> =
        if (Files.notExists(file)) emptyList()
        else Files.readAllLines(file, Charsets.UTF_8)
            .filter { it.startsWith("- ") }
            .map { it.removePrefix("- ") }
}
