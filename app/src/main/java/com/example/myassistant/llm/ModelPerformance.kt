package com.example.myassistant.llm

import com.example.myassistant.core.LlmException
import kotlinx.coroutines.CancellationException

/** Session-only by default. Preview can opt into a remembered choice. */
internal enum class TextBackend(val label: String) { CPU("CPU"), GPU("GPU"), AUTO("Auto") }

internal data class TextPerformance(
    val requested: TextBackend = TextBackend.CPU,
    val active: TextBackend? = null,
    val loadMs: Long? = null,
    val contextTokens: Int? = null,
    val decodeTokensPerSecond: Double? = null,
    val headroomMiB: Long? = null,
    val note: String? = null,
)

internal data class LoadAttempt(val backend: TextBackend, val contextTokens: Int)

/**
 * Android's threshold is device-specific. Available RAM includes reclaimable pages, so
 * model length is a sizing hint, not proof that the native allocator can fit the model.
 */
internal data class LoadBudget(val available: Long, val threshold: Long, val low: Boolean,
    val thermalStatus: Int = 0, val lowRamDevice: Boolean = false,
) {
    val compact: Boolean get() = lowRamDevice || thermalStatus >= android.os.PowerManager.THERMAL_STATUS_MODERATE
    val headroom: Long get() = (available - threshold).coerceAtLeast(0L)
}

internal fun textLoadPlan(
    requested: TextBackend,
    modelBytes: Long,
    budget: LoadBudget?,
): List<LoadAttempt> {
    if (budget != null && (budget.low || budget.headroom == 0L)) {
        throw LlmException("Memory is low. Close other apps or select a smaller model, then try again.")
    }
    if (budget != null && budget.thermalStatus >= android.os.PowerManager.THERMAL_STATUS_SEVERE) {
        throw LlmException("Phone is too warm. Let it cool before loading the model.")
    }
    val constrained = budget != null && (budget.compact || budget.headroom < modelBytes)
    return buildList {
        // Only opt-in GPU and Auto use the measured 4K GPU path. Auto needs a known budget.
        if (!constrained && (requested == TextBackend.GPU ||
                (requested == TextBackend.AUTO && budget != null))) {
            add(LoadAttempt(TextBackend.GPU, 4096))
        }
        if (!constrained) add(LoadAttempt(TextBackend.CPU, 8192))
        add(LoadAttempt(TextBackend.CPU, 4096))
    }
}

/** Only initialization may retry. A generation (including a partial stream) is never replayed. */
internal inline fun <T> initializeTextBackend(
    attempts: List<LoadAttempt>,
    initialize: (LoadAttempt) -> T,
): Pair<LoadAttempt, T> {
    for (attempt in attempts) {
        try {
            return attempt to initialize(attempt)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (missing: LinkageError) {
            if (attempt.backend != TextBackend.GPU) throw missing
        } catch (failure: Exception) {
            if (attempt == attempts.last()) throw failure
        }
    }
    error("No local model configuration")
}
