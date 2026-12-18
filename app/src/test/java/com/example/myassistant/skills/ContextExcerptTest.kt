package com.example.myassistant.skills

import org.junit.Assert.*
import org.junit.Test

class ContextExcerptTest {
    @Test fun keepsDecisionAndDateInOriginalOrder() {
        val text = "Background. ".repeat(20) + "Maya Rao approved launch. Deadline 12 May." + " Notes.".repeat(30)
        val result = ContextExcerpt.compact(text, setOf("launch"), 60)
        assertTrue(result.length <= 60)
        assertTrue(result.contains("Maya Rao approved launch."))
        assertTrue(result.contains("12 May"))
        assertTrue(result.indexOf("Maya") < result.indexOf("12 May"))
    }
}
