package com.example.myassistant.llm

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackendPreferencesTest {
    private val ample = LoadBudget(4000, 500, false)

    private class Storage(var saved: String? = null, var marker: String? = null) {
        val writes = mutableListOf<String>()
        var failRead = false
        var failPreference = false
        var failGuard: GpuGuard? = null
        var beforeRead: suspend () -> Unit = {}
        var beforeSave: suspend () -> Unit = {}

        fun restart() = BackendPreferences(
            read = {
                beforeRead()
                if (failRead) throw IOException("synthetic failure")
                restoredBackend(saved, marker)
            },
            writePreference = {
                beforeSave()
                if (failPreference) throw IOException("synthetic failure")
                saved = it?.name
                writes += "choice:$saved"
            },
            writeGuard = {
                if (it == failGuard) throw IOException("synthetic failure")
                marker = it.takeUnless { value -> value == GpuGuard.CLEAR }?.name
                writes += "guard:$marker"
            },
        )
    }

    private suspend fun BackendPreferences.load(
        diagnostic: TextBackend? = null,
        bytes: Long = 1000,
        init: (LoadAttempt) -> TextBackend = { it.backend },
    ) = start(bytes, ample, diagnostic, init)

    @Test fun coldShareAndMainUseSamePolicyWithoutLosingOtherResumedActivities() = runTest {
        val owners = com.example.myassistant.PreviewForeground()
        val main = Any()
        val share = Any()
        val backend = Storage("GPU").restart()
        suspend fun chosen() = backend.start(1000, ample, null, { it.backend }, foreground = owners.resumed).engine
        assertEquals(TextBackend.CPU, chosen())
        owners.update(share, true)
        assertEquals(TextBackend.GPU, chosen())
        owners.update(main, true)
        owners.update(share, false)
        owners.update(share, false)
        assertEquals(TextBackend.GPU, chosen())
        owners.update(main, false)
        assertEquals(TextBackend.CPU, chosen())
    }

    @Test fun background_cpu_does_not_change_preference_or_mark_gpu_as_failed() = runTest {
        for (backend in listOf(TextBackend.AUTO, TextBackend.GPU)) {
            val storage = Storage(backend.name)
            val session = storage.restart()
            val loaded = session.start(1000, ample, null, { it.backend }, foreground = false)
            assertEquals(TextBackend.CPU, loaded.engine)
            assertEquals(backend, loaded.requested)
            assertTrue(loaded.gpuSuppressed)
            assertTrue(storage.writes.isEmpty())
            assertEquals(TextBackend.GPU, session.load().engine)
        }
    }

    @Test fun oldFreshAndUnknownPreferencesDefaultToCpuWithoutWriting() = runTest {
        for (old in listOf(null, "", "UNKNOWN", "gpu")) {
            val storage = Storage(old)
            val session = storage.restart()
            assertEquals(TextBackend.CPU, session.load().engine)
            assertFalse(session.state.value.remember)
            assertTrue(storage.writes.isEmpty())
        }
    }

    @Test fun allChoicesAreSessionOnlyUntilOptInAndOptOutClearsSavedChoice() = runTest {
        for (choice in TextBackend.entries) {
            val storage = Storage()
            val session = storage.restart()
            session.choose(choice)
            assertNull(storage.saved)
            assertEquals(TextBackend.CPU, storage.restart().load().requested)
            session.remember(true)
            val next = storage.restart()
            assertEquals(choice, next.load().requested)
            assertTrue(next.state.value.remember)
            next.remember(false)
            assertEquals(choice, next.state.value.preferred)
            assertNull(storage.saved)
            assertEquals(TextBackend.CPU, storage.restart().load().requested)
        }
    }

    @Test fun restorationAndAnInFlightSaveBothCompleteBeforeNativeStartup() = runTest {
        val storage = Storage("GPU")
        val restore = CompletableDeferred<Unit>()
        storage.beforeRead = { restore.await() }
        val session = storage.restart()
        val first = async(start = CoroutineStart.UNDISPATCHED) { session.load() }
        assertFalse(first.isCompleted)
        assertTrue(storage.writes.isEmpty())
        restore.complete(Unit)
        assertEquals(TextBackend.GPU, first.await().engine)
        val save = CompletableDeferred<Unit>()
        storage.beforeSave = { save.await() }
        val change = async(start = CoroutineStart.UNDISPATCHED) { session.choose(TextBackend.CPU) }
        val second = async(start = CoroutineStart.UNDISPATCHED) { session.load() }
        assertFalse(second.isCompleted)
        save.complete(Unit)
        change.await()
        assertEquals(TextBackend.CPU, second.await().engine)
        assertEquals("CPU", storage.saved)
    }

    @Test fun gpuFailureLatchesCpuAcrossRestartsWithoutChangingRememberedChoice() = runTest {
        for (selected in listOf("AUTO", "GPU")) {
            val storage = Storage(selected)
            val first = storage.restart()
            val result = first.load {
                if (it.backend == TextBackend.GPU) {
                    assertEquals("PENDING", storage.marker)
                    throw UnsatisfiedLinkError()
                }
                it.backend
            }
            assertEquals(TextBackend.CPU, result.engine)
            assertEquals(selected, storage.saved)
            assertEquals("FAILED", storage.marker)
            assertTrue(first.load().gpuSuppressed)
            val next = storage.restart()
            assertTrue(next.load().gpuSuppressed)
            next.restore()
            next.remember(false)
            next.remember(true)
            assertTrue(next.load().gpuSuppressed)
            next.choose(TextBackend.CPU)
            assertEquals(TextBackend.CPU, next.load().engine)
            next.choose(TextBackend.valueOf(selected))
            assertTrue(next.load().gpuSuppressed)
            next.retryGpu()
            assertEquals(TextBackend.GPU, next.load().engine)
            assertNull(storage.marker)
            assertEquals(selected, storage.saved)
        }
    }

    @Test fun cancelledGpuSetupNeverFallsThroughAndLeavesAnInterruptedMarker() = runTest {
        val storage = Storage("GPU")
        val session = storage.restart()
        val attempts = mutableListOf<TextBackend>()
        val failure = runCatching {
            session.load {
                attempts += it.backend
                throw CancellationException()
            }
        }.exceptionOrNull()
        assertTrue(failure is CancellationException)
        assertEquals(listOf(TextBackend.GPU), attempts)
        assertEquals("PENDING", storage.marker)
        assertFalse(session.state.value.working)
        assertTrue(storage.restart().load().gpuSuppressed)
    }

    @Test fun nativeMemoryExhaustionDoesNotRetryInPlaceOrLoseTheProtectiveMarker() = runTest {
        val storage = Storage("GPU")
        val session = storage.restart()
        val attempts = mutableListOf<TextBackend>()
        val failure = runCatching {
            session.load {
                attempts += it.backend
                throw OutOfMemoryError()
            }
        }.exceptionOrNull()
        assertTrue(failure is OutOfMemoryError)
        assertEquals(listOf(TextBackend.GPU), attempts)
        assertEquals("PENDING", storage.marker)
        assertTrue(session.load().gpuSuppressed)
        assertTrue(storage.restart().load().gpuSuppressed)
        assertEquals("GPU", storage.saved)
    }

    @Test fun staleGuardDoesNotOverrideCpuOrClearAfterASettingsRead() = runTest {
        for (marker in listOf("PENDING", "FAILED", "unknown")) {
            val storage = Storage("CPU", marker)
            val session = storage.restart()
            session.restore()
            val result = session.load()
            assertEquals(TextBackend.CPU, result.engine)
            assertFalse(result.gpuSuppressed)
            assertTrue(storage.writes.isEmpty())
            assertEquals(marker, storage.marker)
        }
    }

    @Test fun unreadableStoreOrFailedSafetyWriteDoesNotEnterGpu() = runTest {
        val storage = Storage("GPU")
        storage.failRead = true
        val unreadable = storage.restart()
        assertEquals(TextBackend.CPU, unreadable.load().engine)
        assertEquals(GpuGuard.UNAVAILABLE, unreadable.state.value.guard)
        assertTrue(storage.writes.isEmpty())
        storage.failRead = false
        storage.failGuard = GpuGuard.PENDING
        val failed = storage.restart()
        assertTrue(failed.load().gpuSuppressed)
        assertEquals("GPU", storage.saved)
        assertTrue(failed.state.value.error != null)
        assertTrue(storage.writes.isEmpty())
    }

    @Test fun failedCompletionWriteKeepsLiveGpuButSuppressesNextLoad() = runTest {
        val storage = Storage("GPU")
        storage.failGuard = GpuGuard.CLEAR
        val session = storage.restart()
        assertEquals(TextBackend.GPU, session.load().engine)
        assertEquals("PENDING", storage.marker)
        assertTrue(session.load().gpuSuppressed)
        val next = storage.restart()
        next.retryGpu()
        assertTrue(next.load().gpuSuppressed)
        storage.failGuard = null
        next.retryGpu()
        assertEquals(TextBackend.GPU, next.load().engine)
        assertNull(storage.marker)
    }

    @Test fun failedFailureWriteStillLeavesDurablePreflightMarker() = runTest {
        val storage = Storage("GPU")
        storage.failGuard = GpuGuard.FAILED
        val result = storage.restart().load {
            if (it.backend == TextBackend.GPU) error("synthetic initialization failure")
            it.backend
        }
        assertEquals(TextBackend.CPU, result.engine)
        assertEquals("PENDING", storage.marker)
        assertTrue(storage.restart().load().gpuSuppressed)
    }

    @Test fun failedPreferenceSaveDoesNotClaimSuccessOrResetGuard() = runTest {
        val storage = Storage("AUTO", "FAILED")
        storage.failPreference = true
        val session = storage.restart()
        session.choose(TextBackend.CPU)
        assertEquals(TextBackend.AUTO, session.state.value.preferred)
        session.remember(false)
        assertTrue(session.state.value.remember)
        assertTrue(session.state.value.error != null)
        assertEquals("AUTO", storage.saved)
        assertEquals("FAILED", storage.marker)
    }

    @Test fun budgetFallbackAndModelReplacementPreserveIntentWithoutMarkingGpuAsBroken() = runTest {
        val storage = Storage("AUTO")
        val session = storage.restart()
        assertEquals(TextBackend.CPU, session.load(bytes = 5000).engine)
        assertTrue(storage.writes.isEmpty())
        assertEquals(TextBackend.GPU, session.load(bytes = 1000).engine)
        assertEquals(listOf("guard:PENDING", "guard:null"), storage.writes)
        assertEquals("AUTO", storage.saved)
    }

    @Test fun diagnosticSelectionNeverWritesPreferencesOrBypassesExistingGuard() = runTest {
        val storage = Storage("CPU")
        val session = storage.restart()
        assertEquals(TextBackend.GPU, session.load(TextBackend.GPU).engine)
        assertEquals(TextBackend.CPU, session.state.value.preferred)
        storage.marker = "FAILED"
        assertTrue(storage.restart().load(TextBackend.GPU).gpuSuppressed)
        assertTrue(storage.writes.isEmpty())
    }
}
