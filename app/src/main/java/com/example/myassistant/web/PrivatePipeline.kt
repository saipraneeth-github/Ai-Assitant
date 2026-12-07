package com.example.myassistant.web

import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.Source
import com.example.myassistant.core.SummaryStreamParser
import com.example.myassistant.core.TtsEngine
import com.example.myassistant.core.speakStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Local private summarization (T-055 / T-057). Fetches public pages, ranks sentences with TextRank,
 * and streams a Gemma summary through [speakStream]. Never calls GeminiGroundedSearch; the only
 * network inputs are the approved search provider and the fetched public article.
 */
internal class PrivatePipeline(
    private val llm: LlmEngine,
    private val preload: () -> Unit,
    private val tts: TtsEngine,
    private val isModelInstalled: () -> Boolean,
    private val fetchArticle: suspend (String) -> Article?,
    private val search: suspend (String) -> List<WebHit>,
    private val parseUrl: (String) -> String?,
    private val maxPromptTokens: Int = 800,
    private val watchdogMs: Long = 3_000L,
    private val fetchTimeoutMs: Long = 18_000L,
    private val maxOutputTokens: Int = 250,
) {
    suspend fun summarizeUrl(url: String, onStreamTts: Boolean = true): AssistantResponse {
        preload()
        if (!isModelInstalled()) return MODEL_MISSING
        val parsed = parseUrl(url) ?: return AssistantResponse("Paste a public HTTPS article link.")
        return withWatchdog(onStreamTts) { firstToken ->
            val article = withTimeoutOrNull(fetchTimeoutMs) { fetchArticle(parsed) }
                ?: return@withWatchdog AssistantResponse("I couldn't read that page. Try the final HTTPS link to a public article.")
            val sentences = SentenceSplitter.split(article.text.take(24_000)).take(80)
            val ranked = rankWithinBudget(sentences)
            if (ranked.isEmpty()) return@withWatchdog AssistantResponse("I couldn't find readable text on that page.")
            generateSummary(
                ranked = ranked,
                sources = listOf(Source(article.title.ifBlank { parsed }, article.url)),
                onStreamTts = onStreamTts,
                firstToken = firstToken,
                fallbackSentences = TextRank.topSentences(sentences, 2),
            )
        }
    }

    suspend fun summarizeText(text: String, onStreamTts: Boolean = true): AssistantResponse {
        preload()
        if (!isModelInstalled()) return MODEL_MISSING
        val cleaned = text.trim().take(24_000)
        if (cleaned.isEmpty()) return AssistantResponse("There's no text to summarize.")
        val sentences = SentenceSplitter.split(cleaned).take(80)
        val ranked = rankWithinBudget(sentences)
        if (ranked.isEmpty()) return AssistantResponse("There's no readable text to summarize.")
        return withWatchdog(onStreamTts) { firstToken ->
            generateSummary(
                ranked = ranked,
                sources = emptyList(),
                onStreamTts = onStreamTts,
                firstToken = firstToken,
                fallbackSentences = TextRank.topSentences(sentences, 2),
            )
        }
    }

    suspend fun answer(query: String): AssistantResponse {
        preload()
        return synthesizeHits(query, search(query))
    }

    /** Synthesizes already-approved search hits without sending the query to a second provider. */
    suspend fun answer(query: String, hits: List<WebHit>): AssistantResponse {
        preload()
        return synthesizeHits(query, hits)
    }

    private suspend fun synthesizeHits(query: String, hits: List<WebHit>): AssistantResponse {
        if (hits.isEmpty()) return AssistantResponse("I couldn't find readable sources for that query.")
        if (!isModelInstalled()) return snippetCards(hits)
        val candidates = hits.mapNotNull { parseUrl(it.url) }.distinct().take(3)
        if (candidates.isEmpty()) return snippetCards(hits)
        return withWatchdog(onStreamTts = true) { firstToken ->
            var ranked = emptyList<String>()
            var fallbackSentences = emptyList<String>()
            for (url in candidates) {
                val article = withTimeoutOrNull(fetchTimeoutMs) { fetchArticle(url) } ?: continue
                val sentences = SentenceSplitter.split(article.text.take(24_000)).take(80)
                val scored = rankWithinBudget(sentences)
                if (scored.isNotEmpty()) {
                    ranked = scored
                    fallbackSentences = TextRank.topSentences(sentences, 2)
                    break
                }
            }
            if (ranked.isEmpty()) return@withWatchdog snippetCards(hits)
            generateSummary(
                ranked = ranked,
                sources = hits.map { Source(it.title, it.url) },
                onStreamTts = true,
                firstToken = firstToken,
                fallbackSentences = fallbackSentences,
            )
        }
    }

    private suspend fun withWatchdog(
        onStreamTts: Boolean,
        block: suspend (CompletableDeferred<Unit>) -> AssistantResponse,
    ): AssistantResponse = coroutineScope {
        val firstToken = CompletableDeferred<Unit>()
        val speech = if (onStreamTts) tts else SilentTts
        val watchdog = launch {
            if (withTimeoutOrNull(watchdogMs) { firstToken.await() } == null) speech.speak("Working on it.")
        }
        try {
            block(firstToken)
        } catch (e: Throwable) {
            firstToken.complete(Unit)
            watchdog.cancel()
            throw e
        } finally {
            firstToken.complete(Unit)
            watchdog.cancel()
        }
    }

    private suspend fun generateSummary(
        ranked: List<String>,
        sources: List<Source>,
        onStreamTts: Boolean,
        firstToken: CompletableDeferred<Unit>,
        fallbackSentences: List<String>,
    ): AssistantResponse {
        val prompt = summaryPrompt(ranked)
        val speech = if (onStreamTts) tts else SilentTts
        suspend fun attempt(extra: String): SummaryStreamParser.Result? = try {
            val tokens = llm.generateStream(prompt + extra, maxOutputTokens).onEach {
                if (!firstToken.isCompleted) firstToken.complete(Unit)
            }
            speakStream(tokens, speech)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null // Engine failure (load error, inference error): fall through to retry/TextRank.
        }
        var result = attempt("")
        if (result == null || result.summary.isBlank()) {
            // The engine interface has no temperature knob; retry with a stricter format reminder.
            result = attempt("\nFormat retry. Start with SUMMARY: and include KEY POINTS:")
        }
        if (result == null || result.summary.isBlank()) {
            val fallback = fallbackSentences.take(2).joinToString(" ").ifBlank { ranked.take(2).joinToString(" ") }
            if (fallback.isNotBlank()) speech.speak(fallback)
            return AssistantResponse(
                spoken = "",
                display = fallback,
                keyPoints = fallbackSentences.take(2),
                sources = sources,
                origin = AnswerOrigin.WEB,
            )
        }
        return AssistantResponse(
            spoken = "",
            display = result.summary,
            keyPoints = result.keyPoints,
            sources = sources,
            origin = AnswerOrigin.WEB,
        )
    }

    private fun rankWithinBudget(sentences: List<String>): List<String> {
        if (sentences.isEmpty()) return emptyList()
        val scored = TextRank.score(sentences).sortedByDescending { it.score }
        val chosen = mutableListOf<TextRank.ScoredSentence>()
        var tokens = 0
        for (sentence in scored) {
            val cost = estimateTokens(sentence.text)
            if (chosen.isNotEmpty() && tokens + cost > maxPromptTokens) break
            chosen += sentence
            tokens += cost
            if (tokens >= maxPromptTokens) break
        }
        return chosen.sortedBy { it.index }.map { it.text }
    }

    private fun estimateTokens(text: String): Int = maxOf(1, (text.length + 3) / 4)

    private fun snippetCards(hits: List<WebHit>): AssistantResponse {
        val summary = "I found ${hits.size} sources for that search."
        return AssistantResponse(
            spoken = summary,
            display = summary,
            keyPoints = hits.map { "${it.title}\n${it.snippet}".trimEnd() },
            sources = hits.map { Source(it.title, it.url) },
            origin = AnswerOrigin.WEB,
        )
    }

    private fun summaryPrompt(ranked: List<String>): String = """
        You summarize web text for a voice assistant.
        Use ONLY the text between <text> and </text>. If the text lacks the answer, say so.
        Do not add facts. Keep it short.

        <text>
        ${ranked.joinToString("\n")}
        </text>

        Reply in EXACTLY this format:
        SUMMARY: <2 to 3 plain sentences, readable aloud>
        KEY POINTS:
        - <most important first>
        - <3 to 5 points, each under 20 words>
    """.trimIndent()

    private object SilentTts : TtsEngine {
        override suspend fun speak(text: String) = Unit
        override fun stop() = Unit
    }

    private companion object {
        val MODEL_MISSING = AssistantResponse(
            "The local model isn't installed yet. Add it in Settings → Local model, then try again.",
        )
    }
}
