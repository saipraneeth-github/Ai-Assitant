package com.example.myassistant.web

import com.example.myassistant.BuildConfig
import com.example.myassistant.core.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import org.json.JSONException

/** Key-free reference lookup. The approved query stays on the MediaWiki endpoint. */
internal class WikipediaSearch(private val client: OkHttpClient) : SearchProvider {
    override suspend fun search(query: String): SearchResult? = withContext(Dispatchers.IO) {
        val url = HttpUrl.Builder().scheme("https").host("en.wikipedia.org").addPathSegment("w")
            .addPathSegment("api.php").addQueryParameter("action", "query")
            .addQueryParameter("generator", "search").addQueryParameter("gsrsearch", query)
            .addQueryParameter("gsrnamespace", "0").addQueryParameter("gsrlimit", "3")
            .addQueryParameter("prop", "extracts|info").addQueryParameter("inprop", "url")
            .addQueryParameter("exintro", "1").addQueryParameter("explaintext", "1")
            .addQueryParameter("exlimit", "3").addQueryParameter("exchars", "650")
            .addQueryParameter("format", "json").addQueryParameter("formatversion", "2").build()
        val request = Request.Builder().url(url)
            .header("User-Agent", "MyAssistant/${BuildConfig.VERSION_NAME} (https://github.com/saipraneeth-github/Ai-Assitant)")
            .header("Accept", "application/json").build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                parse(response.peekBody(64 * 1024L).string())
            }
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }
    }

    private fun parse(json: String): SearchResult? {
        val pages = JSONObject(json).optJSONObject("query")?.optJSONArray("pages") ?: return null
        val results = (0 until pages.length()).mapNotNull { i -> pages.optJSONObject(i) }
            .sortedBy { it.optInt("index", Int.MAX_VALUE) }
            .mapNotNull { page ->
                val title = page.optString("title")
                val url = page.optString("fullurl")
                val extract = page.optString("extract").replace(Regex("\\s+"), " ").trim()
                if (title.isBlank() || !url.startsWith("https://en.wikipedia.org/wiki/") || extract.isBlank()) null
                else Source("$title · Wikipedia", url) to extract
            }
        val first = results.firstOrNull() ?: return null
        val summary = SentenceSplitter.split(first.second).take(2).joinToString(" ")
        return SearchResult(
            "From Wikipedia: $summary",
            results.drop(1).map { (source, extract) -> "${source.title}\n$extract" },
            results.map { it.first },
        )
    }
}
