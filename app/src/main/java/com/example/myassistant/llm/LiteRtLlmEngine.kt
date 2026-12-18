package com.example.myassistant.llm

import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.LlmException
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class LiteRtLlmEngine(
    private val model: File,
    private val cacheDir: File,
    private val debugLoadErrors: Boolean = false,
    private val cleanupScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val memoryInfo: () -> android.app.ActivityManager.MemoryInfo? = { null },
    private val backendPreferences: BackendPreferences? = null,
    private val thermalStatus: () -> Int = { 0 },
    private val lowRamDevice: () -> Boolean = { false },
    private val gpuForeground: () -> Boolean = { true },
) : LlmEngine {
    @Volatile
    internal var performance = TextPerformance()
        private set

    // Non-Preview session selection, or an isolated, read-only Preview instrumentation override.
    // Preview UI changes go through BackendPreferences, never this diagnostic path.
    private var diagnostic: TextBackend? = null

    internal fun selectBackend(backend: TextBackend?) {
        if (backendPreferences != null) diagnostic = backend
        performance = TextPerformance(
            requested = backend ?: backendPreferences?.state?.value?.preferred ?: TextBackend.CPU,
        )
    }

    private val mutex = Mutex()
    private val drain = NativeDrain()
    internal val isStopping: Boolean get() = drain.busy || releaseGate.failed

    @Volatile
    private var engine: Engine? = null

    @Volatile
    private var activeContextTokens: Int = EXTENDED_CONTEXT_TOKENS

    override val isLoaded: Boolean get() = engine != null

    override suspend fun load() {
        withContext(worker) {
            mutex.withLock { loadIfNeeded() }
        }
    }

    override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flow {
        if (prompt.isBlank()) throw LlmException("Enter a prompt first.")
        if (maxTokens < 1 || prompt.length > MAX_PROMPT_LENGTH) {
            throw LlmException("prompt too long")
        }
        mutex.withLock {
            if (isStopping) {
                throw LlmException("The local model is still stopping. Reopen the app if it stays unavailable.")
            }
            val loaded = loadIfNeeded()
            if (maxTokens >= activeContextTokens) {
                throw LlmException("prompt too long")
            }
            try {
                performance = performance.copy(decodeTokensPerSecond = null)
                val style = kotlinx.coroutines.currentCoroutineContext()[AnswerStyle]
                val conversation = loaded.createConversation(ConversationConfig(
                    automaticToolCalling = false,
                    samplerConfig = style?.let {
                        SamplerConfig(topK = it.topK, topP = it.topP, temperature = it.temperature)
                    },
                ))
                var cleanupDeferred = false
                try {
                    emitAll(stream(conversation, prompt, maxTokens) { finished ->
                        cleanupDeferred = true
                        drain.track(cleanupScope.async<Unit>(Dispatchers.IO) {
                            runCatching { conversation.cancelProcess() }
                            finished.await()
                            runCatching { conversation.close() }
                        })
                    })
                    performance = performance.copy(decodeTokensPerSecond = decodeRate(conversation))
                } finally {
                    if (!cleanupDeferred) conversation.close()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: LlmException) {
                throw e
            } catch (e: Exception) {
                throw generationFailure(e)
            } catch (_: OutOfMemoryError) {
                unload() // Scheduled after the stream mutex and deferred native cleanup.
                throw LlmException("Out of memory. Close other apps or select a smaller model and retry.")
            }
        }
    }.flowOn(worker)

    override fun unload() {
        cleanupScope.launch(worker) {
            unloadCurrent()
        }
    }

    /** False means native cleanup is not finished. The caller must not start another engine. */
    internal suspend fun unloadAndAwait() = withContext(worker) {
        unloadCurrent()
    }

    private suspend fun unloadCurrent(): Boolean =
        mutex.withLock {
            if (releaseGate.failed || !drain.awaitSafeRelease()) return@withLock false
            // Serialize native teardown against any subsequent engine initialization across instances.
            nativeLifecycleLock.withLock release@{
                if (releaseGate.failed) return@release false
                val target = engine ?: return@release true
                if (!releaseGate.release { target.close() }) return@release false
                performance = TextPerformance(requested = performance.requested)
                engine = null
                true
            }
        }

    private suspend fun loadIfNeeded(): Engine {
        if (isStopping) throw LlmException("The local model is still stopping. Restart the app if it stays unavailable.")
        engine?.let { return it }
        if (!model.isFile || model.length() == 0L) {
            throw LlmException("Install ${model.name} in the model directory first.")
        }
        if (!model.canRead()) {
            throw LlmException("MyAssistant can't read the model. Copy it to the app's private model directory.")
        }
        val heat = try { thermalStatus() } catch (_: RuntimeException) { android.os.PowerManager.THERMAL_STATUS_MODERATE }
        val limited = try { lowRamDevice() } catch (_: RuntimeException) { true }
        val budget = try {
            memoryInfo()?.let { LoadBudget(it.availMem, it.threshold, it.lowMemory, heat, limited) }
        } catch (_: RuntimeException) {
            null // Unknown memory never opts Auto into GPU.
        }
        if (budget == null && (heat >= android.os.PowerManager.THERMAL_STATUS_MODERATE || limited)) {
            throw LlmException("Can't verify available memory. Let the phone cool and retry.")
        }
        val modelBytes = model.length()
        return nativeLifecycleLock.withLock {
            releaseGate.requireAvailable()
            engine?.let { return@withLock it }
            val startedNanos = System.nanoTime()
            try {
                val foreground = backendPreferences == null || gpuForeground()
                val (requested, chosen, ready, suppressed) = if (backendPreferences != null) {
                    backendPreferences.start(modelBytes, budget, diagnostic, ::initializeCandidate, foreground)
                } else {
                    val selected = performance.requested
                    val plan = textLoadPlan(selected, modelBytes, budget)
                    val (attempt, candidate) = initializeTextBackend(plan, ::initializeCandidate)
                    TextStartup(selected, attempt, candidate, gpuSuppressed = false)
                }
                activeContextTokens = chosen.contextTokens
                engine = ready
                performance = TextPerformance(
                    requested = requested,
                    active = chosen.backend,
                    contextTokens = chosen.contextTokens,
                    loadMs = (System.nanoTime() - startedNanos) / 1_000_000L,
                    headroomMiB = budget?.headroom?.div(1_048_576L),
                    note = when {
                        budget?.compact == true -> "Heat or device limits. Using compact CPU context."
                        suppressed && !foreground -> "Background load used CPU. Release and reload in Preview to use GPU."
                        suppressed -> "GPU startup paused. Using CPU."
                        budget != null && budget.headroom < modelBytes ->
                            "Limited memory. Using compact CPU context."
                        requested == TextBackend.AUTO && budget == null ->
                            "Memory budget unavailable. Using CPU."
                        requested != TextBackend.CPU && chosen.backend == TextBackend.CPU ->
                            "GPU unavailable. Using CPU."
                        else -> null
                    },
                )
                ready
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: LlmException) {
                throw failure
            } catch (_: LinkageError) {
                throw LlmException("The on-device runtime is unavailable on this device.")
            } catch (_: OutOfMemoryError) {
                throw LlmException("Not enough memory. Close other apps or choose a smaller model.")
            } catch (_: Exception) {
                throw LlmException("I couldn't load the model. Check the file in Engine under Models, then try CPU.")
            }
        }
    }

    /** The v0.18.0 flag is read on initialization. Restore it before releasing the shared native lock. */
    @OptIn(ExperimentalApi::class)
    private fun initializeCandidate(attempt: LoadAttempt): Engine {
        val gpu = attempt.backend == TextBackend.GPU
        val cache = if (gpu) cacheDir.resolve("text-gpu").apply { check(isDirectory || mkdirs()) } else cacheDir
        val previous = ExperimentalFlags.enableBenchmark
        Engine.setNativeMinLogSeverity(if (debugLoadErrors) LogSeverity.ERROR else LogSeverity.INFINITY)
        try {
            ExperimentalFlags.enableBenchmark = true
            val candidate = Engine(
                EngineConfig(
                    modelPath = model.absolutePath,
                    backend = if (gpu) Backend.GPU() else Backend.CPU(),
                    maxNumTokens = attempt.contextTokens,
                    cacheDir = cache.absolutePath,
                ),
            )
            try {
                candidate.initialize()
                return candidate
            } catch (failure: Throwable) {
                if (candidate.isInitialized()) candidate.close()
                throw failure
            }
        } finally {
            ExperimentalFlags.enableBenchmark = previous
            Engine.setNativeMinLogSeverity(LogSeverity.INFINITY)
        }
    }

    @OptIn(ExperimentalApi::class)
    private fun decodeRate(conversation: Conversation): Double? = try {
        val stats = conversation.getBenchmarkInfo()
        stats.lastDecodeTokensPerSecond.takeIf {
            stats.lastDecodeTokenCount > 0 && it.isFinite() && it > 0
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null // Optional counters must not turn a valid answer into a failed turn.
    } catch (_: LinkageError) {
        null
    }

    private fun stream(
        conversation: Conversation,
        prompt: String,
        maxTokens: Int,
        deferCleanup: (Deferred<Unit>) -> Unit,
    ): Flow<String> = flow {
        val finished = CompletableDeferred<Unit>()
        var started = false
        try {
            emitAll(callbackFlow<String> {
                conversation.sendMessageAsync(
                    message = Message.user(prompt),
                    callback = object : MessageCallback {
                        override fun onMessage(message: Message) {
                            val delta = message.toString()
                            if (delta.isNotEmpty()) trySend(delta)
                        }

                        override fun onDone() {
                            finished.complete(Unit)
                            close()
                        }

                        override fun onError(throwable: Throwable) {
                            finished.complete(Unit)
                            close(if (throwable is OutOfMemoryError) throwable else generationFailure(throwable))
                        }
                    },
                    maxOutputToken = maxTokens,
                    thinkingConfig = ThinkingConfig(enableThinking = false),
                )
                started = true
                awaitClose {}
            }.buffer(Channel.UNLIMITED))
        } finally {
            if (started && !finished.isCompleted) {
                // An absent terminal callback must not hold the assistant's voice or UI turn.
                deferCleanup(finished)
            }
        }
    }

    private fun generationFailure(error: Throwable): LlmException {
        val detail = error.message.orEmpty()
        val contextLimit = detail.contains("token", ignoreCase = true) &&
            listOf("max", "limit", "exceed", "too long", "context").any { detail.contains(it, ignoreCase = true) }
        return LlmException(if (contextLimit) "prompt too long" else "The model couldn't finish the response.")
    }

    companion object {
        private const val EXTENDED_CONTEXT_TOKENS = 8192
        private const val MAX_PROMPT_LENGTH = 32_768
        /** Prevents native initialization and close from running at the same time across text & vision engines. */
        private val nativeLifecycleLock = Mutex()
        internal val releaseGate = NativeReleaseGate()
        @OptIn(ExperimentalCoroutinesApi::class)
        private val worker = Dispatchers.IO.limitedParallelism(1)

        internal suspend fun <T> withNativeLifecycleLock(block: suspend () -> T): T =
            nativeLifecycleLock.withLock {
                releaseGate.requireAvailable()
                block()
            }
    }
}

/** Called under the process-wide native lifecycle mutex. Failed close requires process restart. */
internal class NativeReleaseGate {
    @Volatile var failed = false
        private set

    fun requireAvailable() {
        if (failed) throw LlmException("The local model couldn't stop safely. Restart the app.")
    }

    fun release(close: () -> Unit): Boolean {
        if (failed) return false
        return try {
            close()
            true
        } catch (_: Exception) {
            failed = true
            false
        }
    }
}
