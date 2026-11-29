package com.example.myassistant.web

/**
 * Small in-memory LRU cache of recent web answers (T-042), used to offer a cached summary when
 * offline. Session-only (not persisted); the most recent [maxEntries] queries are kept.
 */
class SearchCache(private val maxEntries: Int = 20) {

    private val map = object : LinkedHashMap<String, SearchResult>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SearchResult>): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun get(query: String): SearchResult? = map[key(query)]

    @Synchronized
    fun put(query: String, result: SearchResult) {
        map[key(query)] = result
    }

    private fun key(query: String): String = query.lowercase().trim()
}
