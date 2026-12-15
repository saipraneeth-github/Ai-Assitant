package com.example.myassistant.llm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class GpuGuard { CLEAR, PENDING, FAILED, UNAVAILABLE }

internal data class BackendState(
    val preferred: TextBackend = TextBackend.CPU,
    val remember: Boolean = false,
    val guard: GpuGuard = GpuGuard.CLEAR,
    val ready: Boolean = false,
    val working: Boolean = false,
    val error: String? = null,
)

internal fun restoredBackend(saved: String?, guard: String?): BackendState {
    // Missing or unrecognized choices never opt the user in.
    val selected = TextBackend.entries.firstOrNull { it.name == saved }
    return BackendState(
        preferred = selected ?: TextBackend.CPU,
        remember = selected != null,
        guard = when (guard) {
            null -> GpuGuard.CLEAR
            "PENDING" -> GpuGuard.PENDING
            "FAILED" -> GpuGuard.FAILED
            else -> GpuGuard.PENDING
        },
        ready = true,
    )
}

internal data class TextStartup<T>(
    val requested: TextBackend,
    val chosen: LoadAttempt,
    val engine: T,
    val gpuSuppressed: Boolean,
)

/**
 * One instance per Preview application, shared across model replacements.
 * A missing preference means session-only. The independent safety record stores
 * no prompt, model path, device ID or preferred backend.
 */
class BackendPreferences internal constructor(
    private val read: suspend () -> BackendState,
    private val writePreference: suspend (TextBackend?) -> Unit,
    private val writeGuard: suspend (GpuGuard) -> Unit,
) {
    private val mutex = Mutex()
    private val current = MutableStateFlow(BackendState())
    internal val state = current.asStateFlow()

    internal suspend fun restore() = mutex.withLock { restoreLocked() }

    private suspend fun restoreLocked() {
        if (current.value.ready) return
        current.value = try {
            read()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            BackendState(
                ready = true, guard = GpuGuard.UNAVAILABLE,
                error = "Backend settings unavailable. Using CPU until restart.",
            )
        }
    }

    internal suspend fun choose(backend: TextBackend) = change { it.copy(preferred = backend) }

    internal suspend fun remember(enabled: Boolean) = change { it.copy(remember = enabled) }

    private suspend fun change(transform: (BackendState) -> BackendState) = mutex.withLock {
        restoreLocked()
        val before = current.value
        if (before.guard == GpuGuard.UNAVAILABLE) return@withLock
        val next = transform(before).copy(error = null)
        if (!before.remember && !next.remember) {
            current.value = next
            return@withLock
        }
        current.value = before.copy(working = true)
        try {
            withContext(NonCancellable) {
                writePreference(next.preferred.takeIf { next.remember })
                current.value = next
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            current.value = before.copy(error = "Not saved. Your previous backend choice is unchanged.")
        } finally {
            current.value = current.value.copy(working = false)
        }
    }

    /** The only way to clear a persisted failure outside a successful initialization. */
    internal suspend fun retryGpu() = mutex.withLock {
        restoreLocked()
        if (current.value.guard == GpuGuard.FAILED || current.value.guard == GpuGuard.PENDING) {
            recordGuard(GpuGuard.CLEAR)
        }
    }

    private suspend fun recordGuard(value: GpuGuard): Boolean = withContext(NonCancellable) {
        try {
            writeGuard(value)
            current.value = current.value.copy(guard = value, error = null)
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // If completion could not be recorded, the preflight marker remains on disk.
            val blocked = current.value.guard.takeUnless { it == GpuGuard.CLEAR } ?: GpuGuard.PENDING
            current.value = current.value.copy(
                guard = blocked,
                error = "Could not save GPU safety status. Further GPU starts are paused.",
            )
            false
        }
    }

    /**
     * Invoked under the native lifecycle lock, including lazy load and preloading.
     * A diagnostic override honors an existing guard but does not write any settings.
     */
    internal suspend fun <T> start(
        modelBytes: Long,
        budget: LoadBudget?,
        diagnostic: TextBackend?,
        initialize: (LoadAttempt) -> T,
        foreground: Boolean = true,
    ): TextStartup<T> = mutex.withLock {
        restoreLocked()
        val selected = diagnostic ?: current.value.preferred
        val plan = textLoadPlan(selected, modelBytes, budget)
        val wantsGpu = plan.first().backend == TextBackend.GPU
        current.value = current.value.copy(working = true)
        try {
            val allowGpu = wantsGpu && foreground && current.value.guard == GpuGuard.CLEAR &&
                (diagnostic != null || recordGuard(GpuGuard.PENDING))
            val candidates = if (wantsGpu && !allowGpu) plan.drop(1) else plan
            val (chosen, engine) = initializeTextBackend(candidates) { attempt ->
                currentCoroutineContext().ensureActive()
                if (attempt.backend != TextBackend.GPU || diagnostic != null) {
                    initialize(attempt)
                } else {
                    val loaded = try {
                        initialize(attempt)
                    } catch (cancelled: CancellationException) {
                        // An interrupted initialization is not a confirmed driver failure.
                        throw cancelled
                    } catch (missing: LinkageError) {
                        recordGuard(GpuGuard.FAILED)
                        throw missing
                    } catch (failure: Exception) {
                        recordGuard(GpuGuard.FAILED)
                        throw failure
                    }
                    // Failure to clear does not discard a successfully initialized engine.
                    recordGuard(GpuGuard.CLEAR)
                    loaded
                }
            }
            TextStartup(selected, chosen, engine, wantsGpu && !allowGpu)
        } finally {
            current.value = current.value.copy(working = false)
        }
    }
}
