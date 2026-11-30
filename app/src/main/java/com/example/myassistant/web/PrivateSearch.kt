package com.example.myassistant.web

/** One private web-search hit: a page to fetch, plus its snippet for ranking/fallback (T-057). */
data class WebHit(val title: String, val url: String, val snippet: String)

/**
 * Private-mode search backend (T-057): returns links + snippets, NOT a generated answer.
 * T-055's PrivatePipeline fetches the hits, extracts article text (ReadabilityExtractor),
 * ranks sentences (TextRank), and summarizes with the local LLM — nothing leaves the device
 * except the search query itself.
 *
 * Implementations must never throw: empty list on any failure (blank key, network error,
 * HTTP error, timeout, parse error). CancellationException always propagates (ARCHITECTURE §6).
 */
interface PrivateSearchProvider {
    val id: String
    suspend fun search(query: String): List<WebHit>
}

/**
 * Tries the configured providers in order; the first non-empty result wins.
 * AppContainer orders them Programmable Search → Brave (the kit's [HUMAN] preference);
 * an unconfigured provider returns empty immediately, so the chain degrades gracefully.
 */
class PrivateSearchChain(private val providers: List<PrivateSearchProvider>) : PrivateSearchProvider {
    override val id: String = "private-chain"

    override suspend fun search(query: String): List<WebHit> {
        for (provider in providers) {
            val hits = provider.search(query)
            if (hits.isNotEmpty()) return hits
        }
        return emptyList()
    }
}
