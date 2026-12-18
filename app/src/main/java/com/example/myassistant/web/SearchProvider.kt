package com.example.myassistant.web

import com.example.myassistant.core.Source

/** A grounded web answer: a spoken summary, ranked key points, and citable sources. */
data class SearchResult(
    val summary: String,
    val keyPoints: List<String>,
    val sources: List<Source>,
    /** Only raw search cards encode their title and preview together in keyPoints. */
    val snippetCards: Boolean = false,
)

/**
 * Abstraction over a grounded web-search backend (T-040). Implementations must never throw:
 * they return null on any failure (blank key, network error, HTTP error, timeout, parse error).
 */
interface SearchProvider {
    suspend fun search(query: String): SearchResult?
}
