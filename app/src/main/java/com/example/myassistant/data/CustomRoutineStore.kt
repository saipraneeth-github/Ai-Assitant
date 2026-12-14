package com.example.myassistant.data

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONException

data class CustomRoutine(
    val id: String,
    val name: String,
    val steps: List<String>,
)

/**
 * Persists user-created multi-step voice routines (`files/custom_routines.json`) with atomic-move
 * safety so users can define their own shortcuts like "study mode" or "leaving office" by voice.
 */
class CustomRoutineStore internal constructor(
    filesDir: File,
    private val crypto: LocalFileCipher,
) {
    constructor(filesDir: File) : this(filesDir, LocalFileCrypto.cipher)

    internal val journal by lazy { RoutineJournal(filesDir, crypto) }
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
        mutex.withLock {
            val current = readAllLocked()
            val existing = current.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }
            val base = sanitizeId(cleanName)
            val id = existing?.id ?: if (current.none { it.id == base }) base else java.util.UUID.randomUUID().toString()
            val routine = CustomRoutine(id = id, name = cleanName, steps = cleanSteps)
            val updated = current.filterNot { it.id == id }.toMutableList()
            updated.add(0, routine)
            writeAllLocked(updated.take(MAX_ROUTINES))
            routine
        }
    }

    suspend fun delete(nameOrId: String): Boolean = withContext(Dispatchers.IO) {
        val name = nameOrId.trim()
        mutex.withLock {
            val current = readAllLocked()
            val remaining = current.filterNot { it.name.equals(name, ignoreCase = true) }
            if (remaining.size == current.size) return@withLock false
            writeAllLocked(remaining)
            true
        }
    }

    suspend fun find(query: String): CustomRoutine? {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return null
        val all = list()
        return all.firstOrNull { it.name.equals(needle, ignoreCase = true) }
    }

    private fun readAllLocked(): List<CustomRoutine> {
        val bytes = try {
            Files.readAllBytes(file.toPath())
        } catch (_: NoSuchFileException) {
            return emptyList()
        }
        return try {
            val array = JSONArray(crypto.decryptFromBytes(bytes))
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val id = obj.getString("id")
                    val name = obj.optString("name").ifBlank { id }
                    val stepsArr = obj.getJSONArray("steps")
                    val steps = List(stepsArr.length()) { stepsArr.getString(it).trim() }
                    if (id.isBlank() || steps.isEmpty() || steps.any { it.isBlank() }) {
                        throw JSONException("Incomplete routine record")
                    }
                    add(CustomRoutine(id, name, steps))
                }
            }
        } catch (error: JSONException) {
            // A malformed file is not an empty file. Leave it intact for recovery.
            throw IOException("Custom routines could not be read.", error)
        }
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
            Files.write(tmp, crypto.encryptToBytes(array.toString()))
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
