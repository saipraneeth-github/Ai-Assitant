package com.example.myassistant.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GateLTest {
    @Test fun accepted_is_the_only_outcome_that_enables_vision() {
        assertTrue(GateL.interpret(GateLOutcome.ACCEPTED).proceedWithVision)
        GateLOutcome.entries.filter { it != GateLOutcome.ACCEPTED }.forEach {
            assertFalse("vision must stay disabled for $it", GateL.interpret(it).proceedWithVision)
        }
    }

    @Test fun every_outcome_has_a_headline_and_detail() {
        GateLOutcome.entries.forEach { outcome ->
            val verdict = GateL.interpret(outcome)
            assertEquals(outcome, verdict.outcome)
            assertTrue(verdict.headline.isNotBlank())
            assertTrue(verdict.detail.isNotBlank())
        }
    }

    @Test fun unsupported_explains_a_vision_capable_bundle_is_needed() {
        val verdict = GateL.interpret(GateLOutcome.REJECTED_UNSUPPORTED)
        assertTrue(verdict.detail.contains("vision-capable"))
        assertFalse(verdict.proceedWithVision)
    }

    @Test fun no_model_points_at_install() {
        assertTrue(GateL.interpret(GateLOutcome.NO_MODEL).detail.contains("adb push"))
    }
}
