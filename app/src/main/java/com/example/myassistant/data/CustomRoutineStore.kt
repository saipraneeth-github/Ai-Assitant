package com.example.myassistant.data

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class CustomRoutine(
    val id: String,
    val name: String,
    val steps: List<String>,
)

/**
 * Persists user-created multi-step voice routines (`files/custom_routines.json`) with atomic-move
 * safety so users can define their own shortcuts like "study mode" or "leaving office" by voice.
 */
class CustomRoutineStore(filesDir: File) {
    private val file = File(filesDir, "custom_routines.json")
    private val mutex = Mutex()

    suspend fun list(): List<CustomRoutine> = withContext(Dispatchers.IO) {
        mutex.withLock { readAllLocked() }
    }

    suspend fun save(name: String, steps: List<String>): CustomRoutine = withContext(Dispatchers.IO) {
        val cleanName = name.trim().take(48)
        val cleanSteps = steps.map { it.trim().take(160) }.filter { it.isNotEmpty() }.take(MAX_STEPS)
        require(cleanName.isNotEmpty() && cleanSteps.isNotEmpty()) {
            "Routine needs a name and at least one step."
        }
        val id = sanitizeId(cleanName)
        val routine = CustomRoutine(id = id, name = cleanName, steps = cleanSteps)
        mutex.withLock {
            val updated = readAllLocked().filterNot { it.id == id }.toMutableList()
            updated.add(0, routine)
            writeAllLocked(updated.take(MAX_ROUTINES))
        }
        routine
    }

    suspend fun delete(nameOrId: String): Boolean = withContext(Dispatchers.IO) {
        val id = sanitizeId(nameOrId)
        mutex.withLock {
            val current = readAllLocked()
            val remaining = current.filterNot { it.id == id || it.name.equals(nameOrId.trim(), ignoreCase = true) }
            if (remaining.size == current.size) return@withLock false
            writeAllLocked(remaining)
            true
        }
    }

    suspend fun find(query: String): CustomRoutine? {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return null
        val all = list()
        return all.firstOrNull { it.name.equals(needle, ignoreCase = true) || it.id == sanitizeId(needle) }
    }

    private fun readAllLocked(): List<CustomRoutine> {
        if (!file.isFile || file.length() == 0L) return emptyList()
        return runCatching {
            val array = JSONArray(LocalFileCrypto.decryptFromBytes(Files.readAllBytes(file.toPath())))
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val name = obj.optString("name").ifBlank { id }
                    val stepsArr = obj.optJSONArray("steps") ?: continue
                    val steps = List(stepsArr.length()) { stepsArr.optString(it).trim() }.filter { it.isNotEmpty() }
                    if (steps.isNotEmpty()) add(CustomRoutine(id, name, steps))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeAllLocked(routines: List<CustomRoutine>) {
        file.parentFile?.mkdirs()
        val array = JSONArray()
        routines.forEach { routine ->
            val stepsArr = JSONArray()
            routine.steps.forEach { stepsArr.put(it) }
            array.put(
                JSONObject()
                    .put("id", routine.id)
                    .put("name", routine.name)
                    .put("steps", stepsArr),
            )
        }
        val tmp = File(file.parentFile, "${file.name}.tmp").toPath()
        try {
            Files.write(tmp, LocalFileCrypto.encryptToBytes(array.toString()))
            LocalFileCrypto.atomicMoveWithFallback(tmp, file.toPath())
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    private fun sanitizeId(raw: String): String =
        raw.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "routine" }.take(48)

    private companion object {
        const val MAX_ROUTINES = 32
        const val MAX_STEPS = 6
    }
}
