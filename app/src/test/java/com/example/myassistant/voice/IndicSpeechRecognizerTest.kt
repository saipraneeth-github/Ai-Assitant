package com.example.myassistant.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class IndicSpeechRecognizerTest {
    @Test
    fun `CTC collapses adjacent duplicates and retains duplicates separated by blanks`() {
        val vocabulary = mapOf(0 to "<unk>", 1 to "▁ప", 2 to "ని", 3 to "<blk>")
        assertEquals("పని పని", decodeIndicTokens(intArrayOf(1, 1, 2, 3, 1, 2, 0), vocabulary, 3))
        assertEquals("ప ప", decodeIndicTokens(intArrayOf(1, 3, 1), vocabulary, 3))
        assertEquals("", decodeIndicTokens(intArrayOf(3, 3, 3), vocabulary, 3))
    }
}
