package com.example.myassistant.data

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Explicitly saved memories, in a Markdown file inside the app's private storage. */
class PersonalMemoryStore(directory: File) {
    private val file = File(directory, "memory.md").toPath()
    private val temporary = File(directory, "memory.md.tmp").toPath()
    private val mutex = Mutex()

    suspend fun remember(text: String) = withContext(Dispatchers.IO) {
        val entry = text.trim().replace(Regex("""[\r\n]+"""), " ")
        require(entry.isNotBlank())
        mutex.withLock {
            val entries = readEntries() + entry
            try {
                Files.write(temporary, buildString {
                    appendLine("# MyAssistant memory")
                    entries.forEach { appendLine("- $it") }
                }.toByteArray(Charsets.UTF_8))
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally {
                Files.deleteIfExists(temporary)
            }
            Unit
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

    suspend fun clear(): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            Files.deleteIfExists(temporary)
            Files.deleteIfExists(file)
        }
    }

    private fun readEntries(): List<String> =
        if (Files.notExists(file)) emptyList()
        else Files.readAllLines(file, Charsets.UTF_8)
            .filter { it.startsWith("- ") }
            .map { it.removePrefix("- ") }
}
