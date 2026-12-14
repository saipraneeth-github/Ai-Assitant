package com.example.myassistant.llm

import com.example.myassistant.core.LlmException
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelPerformanceTest {
    private val ample = LoadBudget(available = 3000, threshold = 500, low = false)
    private val small = LoadBudget(available = 1200, threshold = 500, low = false)
    private val cpu = LoadAttempt(TextBackend.CPU, 8192)
    private val compact = LoadAttempt(TextBackend.CPU, 4096)
    private val gpu = LoadAttempt(TextBackend.GPU, 4096)

    @Test fun cpuIsDefaultAndAutoRequiresKnownHeadroom() {
        assertEquals(TextBackend.CPU, TextPerformance().requested)
        assertEquals(listOf(cpu, compact), textLoadPlan(TextBackend.CPU, 1800, ample))
        assertEquals(listOf(cpu, compact), textLoadPlan(TextBackend.AUTO, 1800, null))
        assertEquals(listOf(gpu, cpu, compact), textLoadPlan(TextBackend.AUTO, 1800, ample))
        assertEquals(listOf(gpu, cpu, compact), textLoadPlan(TextBackend.GPU, 1800, ample))
    }

    @Test fun limitedMemoryNeverStartsGpuOrExtendedContext() {
        for (mode in TextBackend.entries) {
            assertEquals(listOf(compact), textLoadPlan(mode, 1800, small))
            for (low in listOf(ample.copy(low = true), small.copy(available = 500))) {
                assertTrue(runCatching { textLoadPlan(mode, 1800, low) }.exceptionOrNull() is LlmException)
            }
        }
    }

    @Test fun driverFailureAndExtendedContextFailureFallBackBeforeStartingOneResponse() {
        val seen = mutableListOf<LoadAttempt>()
        val result = initializeTextBackend(textLoadPlan(TextBackend.GPU, 1800, ample)) {
            seen += it
            when (it) {
                gpu -> throw UnsatisfiedLinkError()
                cpu -> error("context unavailable")
                else -> "ready"
            }
        }
        assertEquals(listOf(gpu, cpu, compact), seen)
        assertEquals(compact to "ready", result)
    }

    @Test fun successfulGpuInitializationNeverLoadsCpu() {
        val seen = mutableListOf<LoadAttempt>()
        val result = initializeTextBackend(textLoadPlan(TextBackend.AUTO, 1800, ample)) {
            seen += it
            "ready"
        }
        assertEquals(gpu to "ready", result)
        assertEquals(listOf(gpu), seen)
    }

    @Test fun cancellationAndOutOfMemoryNeverTriggerAnotherAttempt() {
        for (failure in listOf(CancellationException(), OutOfMemoryError())) {
            var attempts = 0
            val error = runCatching {
                initializeTextBackend<Unit>(listOf(gpu, cpu)) {
                    attempts++
                    throw failure
                }
            }.exceptionOrNull()
            assertSame(failure, error)
            assertEquals(1, attempts)
        }
    }
}
