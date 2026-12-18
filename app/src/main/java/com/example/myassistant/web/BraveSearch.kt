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
 * Brave Search API for PRIVATE mode (T-057) — the fallback when no Programmable Search key exists.
 * Verified 2026-11-29 against Brave's official brave/brave-search-skills docs:
 *  - GET https://api.search.brave.com/res/v1/web/search?q=…&count=…  (count 1–20, default 20)
 *  - headers: Accept: application/json, X-Subscription-Token: <key>
 *  - hits at web.results[].{title, url, description?}
 *
 * Needs BRAVE_API_KEY. Never throws: empty list when unconfigured or on any failure.
 * No query/key logging.
 */
class BraveSearch(
    private val client: OkHttpClient,
    private val apiKey: String = Secrets.braveApiKey,
) : PrivateSearchProvider {

    override val id: String = "brave-search"

    override suspend fun search(query: String): List<WebHit> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext emptyList()
        try {
            val url = HttpUrl.Builder()
                .scheme("https").host("api.search.brave.com")
                .addPathSegments("res/v1/web/search")
                .addQueryParameter("q", query)
                .addQueryParameter("count", RESULT_COUNT.toString())
                .build()
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("X-Subscription-Token", apiKey)
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext emptyList()
                BraveSearchParser.parse(response.providerText())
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

/** Parses a Brave web-search response into hits. Pure; unit-tested with a saved fixture. */
object BraveSearchParser {
    fun parse(json: String): List<WebHit> = try {
        val results = JSONObject(json).optJSONObject("web")?.optJSONArray("results") ?: return emptyList()
        (0 until results.length()).mapNotNull { i ->
            val result = results.optJSONObject(i) ?: return@mapNotNull null
            val url = result.optString("url")
            if (url.isBlank()) null else WebHit(result.optString("title"), url, result.optString("description"))
        }
    } catch (e: Exception) {
        emptyList()
    }
}
