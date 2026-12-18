package com.example.myassistant.web

import com.example.myassistant.data.Secrets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Google Programmable Search (Custom Search JSON API) for PRIVATE mode (T-057).
 * Verified 2026-11-29 against Google's own discovery document
 * (googleapis/google-api-go-client customsearch/v1/customsearch-api.json):
 *  - GET https://customsearch.googleapis.com/customsearch/v1?key=…&cx=…&q=…&num=…
 *  - hits at items[].{title, link, snippet}
 *
 * Needs BOTH a key (SEARCH_API_KEY) and a search-engine id (SEARCH_ENGINE_ID, the "cx").
 * Never throws: empty list when unconfigured or on any failure. No query/key logging.
 */
class ProgrammableSearch(
    private val client: OkHttpClient,
    private val apiKey: String = Secrets.searchApiKey,
    private val engineId: String = Secrets.searchEngineId,
) : PrivateSearchProvider {

    override val id: String = "programmable-search"

    override suspend fun search(query: String): List<WebHit> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() || engineId.isBlank()) return@withContext emptyList()
        try {
            val url = HttpUrl.Builder()
                .scheme("https").host("customsearch.googleapis.com")
                .addPathSegments("customsearch/v1")
                .addQueryParameter("key", apiKey)
                .addQueryParameter("cx", engineId)
                .addQueryParameter("q", query)
                .addQueryParameter("num", RESULT_COUNT.toString())
                .build()
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext emptyList()
                ProgrammableSearchParser.parse(response.providerText())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    companion object {
        private const val RESULT_COUNT = 6
    }
}

/** Parses a Custom Search JSON response into hits. Pure; unit-tested with a saved fixture. */
object ProgrammableSearchParser {
    fun parse(json: String): List<WebHit> = try {
        val items = JSONObject(json).optJSONArray("items") ?: return emptyList()
        (0 until items.length()).mapNotNull { i ->
            val item = items.optJSONObject(i) ?: return@mapNotNull null
            val url = item.optString("link")
            if (url.isBlank()) null else WebHit(item.optString("title"), url, item.optString("snippet"))
        }
    } catch (e: Exception) {
        emptyList()
    }
}
