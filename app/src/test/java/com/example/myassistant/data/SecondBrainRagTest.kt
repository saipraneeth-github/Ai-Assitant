package com.example.myassistant.data

import com.example.myassistant.nlu.SemanticEmbeddingEngine
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SecondBrainRagTest {

    @Test
    fun `indexes lists places and chunked documents alongside notes and memories`() = runBlocking {
        val tmpDir = Files.createTempDirectory("second_brain_test").toFile()
        try {
            val docStore = PersonalDocumentStore(tmpDir, testLocalFileCipher)
            val saved = docStore.add(
                title = "Lease Agreement.pdf",
                sourceType = "pdf",
                text = "Monthly rent is 24000 INR due on the 5th of each month. Security deposit is 50000 INR.",
                pageCount = 2,
            )
            assertTrue(saved != null)

            val index = PersonalKnowledgeIndex(
                loadNotes = { listOf(NoteEntity(1, "Car parked at Mall Basement B2 pillar 14", 1_000L)) },
                loadLists = { listOf(ListItemEntity(1, "Shopping", "Oat milk", done = false)) },
                loadPlaces = { mapOf("home" to "42 Beach Road, Visakhapatnam") },
                loadDocuments = { docStore.all() },
            )

            val rentHits = index.search("monthly rent deposit")
            assertTrue(rentHits.any { it.source == "Document" && it.text.contains("24000") })

            val listHits = index.search("oat milk shopping")
            assertTrue(listHits.any { it.source == "List" && it.text.contains("Oat milk") })

            val placeHits = index.search("home address beach road")
            assertTrue(placeHits.any { it.source == "Place" && it.text.contains("Visakhapatnam") })

            val stats = index.stats()
            assertEquals(1, stats.notes)
            assertEquals(1, stats.lists)
            assertEquals(1, stats.places)
            assertEquals(1, stats.documents)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun `hybrid neural embedding retrieves semantic match with zero lexical overlap`() = runBlocking {
        val fakeEngine = object : SemanticEmbeddingEngine {
            override val isAvailable: Boolean = true
            override val name: String = "FakeTestEncoder"
            override fun embed(text: String): FloatArray {
                val lower = text.lowercase()
                return when {
                    "cardiologist" in lower || "heart checkup" in lower -> floatArrayOf(1f, 0f, 0f)
                    "grocery" in lower || "banana" in lower -> floatArrayOf(0f, 1f, 0f)
                    else -> floatArrayOf(0f, 0f, 1f)
                }
            }
        }

        val index = PersonalKnowledgeIndex(
            loadNotes = {
                listOf(
                    NoteEntity(1, "Cardiologist visit scheduled for Friday 4 PM", 1_000L),
                    NoteEntity(2, "Buy bananas from grocery store", 1_000L),
                )
            },
            embeddingEngine = fakeEngine,
        )

        val hits = index.search("heart checkup")
        assertTrue("Expected neural semantic match for 'heart checkup'", hits.isNotEmpty())
        assertTrue(hits.first().text.contains("Cardiologist"))
        assertTrue(index.stats().neuralEnabled)
    }

    @Test
    fun `concept synonym expansion matches related terms even without ONNX`() = runBlocking {
        val index = PersonalKnowledgeIndex(
            loadNotes = { listOf(NoteEntity(1, "Vehicle parked at pillar 9 basement", 1_000L)) },
            embeddingEngine = null,
        )
        val hits = index.search("where is my car")
        assertTrue("Expected synonym expansion car -> vehicle/parked", hits.isNotEmpty())
        assertTrue(hits.first().text.contains("pillar 9"))
    }

    @Test
    fun `chunkText splits long documents cleanly with overlap`() {
        val longText = (1..30).joinToString(" ") { "Sentence number $it contains important financial details." }
        val chunks = PersonalDocumentStore.chunkText(longText, maxChunkChars = 220, overlapChars = 40)
        assertTrue(chunks.size >= 4)
        assertTrue(chunks.all { it.length <= 220 })
    }
}
