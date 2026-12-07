package com.example.myassistant.web

import java.net.URLDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup

/**
 * Keyless open-web search provider using DuckDuckGo's public HTML endpoint + Jsoup.
 * Gives MyAssistant real internet search + page fetch + LLM summarization even when no paid API
 * key (Brave / Programmable Search / Gemini) is configured in local.properties.
 */
internal class DuckDuckGoSearch(private val client: OkHttpClient) : PrivateSearchProvider {
    override val id: String = "duckduckgo"

    override suspend fun search(query: String): List<WebHit> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        val url = "https://html.duckduckgo.com/html/".toHttpUrl().newBuilder()
            .addQueryParameter("q", trimmed)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext emptyList()
                val html = response.body?.string().orEmpty()
                parseResults(html)
            }
        }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())
    }

    private fun parseResults(html: String): List<WebHit> {
        val doc = Jsoup.parse(html)
        val hits = mutableListOf<WebHit>()
        for (el in doc.select(".result")) {
            val anchor = el.selectFirst("a.result__a") ?: continue
            val title = anchor.text().trim()
            val resolvedUrl = unwrapRedirect(anchor.attr("href")) ?: continue
            val snippet = el.selectFirst(".result__snippet")?.text()?.trim().orEmpty()
            if (title.isNotEmpty()) {
                hits.add(WebHit(title = title, url = resolvedUrl, snippet = snippet))
            }
            if (hits.size >= 5) break
        }
        return hits
    }

    private fun unwrapRedirect(href: String): String? {
        val idx = href.indexOf("uddg=")
        if (idx >= 0) {
            val encoded = href.substring(idx + 5).substringBefore('&')
            val decoded = runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrNull()
            if (!decoded.isNullOrBlank() && (decoded.startsWith("https://") || decoded.startsWith("http://"))) {
                return decoded
            }
        }
        if (href.startsWith("https://") || href.startsWith("http://")) return href
        return null
    }
}
