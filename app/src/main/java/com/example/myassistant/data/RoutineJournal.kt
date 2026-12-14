package com.example.myassistant.data

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** A single encrypted checkpoint. Never persists a callback, approval, transcript or child output. */
internal class RoutineJournal(directory: File, private val crypto: LocalFileCipher) {
    data class State(
        val revision: String,
        val plan: CustomRoutine? = null,
        val index: Int = 0,
        val inFlight: Boolean = false,
    )

    private val file = File(directory, "routine_progress.v1").toPath()
    private val tmp = file.resolveSibling("routine_progress.v1.tmp")

    suspend fun load(): State = withContext(Dispatchers.IO) { io.withLock { read() } }

    // No persistence lock is held while a tool runs. Reject concurrent discard/start requests.
    suspend fun <T> exclusive(action: suspend () -> T): T {
        val key = file.toAbsolutePath().normalize().toString()
        check(active.add(key)) { "Routine busy" }
        return try { action() } finally { active.remove(key) }
    }

    /** Compare-and-swap prevents stale decisions, even across a completed or discarded run. */
    suspend fun change(expected: State, plan: CustomRoutine? = null, index: Int = 0, inFlight: Boolean = false): State =
        withContext(Dispatchers.IO) {
            io.withLock {
                check(read() == expected) { "Stale routine decision" }
                val next = State(UUID.randomUUID().toString(), plan, index, inFlight)
                val json = JSONObject().put("version", 1).put("revision", next.revision)
                if (plan != null) {
                    json.put("id", plan.id).put("name", plan.name).put("steps", JSONArray(plan.steps))
                        .put("index", index).put("inFlight", inFlight)
                }
                val bytes = crypto.encryptToBytes(json.toString())
                try {
                    java.io.FileOutputStream(tmp.toFile()).use { out ->
                        out.write(bytes)
                        out.fd.sync()
                    }
                    LocalFileCrypto.atomicMoveWithFallback(tmp, file)
                } finally {
                    Files.deleteIfExists(tmp)
                }
                check(read() == next) { "Checkpoint verification failed" }
                next
            }
        }

    private fun read(): State {
        val bytes = try {
            Files.readAllBytes(file)
        } catch (_: NoSuchFileException) {
            if (Files.exists(tmp)) throw IOException("Incomplete routine checkpoint")
            return State("")
        }
        // This file has no legacy plaintext format. LocalFileCipher otherwise permits legacy reads.
        if (bytes.size !in 32..32_768 || !bytes.copyOfRange(0, 4).contentEquals(header)) {
            throw IOException("Invalid routine checkpoint")
        }
        val json = JSONObject(crypto.decryptFromBytes(bytes))
        require(json.getInt("version") == 1)
        val revision = UUID.fromString(json.getString("revision")).toString()
        if (json.length() == 2) return State(revision)
        require(json.length() == 7)
        val array = json.getJSONArray("steps")
        require(array.length() in 1..6)
        val steps = List(array.length()) { array.getString(it).also { step -> require(step.length in 1..160) } }
        val plan = CustomRoutine(json.getString("id"), json.getString("name"), steps)
        val index = json.getInt("index")
        require(index in steps.indices && plan.id.isNotBlank() && plan.name.isNotBlank())
        return State(revision, plan, index, json.getBoolean("inFlight"))
    }

    private companion object {
        val header = "MYA1".toByteArray(Charsets.US_ASCII)
        val io = Mutex()
        val active = ConcurrentHashMap.newKeySet<String>()
    }
}
