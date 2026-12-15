package com.example.myassistant.llm

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateLensEngineTest {
    @Test fun document_coverage_is_visible_when_text_is_missing_from_prompt() {
        val full = "x".repeat(3599) + "!"
        assertEquals("answer", PrivateLensEngine.documentAnswer("answer", full))
        val longer = full + " late marker"
        val prompt = PrivateLensEngine.buildDocumentPrompt("sample.txt", longer, "Find marker")
        assertTrue(prompt.contains(full))
        assertFalse(prompt.contains("late marker"))
        assertTrue(PrivateLensEngine.documentAnswer("answer", longer).startsWith("Partial answer: only the first 3600"))
    }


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

    @Test
    fun `scanned PDF analyzes both fixture pages independently`() = runBlocking {
        val seen = mutableListOf<Int>()
        val result = PrivateLensEngine.scanPdfPages("Scanned.pdf", pageCount = 2, pageLimit = 4) { index ->
            seen += index
            val answer = listOf("ALPHA ORCHID 2718", "BRAVO QUARTZ 6049")[index]
            page(answer)
        } as LensResult.Ok
        assertEquals(listOf(0, 1), seen)
        assertEquals(2, result.pageCount)
        assertTrue(result.answer.contains("Analyzed all 2 pages"))
        assertTrue(result.answer.contains("Page 1\nALPHA ORCHID 2718"))
        assertTrue(result.answer.contains("Page 2\nBRAVO QUARTZ 6049"))
        assertTrue(result.extractedContext.contains("BRAVO QUARTZ 6049"))
    }

    @Test
    fun `scanned PDF reports missing pages and bounds resource use`() = runBlocking {
        val seen = mutableListOf<Int>()
        val result = PrivateLensEngine.scanPdfPages("Long.pdf", pageCount = 7, pageLimit = 3) { index ->
            seen += index
            if (index == 1) LensResult.Error("Unreadable") else page("text for page ${index + 1}")
        } as LensResult.Ok
        assertEquals(listOf(0, 1, 2), seen)
        assertEquals(7, result.pageCount)
        assertTrue(result.answer.contains("analyzed 2 of 7"))
        assertTrue(result.answer.contains("Could not analyze pages 2"))
        assertTrue(result.answer.contains("Not processed: 4-7"))
        assertTrue(result.extractedContext.contains("Partial result"))
    }

    @Test
    fun `scanned PDF retains completed pages when the scan budget is exhausted`() = runBlocking {
        val result = PrivateLensEngine.scanPdfPages("Scan.pdf", pageCount = 2, pageLimit = 4) { index ->
            if (index == 0) page("First page") else null
        } as LensResult.Ok
        assertTrue(result.answer.contains("First page"))
        assertTrue(result.answer.contains("Not processed: 2"))
    }

    @Test
    fun `single-page scans retain the original answer and unavailable models stop traversal`() = runBlocking {
        val single = PrivateLensEngine.scanPdfPages("Scan.pdf", pageCount = 1, pageLimit = 4) {
            page("One page")
        } as LensResult.Ok
        assertEquals("One page", single.answer)

        val seen = mutableListOf<Int>()
        val unavailable = LensResult.VisionUnsupported("Vision unavailable")
        val result = PrivateLensEngine.scanPdfPages("Scan.pdf", pageCount = 2, pageLimit = 4) { index ->
            seen += index
            unavailable
        }
        assertEquals(unavailable, result)
        assertEquals(listOf(0), seen)
    }

    @Test
    fun `installed model failures retain preview but never suggest installing again`() = runBlocking {
        val results = listOf(
            PrivateLensEngine.generateDocumentAnswer(modelInstalled = true) { error("synthetic failure") },
            PrivateLensEngine.generateDocumentAnswer(modelInstalled = true) { "  " },
            PrivateLensEngine.generateDocumentAnswer(modelInstalled = true, timeoutMs = 1) {
                // Wait for the timeout itself instead of racing two very short wall-clock timers.
                kotlinx.coroutines.awaitCancellation()
            },
        )
        assertEquals(
            listOf(
                PrivateLensEngine.DocumentFailure.GENERATION_FAILED,
                PrivateLensEngine.DocumentFailure.EMPTY,
                PrivateLensEngine.DocumentFailure.TIMEOUT,
            ),
            results.map { it.failure },
        )
        for (result in results) {
            val preview = PrivateLensEngine.buildFallbackDocumentPreview("Test.txt", "Document text", 0, result.failure)
            assertTrue(preview.contains("Preview: Document text"))
            assertTrue(preview.contains("installed model"))
            assertFalse(preview.contains("Install Gemma"))
        }
    }

    @Test
    fun `only missing models receive an install message and success returns generated answer`() = runBlocking {
        val missing = PrivateLensEngine.generateDocumentAnswer(modelInstalled = false) { error("Must not run") }
        assertEquals(PrivateLensEngine.DocumentFailure.MODEL_MISSING, missing.failure)
        assertTrue(PrivateLensEngine.buildFallbackDocumentPreview("Test.txt", "text", 0, missing.failure).contains("Install Gemma"))

        val generated = PrivateLensEngine.generateDocumentAnswer(modelInstalled = true) { "  answer  " }
        assertEquals("answer", generated.answer)
        assertEquals(null, generated.failure)
    }

    @Test
    fun `scanned PDF supports continuing at a later page and preserves numbering`() = runBlocking {
        val seen = mutableListOf<Int>()
        val result = PrivateLensEngine.scanPdfPages("Book.pdf", 8, 4, firstPage = 5, lastPage = 6) { index ->
            seen += index
            page("Read page ${index + 1}")
        } as LensResult.Ok
        assertEquals(listOf(4, 5), seen)
        assertTrue(result.answer.contains("Analyzed requested pages 5-6"))
        assertTrue(result.answer.contains("Page 5\nRead page 5"))
        assertTrue(result.answer.contains("Page 6\nRead page 6"))
    }

    @Test
    fun `page selection recognizes only a leading range and rejects unsafe values`() {
        val request = PrivateLensEngine.parseScanPageRequest("Pages 5-8: Translate to English")
        assertEquals(PrivateLensEngine.ScanPageRequest(5, 8, "Translate to English"), request)
        assertTrue(request?.isValid == true)
        assertTrue(PrivateLensEngine.parseScanPageRequest("Page 7:")?.isValid == true)
        assertTrue(PrivateLensEngine.parseScanPageRequest("Pages 8-7: Read this")?.isValid == false)
        assertTrue(PrivateLensEngine.parseScanPageRequest("Pages 1-90000000000: Read this")?.isValid == false)
        assertEquals(null, PrivateLensEngine.parseScanPageRequest("What do pages 5-8: cover?"))
    }

    private fun page(answer: String) = LensResult.Ok(answer, answer, LensMode.PDF_VISION, "Scan.pdf")
}
