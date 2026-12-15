package com.example.myassistant.llm

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class NativeDrainTest {
    @Test fun noCallbackTimesOutSafelyAndLateCallbackAllowsRelease() = runTest {
        val drain = NativeDrain()
        val callback = CompletableDeferred<Unit>()
        var closed = false
        val cleanup = backgroundScope.async {
            callback.await()
            closed = true
        }
        drain.track(cleanup)
        assertTrue(drain.busy)
        assertFalse(drain.awaitSafeRelease())
        assertEquals(3_000L, testScheduler.currentTime)
        assertFalse(closed)
        assertTrue(drain.busy)
        assertFalse(cleanup.isCancelled)
        callback.complete(Unit)
        cleanup.await()
        assertTrue(closed)
        assertTrue(drain.awaitSafeRelease())
        assertFalse(drain.busy)
    }

    @Test fun cancelledCleanupDoesNotAuthorizeReuse() = runTest {
        val drain = NativeDrain()
        assertTrue(drain.awaitSafeRelease())
        val cleanup = CompletableDeferred<Unit>()
        drain.track(cleanup)
        cleanup.cancel()
        assertFalse(drain.awaitSafeRelease())
        assertTrue(drain.busy)
    }
}
