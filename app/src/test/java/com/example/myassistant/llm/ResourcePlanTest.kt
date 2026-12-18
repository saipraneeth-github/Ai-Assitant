package com.example.myassistant.llm

import com.example.myassistant.core.LlmException
import org.junit.Assert.*
import org.junit.Test

class ResourcePlanTest {
    @Test fun measuresActualBackendAndRejectsEmptyOutput() = kotlinx.coroutines.test.runTest {
        val fallback = TextPerformance(requested = TextBackend.GPU, active = TextBackend.CPU)
        val engine = com.example.myassistant.core.FakeLlmEngine(listOf("answer"))
        assertEquals(TextBackend.CPU, benchmarkBackend("test", engine) { fallback }.performance.active)
        val empty = com.example.myassistant.core.FakeLlmEngine(emptyList())
        assertTrue(runCatching { benchmarkBackend("test", empty) { fallback } }.isFailure)
    }

    @Test fun thermalAndHardwareLimits() {
        val normal = LoadBudget(5000, 500, false)
        fun plan(b: LoadBudget) = textLoadPlan(TextBackend.AUTO, 2000, b)
        assertEquals(TextBackend.GPU, plan(normal).first().backend)
        val small = listOf(LoadAttempt(TextBackend.CPU, 4096))
        assertEquals(small, plan(normal.copy(thermalStatus = 2)))
        assertEquals(small, plan(normal.copy(lowRamDevice = true)))
        assertTrue(runCatching { plan(normal.copy(thermalStatus = 3)) }.exceptionOrNull() is LlmException)
    }
}
