package com.example.myassistant.llm

import org.junit.Assert.*
import org.junit.Test

class NativeReleaseGateTest {
    @Test fun failed_close_blocks_new_allocation_and_double_close() {
        val gate = NativeReleaseGate()
        assertTrue(gate.release {})
        gate.requireAvailable()
        assertFalse(gate.release { error("native failure") })
        assertFalse(gate.release { fail("double close") })
        assertTrue(runCatching { gate.requireAvailable() }.isFailure)
    }
}
