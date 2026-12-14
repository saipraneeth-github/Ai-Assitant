package com.example.myassistant.ui

import com.example.myassistant.llm.TextBackend
import com.example.myassistant.llm.TextPerformance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PerformanceDashboardTest {
    private val cpu = TextPerformance(active = TextBackend.CPU)

    @Test fun unloadedDoesNotReportPreviousSpeedOrFallback() {
        val stale = TextPerformance(decodeTokensPerSecond = 12.3, note = "Old load")
        assertEquals("Not loaded", decodeLabel(stale))
        assertEquals("Not loaded", decodeLabel(null))
        assertNull(backendNotice(stale))
    }

    @Test fun missingInvalidOrZeroRatesNeverMasqueradeAsTokenCounts() {
        listOf(null, 0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY).forEach {
            assertEquals("Not measured", decodeLabel(cpu.copy(decodeTokensPerSecond = it)))
        }
    }

    @Test fun onlyMeasuredNativeThroughputGetsTokenUnits() {
        assertEquals("28.4 tokens/s", decodeLabel(cpu.copy(decodeTokensPerSecond = 28.36)))
        assertEquals("<0.1 tokens/s", decodeLabel(cpu.copy(decodeTokensPerSecond = 0.01)))
    }

    @Test fun explicitGpuFallbackKeepsReportedCauseAndDoesNotGuess() {
        val gpu = cpu.copy(requested = TextBackend.GPU)
        assertEquals("GPU fallback: Reason unavailable.", backendNotice(gpu))
        assertEquals(
            "GPU fallback: GPU startup paused. Using CPU.",
            backendNotice(gpu.copy(note = "GPU startup paused. Using CPU.")),
        )
    }

    @Test fun automaticSelectionAndMemoryConstrainedCpuAreNotDriverFailures() {
        val note = "Limited memory. Using compact CPU context."
        assertEquals("Auto chose CPU: $note", backendNotice(cpu.copy(requested = TextBackend.AUTO, note = note)))
        assertEquals(note, backendNotice(cpu.copy(note = note)))
        assertNull(backendNotice(cpu))
        assertNull(backendNotice(TextPerformance(requested = TextBackend.GPU, active = TextBackend.GPU)))
    }
}
