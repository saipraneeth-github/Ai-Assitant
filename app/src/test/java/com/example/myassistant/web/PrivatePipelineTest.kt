package com.example.myassistant.web

import com.example.myassistant.core.FakeLlmEngine
import com.example.myassistant.core.FakeTts
import com.example.myassistant.core.LlmEngine
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivatePipelineTest {
    @Test fun plaintext_has_local_provenance_even_when_model_falls_back() = runTest {
        val events = mutableListOf<String>()
        val summary = pipeline(events = events).summarizeText(article.text, onStreamTts = false)
        assertEquals(com.example.myassistant.core.AnswerOrigin.GEMMA, summary.origin)
        assertTrue(summary.sources.isEmpty())
        val local = pipeline(events = events, llm = ThrowingLlm()).summarizeText(article.text, onStreamTts = false)
        assertEquals(com.example.myassistant.core.AnswerOrigin.LOCAL, local.origin)
        assertTrue(local.sources.isEmpty())
        assertEquals(listOf("preload", "preload"), events)
        assertEquals(com.example.myassistant.core.AnswerOrigin.WEB, pipeline().summarizeUrl(article.url).origin)
    }

    private val article = Article(
        "https://example.org/story",
        "Story",
        "The transit authority opened a new railway station on Monday. It connects two suburbs and expands service.",
    )

    @Test fun preload_runs_before_fetch_and_slow_fetch_speaks_working_on_it() = runTest {
        val events = mutableListOf<String>()
        val tts = FakeTts()
        val pipeline = pipeline(
            tts = tts,
            events = events,
            fetchDelayMs = 4_000,
            llm = FakeLlmEngine(listOf("SUMMARY: A new railway station opened. \nKEY POINTS:\n- It connects two suburbs.")),
        )
        val job = async { pipeline.summarizeUrl("https://example.org/story") }
        advanceTimeBy(3_100)
        assertTrue(tts.spoken.contains("Working on it."))
        advanceUntilIdle()
        val result = job.await()
        assertEquals(listOf("preload", "fetch"), events.take(2))
        assertTrue(result.display.contains("railway station"))
        assertEquals("", result.spoken)
    }

    @Test fun fast_first_token_cancels_the_watchdog() = runTest {
        val events = mutableListOf<String>()
        val tts = FakeTts()
        val pipeline = pipeline(
            tts = tts,
            events = events,
            fetchDelayMs = 100,
            llm = FakeLlmEngine(listOf("SUMMARY: A new railway station opened. \nKEY POINTS:\n- It connects two suburbs.")),
        )
        val result = pipeline.summarizeUrl("https://example.org/story")
        advanceUntilIdle()
        assertFalse(tts.spoken.contains("Working on it."))
        assertEquals(listOf("preload", "fetch"), events.take(2))
        assertTrue(result.display.contains("railway station"))
    }

    @Test fun empty_summary_retries_once_then_succeeds() = runTest {
        val llm = ScriptedLlm(listOf("KEY POINTS:\n- only", "SUMMARY: Valid summary sentence here.\nKEY POINTS:\n- point"))
        val pipeline = pipeline(llm = llm)
        val result = pipeline.summarizeUrl("https://example.org/story")
        assertEquals(2, llm.calls)
        assertEquals("Valid summary sentence here.", result.display)
    }

    @Test fun empty_summary_after_retry_falls_back_to_top_textrank_sentences() = runTest {
        val tts = FakeTts()
        val llm = ScriptedLlm(listOf("KEY POINTS:\n- a", "KEY POINTS:\n- b"))
        val pipeline = pipeline(tts = tts, llm = llm)
        val result = pipeline.summarizeUrl("https://example.org/story")
        assertEquals(2, llm.calls)
        assertTrue(result.display.contains("railway station"))
        assertTrue(result.display.contains("connects two suburbs"))
        assertTrue(tts.spoken.any { it.contains("railway station") })
        assertEquals("", result.spoken)
    }

    @Test fun answer_synthesizes_private_hits_without_a_second_search() = runTest {
        val events = mutableListOf<String>()
        val pipeline = pipeline(
            events = events,
            searchHits = listOf(WebHit("Story", "https://example.org/story", "Snippet")),
        )
        val result = pipeline.answer("railway station")
        assertEquals(listOf("preload", "search", "fetch"), events)
        assertEquals("https://example.org/story", result.sources.single().url)
        assertTrue(result.display.contains("railway station"))
    }

    @Test fun missing_model_returns_snippet_cards_without_fetching() = runTest {
        val pipeline = pipeline(
            installed = false,
            fetch = { error("must not fetch when the model is missing") },
            searchHits = listOf(WebHit("Story", "https://example.org/story", "Snippet")),
        )
        val result = pipeline.answer("railway station")
        assertTrue(result.spoken.contains("Story"))
        assertTrue(result.spoken.contains("Snippet"))
        assertEquals("https://example.org/story", result.sources.single().url)
    }

    @Test fun summarizeUrl_without_model_asks_to_install_and_never_fetches() = runTest {
        val pipeline = pipeline(installed = false, fetch = { error("must not fetch") })
        val result = pipeline.summarizeUrl("https://example.org/story")
        assertTrue(result.spoken.contains("isn't installed"))
    }

    @Test fun engine_failure_falls_back_to_textrank_after_one_retry() = runTest {
        val tts = FakeTts()
        val llm = ThrowingLlm()
        val pipeline = pipeline(tts = tts, llm = llm)
        val result = pipeline.summarizeUrl("https://example.org/story")
        assertEquals(2, llm.calls)
        assertTrue(result.display.contains("railway station"))
        assertTrue(tts.spoken.any { it.contains("railway station") })
    }

    @Test fun answer_with_onStreamTts_false_returns_spoken_text_and_includes_query_in_prompt() = runTest {
        val tts = FakeTts()
        var capturedPrompt = ""
        val llm = object : LlmEngine {
            override val isLoaded = true
            override suspend fun load() = Unit
            override fun unload() = Unit
            override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flow {
                capturedPrompt = prompt
                emit("SUMMARY: 24K gold is 98,500 INR per 10g today.\nKEY POINTS:\n- 24K: 98,500 INR per 10g")
            }
        }
        val hits = listOf(
            WebHit("Gold Rate Today", "https://example.org/gold", "Today 24K gold rate is ₹98,500 per 10 grams."),
        )
        val pipeline = pipeline(tts = tts, llm = llm, searchHits = hits)
        val result = pipeline.answer("today gold price", hits, onStreamTts = false)
        assertTrue(tts.spoken.isEmpty())
        assertTrue(result.spoken.contains("98,500"))
        assertTrue(capturedPrompt.contains("User question: today gold price"))
        assertTrue(capturedPrompt.contains("98,500"))
    }

    @Test fun one_inaccessible_source_keeps_the_other_source_and_does_not_repeat_search() = runTest {
        val events = mutableListOf<String>()
        val hits = listOf(
            WebHit("A", "https://example.org/failed", ""),
            WebHit("B", article.url, ""),
        )
        val pipeline = pipeline(events = events, fetch = { url ->
            events += url
            if (url != article.url) throw IOException("synthetic failure")
            delay(5)
            article
        })
        val response = pipeline.answer("railway station", hits, onStreamTts = false)
        assertTrue(response.display.contains("railway station"))
        assertEquals(listOf("preload", hits[0].url, hits[1].url), events)
    }

    @Test fun unreadable_shared_url_offers_recovery_without_exposing_exception_details() = runTest {
        val pipeline = pipeline(fetch = { throw SecurityException("PRIVATE-TEST-MARKER") })
        val response = pipeline.summarizeUrl(article.url)
        assertTrue(response.spoken.contains("HTTPS"))
        assertFalse(response.spoken.contains("PRIVATE-TEST-MARKER"))
    }

    @Test fun cancellation_during_fetch_cleans_up_and_does_not_speak_or_generate() = runTest {
        val tts = FakeTts()
        val llm = ScriptedLlm(listOf("SUMMARY: Must not run."))
        var released = false
        val pipeline = pipeline(llm = llm, tts = tts, fetch = {
            try { delay(6_000); article } finally { released = true }
        })
        val task = async { pipeline.summarizeUrl(article.url) }
        advanceTimeBy(100)
        task.cancelAndJoin()
        advanceUntilIdle()
        assertTrue(released)
        assertEquals(0, llm.calls)
        assertTrue(tts.spoken.isEmpty())
    }

    @Test fun explicit_cancellation_is_not_an_unreadable_page() = runTest {
        val pipeline = pipeline(fetch = { throw CancellationException("stop") })
        assertTrue(runCatching { pipeline.summarizeUrl(article.url) }.exceptionOrNull() is CancellationException)
    }

    private fun pipeline(
        tts: FakeTts = FakeTts(),
        events: MutableList<String> = mutableListOf(),
        fetchDelayMs: Long = 0,
        llm: LlmEngine = FakeLlmEngine(listOf("SUMMARY: A new railway station opened.\nKEY POINTS:\n- point")),
        installed: Boolean = true,
        searchHits: List<WebHit> = emptyList(),
        fetch: suspend (String) -> Article? = {
            events += "fetch"
            if (fetchDelayMs > 0) delay(fetchDelayMs)
            article
        },
    ): PrivatePipeline = PrivatePipeline(
        llm = llm,
        preload = { events += "preload" },
        tts = tts,
        isModelInstalled = { installed },
        fetchArticle = fetch,
        search = { events += "search"; searchHits },
        parseUrl = { it.takeIf { url -> url.startsWith("https://") } },
    )

    private class ScriptedLlm(private val outputs: List<String>) : LlmEngine {
        var calls = 0
        override val isLoaded: Boolean = true
        override suspend fun load() = Unit
        override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flow {
            val output = outputs.getOrElse(calls) { "" }
            calls++
            emit(output)
        }
        override fun unload() = Unit
    }

    private class ThrowingLlm : LlmEngine {
        var calls = 0
        override val isLoaded: Boolean = false
        override suspend fun load() = Unit
        override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flow {
            calls++
            throw IllegalStateException("model file missing")
        }
        override fun unload() = Unit
    }
}
