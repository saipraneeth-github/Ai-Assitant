package com.example.myassistant.llm

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Cancellation is asynchronous. The separate cleanup job retains the conversation until
 * native code signals completion. Bound the caller's wait, never kill that job or close
 * the engine underneath it. A late terminal callback makes a later release safe.
 */
internal class NativeDrain {
    @Volatile private var job: Deferred<Unit>? = null
    val busy: Boolean get() = job?.let { !it.isCompleted || it.isCancelled } == true

    fun track(cleanup: Deferred<Unit>) {
        check(!busy)
        job = cleanup
    }

    suspend fun awaitSafeRelease(): Boolean {
        val pending = job ?: return true
        return withTimeoutOrNull(3_000L) {
            pending.join()
            !pending.isCancelled
        } ?: false
    }
}
