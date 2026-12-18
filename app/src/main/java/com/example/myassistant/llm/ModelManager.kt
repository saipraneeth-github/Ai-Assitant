package com.example.myassistant.llm

import android.content.ComponentCallbacks2
import android.content.Context
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.LlmException
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns the single on-device model (ARCHITECTURE §4.2, D11). It is a decorator over the runtime
 * engine: the rest of the app only ever touches [llm]. The decorator adds lazy load, busy tracking,
 * and a global idle-unload timer; the runtime engine itself is produced by [engineFactory] (T-052).
 *
 * v1 models are side-loaded (`adb push`); there is no download or token handling here.
 *
 * Rules: never unload while a generation is running (busy counter); the idle timer restarts when a
 * generation finishes; only one model is kept in RAM at a time ([switchTo] unloads the previous one).
 *
 * The [modelsDir] is injected so tests can point at a temp directory; use [modelsDirFor] to derive it
 * from a Context in the app.
 */
class ModelManager(
    private val engineFactory: (File) -> LlmEngine,
    private val scope: CoroutineScope,
    /** Side-load directory; public so the debug screen can show the adb push target. */
    val modelsDir: File,
    idleTimeout: Flow<Long> = flowOf(DEFAULT_IDLE_TIMEOUT_MS),
    private val internalModelsDir: File? = null,
    unlockRamRestriction: Flow<Boolean> = flowOf(false),
) {

    /** The model currently selected. */
    private val selected = kotlinx.coroutines.flow.MutableStateFlow(ModelCatalog.DEFAULT)
    internal val selection: kotlinx.coroutines.flow.StateFlow<ModelInfo> get() = selected
    val active: ModelInfo get() = selection.value

    internal val stopping: Boolean
        get() = synchronized(lock) { (engine as? LiteRtLlmEngine)?.isStopping == true }

    /** Global idle-unload timeout (D11). Updated from SettingsStore; default 10 minutes. */
    @Volatile
    var idleTimeoutMs: Long = DEFAULT_IDLE_TIMEOUT_MS

    /** When true, skips automatic trim-memory and idle unloads so the model stays resident in RAM. */
    @Volatile
    var unlockRam: Boolean = false
        private set

    private val lock = Any()
    private var engineFile: File = modelFile(active)
    private var engine: LlmEngine = engineFactory(engineFile)
    private var busy = 0
    private var visionReserved = false
    private var unloadAfterWork = false

    internal val textPerformance: TextPerformance?
        get() = synchronized(lock) { (engine as? LiteRtLlmEngine)?.performance }

    /** Never force a live conversation or a Private Lens reservation to stop. */
    internal fun selectTextBackend(backend: TextBackend?): Boolean = synchronized(lock) {
        val target = engine as? LiteRtLlmEngine ?: return@synchronized false
        if (busy != 0 || target.isLoaded) return@synchronized false
        target.selectBackend(backend)
        true
    }
    private var idleJob: Job? = null

    /** The ONLY LlmEngine the rest of the app uses. */
    val llm: LlmEngine = object : LlmEngine {
        override val isLoaded: Boolean get() = synchronized(lock) { engine.isLoaded }

        override suspend fun load() {
            val current = beginWork()
            try {
                current.load()
            } finally {
                finishWork()
            }
        }

        override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flow {
            val current = beginWork()
            try {
                // Lazy load inside the busy window so trim-memory can never unload mid-load.
                // Idempotent per §4.1; engines also auto-load, so this never double-loads.
                if (!current.isLoaded) current.load()
                current.generateStream(prompt, maxTokens).collect { emit(it) }
            } finally {
                finishWork()
            }
        }

        override fun unload() {
            synchronized(lock) {
                if (busy == 0) {
                    idleJob?.cancel()
                    engine.unload()
                }
            }
        }
    }

    init {
        scope.launch { idleTimeout.collect { synchronized(lock) { idleTimeoutMs = it; scheduleIdleUnload() } } }
        scope.launch {
            unlockRamRestriction.collect { unlocked ->
                synchronized(lock) {
                    unlockRam = unlocked
                    scheduleIdleUnload()
                }
            }
        }
    }

    /** Prefer an app-owned model previously staged with `adb shell run-as`. */
    fun modelFile(info: ModelInfo): File {
        val internal = internalModelsDir?.resolve(info.fileName)
        return internal?.takeIf { it.isFile && it.canRead() && it.length() > 0 }
            ?: modelsDir.resolve(info.fileName)
    }

    /** True when the file is present and non-empty. */
    fun isInstalled(info: ModelInfo): Boolean {
        val file = modelFile(info)
        return file.isFile && file.canRead() && file.length() > 0
    }

    internal enum class Integrity { MISSING, UNREADABLE, NO_REFERENCE, CHANGED, MATCH, DIFFERENT }

    /** Explicit diagnostic only. Never hash a multi-gigabyte bundle on startup or per turn. */
    internal suspend fun integrity(info: ModelInfo): Integrity = withContext(Dispatchers.IO) {
        val file = modelFile(info)
        val size = file.length()
        if (!file.isFile || size <= 0) return@withContext Integrity.MISSING
        if (!file.canRead()) return@withContext Integrity.UNREADABLE
        val expected = info.sha256 ?: return@withContext Integrity.NO_REFERENCE
        val modified = file.lastModified()
        val actual = sha256Hex(file) ?: return@withContext Integrity.UNREADABLE
        when {
            file != modelFile(info) || file.length() != size || modified != file.lastModified() -> Integrity.CHANGED
            actual.equals(expected, ignoreCase = true) -> Integrity.MATCH
            else -> Integrity.DIFFERENT
        }
    }

    suspend fun verify(info: ModelInfo): Boolean = when (integrity(info)) {
        Integrity.MATCH, Integrity.NO_REFERENCE -> true
        else -> false
    }

    /**
     * Unloads the active engine (when idle) and awaits full native teardown so another
     * LiteRT-LM instance (such as Private Lens vision) can initialize safely without cache/RAM collision.
     */
    suspend fun unloadAndAwait(): Boolean = withExclusiveModel(releasing = true) { true } ?: false

    /**
     * Hold the model slot across text teardown and the entire vision session. Reserving
     * only teardown is insufficient: a text turn could load its model before vision
     * initializes, leaving both native engines resident. Null means a session was busy.
     */
    internal suspend fun <T : Any> withVisionModel(block: suspend (File) -> T): T? =
        withExclusiveModel(releasing = false, block)

    private var releasingText = false

    private suspend fun <T : Any> withExclusiveModel(releasing: Boolean, block: suspend (File) -> T): T? {
        val (target, selectedModel) = synchronized(lock) {
            if (busy != 0) return null
            visionReserved = !releasing
            releasingText = releasing
            busy++
            idleJob?.cancel()
            engine to modelFile(active)
        }
        try {
            if (target is LiteRtLlmEngine) {
                if (!target.unloadAndAwait()) return null
            } else {
                target.unload()
            }
            return block(selectedModel)
        } finally {
            synchronized(lock) {
                visionReserved = false
                releasingText = false
                busy--
                scheduleIdleUnload()
            }
        }
    }

    /**
     * Selects a different model, unloading the previous one. One model in RAM.
     * Throws [IllegalStateException] while a generation is running — never unload mid-generation.
     */
    fun switchTo(info: ModelInfo) = synchronized(lock) {
        if (info.id == active.id) return@synchronized
        check(busy == 0) { "Cannot switch model while a generation is running." }
        check(!stopping) { "The model is still stopping. Restart the app if needed." }
        idleJob?.cancel()
        engine.unload()
        selected.value = info
        engineFile = modelFile(info)
        engine = engineFactory(engineFile)
    }

    /**
     * Fire-and-forget load; call when a web/summarize intent starts (D11). Counts as busy while
     * loading, then starts the idle countdown so a preloaded-but-unused model still unloads.
     */
    fun preload() {
        scope.launch {
            try {
                llm.load()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The requesting skill can report a load failure when it attempts generation.
            }
        }
    }

    /**
     * Called from Application.onTrimMemory. Unloads when idle and memory pressure is meaningful:
     * RUNNING_CRITICAL (15) or at least BACKGROUND (40). Constants verified against AOSP.
     */
    fun onTrimMemory(level: Int) {
        val critical = level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE
        synchronized(lock) {
            if (critical || (!unlockRam && level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)) {
                if (busy == 0) {
                    llm.unload()
                } else if (critical && !visionReserved) {
                    // Remember pressure even while a long turn has the engine pinned.
                    unloadAfterWork = true
                }
            }
        }
    }

    private fun beginWork(): LlmEngine = synchronized(lock) {
        if (stopping) throw LlmException("The local model is still stopping. Restart the app if needed.")
        if (releasingText) throw LlmException("The model is still closing. Try again once it is released.")
        if (visionReserved) {
            throw LlmException("The local model is analyzing an image or PDF. Try again when it finishes.")
        }
        idleJob?.cancel()
        if (busy == 0) {
            val selectedFile = modelFile(active)
            if (selectedFile != engineFile) {
                engine.unload()
                engine = engineFactory(selectedFile)
                engineFile = selectedFile
            }
        }
        busy++
        engine
    }

    private fun finishWork() = synchronized(lock) {
        busy--
        if (busy == 0 && unloadAfterWork) {
            unloadAfterWork = false
            idleJob?.cancel()
            if (engine.isLoaded) engine.unload()
        } else {
            scheduleIdleUnload()
        }
    }

    /** (Re)starts the idle-unload countdown. No-op while busy, unlocked, or when nothing is loaded. */
    private fun scheduleIdleUnload() {
        idleJob?.cancel()
        if (unlockRam || busy > 0 || !engine.isLoaded || idleTimeoutMs == Long.MAX_VALUE) return
        idleJob = scope.launch {
            delay(idleTimeoutMs)
            synchronized(lock) {
                if (!unlockRam && busy == 0 && engine.isLoaded) engine.unload()
            }
        }
    }

    private suspend fun sha256Hex(file: File): String? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    companion object {
        const val DEFAULT_IDLE_TIMEOUT_MS = 10L * 60 * 1000

        /** Side-load directory: external files "models", falling back to internal filesDir/models. */
        fun modelsDirFor(context: Context): File =
            context.getExternalFilesDir("models") ?: File(context.filesDir, "models")
    }
}
