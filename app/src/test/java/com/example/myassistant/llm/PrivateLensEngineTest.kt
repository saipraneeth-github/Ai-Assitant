package com.example.myassistant.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateLensEngineTest {

    @Test
    fun `scaleDimensions preserves aspect ratio within maxEdge`() {
        assertEquals(768 to 576, PrivateLensEngine.scaleDimensions(1600, 1200, 768))
        assertEquals(400 to 300, PrivateLensEngine.scaleDimensions(400, 300, 768))
        assertEquals(384 to 768, PrivateLensEngine.scaleDimensions(1000, 2000, 768))
    }

    @Test
    fun `computeInSampleSize picks power of two downsampling`() {
        assertEquals(1, PrivateLensEngine.computeInSampleSize(800, 600, 768))
        assertEquals(2, PrivateLensEngine.computeInSampleSize(2400, 1800, 768))
        assertEquals(4, PrivateLensEngine.computeInSampleSize(4000, 3200, 768))
    }

    @Test
    fun `classifyLensFailure maps GateL vision unsupported cleanly`() {
        val unsupported = PrivateLensEngine.classifyLensFailure("Vision modality not supported by this model")
        assertTrue(unsupported is LensResult.VisionUnsupported)

        val other = PrivateLensEngine.classifyLensFailure("Unexpected I/O failure")
        assertTrue(other is LensResult.Error)
    }

    @Test
    fun `buildVisionPrompt adds strict OCR and translation rules for Telugu translation prompts`() {
        val translated = PrivateLensEngine.buildVisionPrompt(PrivateLensEngine.TRANSLATE_TO_TELUGU_PROMPT)
        assertTrue(translated.contains("Strict OCR & Translation Rules"))
        assertTrue(translated.contains("[unclear]"))

        val plain = PrivateLensEngine.buildVisionPrompt("What color is the building?")
        assertEquals("What color is the building?", plain)
    }

    @Test
    fun `buildDocumentPrompt embeds document title and question`() {
        val prompt = PrivateLensEngine.buildDocumentPrompt("Receipt.pdf", "Total: 450 INR", "What is the total?")
        assertTrue(prompt.contains("Receipt.pdf"))
        assertTrue(prompt.contains("Total: 450 INR"))
        assertTrue(prompt.contains("What is the total?"))
    }
}
