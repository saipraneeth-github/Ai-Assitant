package com.example.myassistant.ir

import com.example.myassistant.data.LocalFileCrypto
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class IrMacroStep(
    val profileQuery: String,
    val buttonName: String,
    val delayAfterMs: Long = 350L,
)

data class IrMacro(
    val id: String,
    val name: String,
    val steps: List<IrMacroStep>,
)

/**
 * Persists custom multi-step Flipper IR macros (`files/ir_remotes/macros.json`) for voice and
 * one-tap appliance sequences (e.g., "cool down bedroom", "living room off").
 */
class IrMacroStore(private val rootDir: File) {
    class Full : IOException("Macro limit reached")
    private val file = File(rootDir, "macros.json")
    private val mutex = Mutex()

    suspend fun list(): List<IrMacro> = withContext(Dispatchers.IO) {
        mutex.withLock { readAllLocked() }
    }

    suspend fun save(macro: IrMacro): IrMacro = withContext(Dispatchers.IO) {
        require(macro.steps.isNotEmpty()) { "Macro must contain at least one IR step." }
        val name = macro.name.trim().ifEmpty { macro.id }.take(60)
        require(name.isNotEmpty())
        mutex.withLock {
            val all = readAllLocked()
            val existing = if (macro.id.isEmpty()) all.firstOrNull { it.name.equals(name, true) }
                else all.firstOrNull { it.id == macro.id }
            if (existing == null && all.size >= MAX_MACROS) throw Full()
            val base = sanitizeId(macro.id.ifBlank { name })
            val safeId = existing?.id ?: if (all.none { it.id == base }) base else java.util.UUID.randomUUID().toString()
            val normalized = macro.copy(id = safeId, name = name)
            val current = all.filterNot { it.id == safeId }.toMutableList()
            current.add(0, normalized)
            writeAllLocked(current)
            normalized
        }
    }

    suspend fun delete(id: String): Boolean = withContext(Dispatchers.IO) {
        val safeId = id
        mutex.withLock {
            val current = readAllLocked()
            val updated = current.filterNot { it.id == safeId }
            if (updated.size == current.size) return@withLock false
            writeAllLocked(updated)
            true
        }
    }

    suspend fun findMatching(query: String): IrMacro? {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return null
        val all = list()
        return all.firstOrNull { it.name.equals(needle, ignoreCase = true) }
            ?: all.singleOrNull { needle.contains(it.name.lowercase()) || it.name.lowercase().contains(needle) }
    }

    private fun readAllLocked(): List<IrMacro> {
        val contents = try {
            Files.readAllBytes(file.toPath()).toString(Charsets.UTF_8)
        } catch (_: java.nio.file.NoSuchFileException) {
            return emptyList()
        }
        return try {
            val array = JSONArray(contents)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val id = obj.getString("id").takeIf { it.isNotBlank() } ?: throw IOException("Invalid macro ID")
                    val name = obj.optString("name").ifBlank { id }
                    val stepsJson = obj.getJSONArray("steps")
                    val steps = buildList {
                        for (j in 0 until stepsJson.length()) {
                            val s = stepsJson.getJSONObject(j)
                            val profile = s.optString("profileQuery").trim()
                            val button = s.optString("buttonName").trim()
                            val delayMs = s.optLong("delayAfterMs", 350L).coerceIn(100L, 2_000L)
                            if (profile.isEmpty() || button.isEmpty()) throw IOException("Incomplete macro step")
                            add(IrMacroStep(profile, button, delayMs))
                        }
                    }
                    if (steps.isEmpty()) throw IOException("Empty macro")
                    add(IrMacro(id, name, steps))
                }
            }
        } catch (error: org.json.JSONException) {
            throw IOException("Unreadable IR macros", error)
        }
    }

    private fun writeAllLocked(macros: List<IrMacro>) {
        rootDir.mkdirs()
        val array = JSONArray()
        macros.forEach { macro ->
            val stepsArr = JSONArray()
            macro.steps.forEach { step ->
                stepsArr.put(
                    JSONObject()
                        .put("profileQuery", step.profileQuery)
                        .put("buttonName", step.buttonName)
                        .put("delayAfterMs", step.delayAfterMs),
                )
            }
            array.put(
                JSONObject()
                    .put("id", macro.id)
                    .put("name", macro.name)
                    .put("steps", stepsArr),
            )
        }
        val tmp = File(rootDir, "macros.json.tmp").toPath()
        try {
            Files.write(tmp, array.toString().toByteArray(Charsets.UTF_8))
            LocalFileCrypto.atomicMoveWithFallback(tmp, file.toPath())
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    private fun sanitizeId(raw: String): String =
        raw.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "macro" }.take(48)

    private companion object {
        const val MAX_MACROS = 32
    }
}
