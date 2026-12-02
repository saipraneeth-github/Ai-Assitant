package com.example.myassistant.web

import android.content.Context
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Free-for-life, 3-stage public article fetcher for PrivatePipeline (SSRF-guarded):
 * 1. Fast OkHttp + Readability4J static HTML extraction (0 cost, ~300ms).
 * 2. On-device Android WebView offscreen JS renderer for React/SPA pages (0 cost, unlimited).
 * 3. Keyless Jina Reader (`https://r.jina.ai/<url>`) fallback for anti-bot / hard pages.
 */
internal class PrivatePageFetcher(
    client: OkHttpClient,
    context: Context? = null,
) {
    private val publicClient: OkHttpClient = client.newBuilder()
        .proxy(Proxy.NO_PROXY)
        .dns { host ->
            Dns.SYSTEM.lookup(host).filter(::isPublicPageAddress).ifEmpty {
                throw UnknownHostException("No public address")
            }
        }
        .callTimeout(FETCH_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    private val extractor = ReadabilityExtractor(publicClient, followRedirects = false)
    private val webViewExtractor = context?.let { WebViewPageExtractor(it) }

    suspend fun fetch(url: String): Article? {
        if (!isSafePublicUrl(url)) return null

        // Stage 1: Fast static HTML extraction.
        val staticArticle = withTimeoutOrNull(STATIC_TIMEOUT_MS) { extractor.extract(url) }
        if (staticArticle != null && looksReadable(staticArticle.text)) {
            return staticArticle
        }

        // Stage 2: On-device Android WebView JS renderer (handles SPAs at $0 forever).
        if (webViewExtractor != null) {
            val rendered = webViewExtractor.extract(url, timeoutMs = WEBVIEW_TIMEOUT_MS)
            if (rendered != null && looksReadable(rendered.text)) {
                return rendered
            }
        }

        // Stage 3: Keyless Jina Reader Markdown fallback (handles blocked/complex sites).
        val jina = withTimeoutOrNull(JINA_TIMEOUT_MS) { fetchViaJinaReader(url) }
        if (jina != null && jina.text.length >= MIN_FALLBACK_CHARS) {
            return jina
        }

        return staticArticle
    }

    private suspend fun isSafePublicUrl(url: String): Boolean = withContext(Dispatchers.IO) {
        val parsed = url.toHttpUrlOrNull() ?: return@withContext false
        if (parsed.scheme != "https" && parsed.scheme != "http") return@withContext false
        runCatching {
            Dns.SYSTEM.lookup(parsed.host).all(::isPublicPageAddress)
        }.getOrDefault(false)
    }

    private suspend fun fetchViaJinaReader(url: String): Article? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://r.jina.ai/$url")
            .header("Accept", "text/plain")
            .header("X-Return-Format", "markdown")
            .build()
        runCatching {
            publicClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body?.string().orEmpty().take(MAX_JINA_CHARS)
                if (body.isBlank()) return@withContext null
                val title = Regex("""^Title:\s*(.+)$""", RegexOption.MULTILINE)
                    .find(body)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                val content = body.substringAfter("Markdown Content:", body).trim()
                if (content.isBlank()) null else Article(url, title.ifBlank { url }, content)
            }
        }.getOrNull()
    }

    private fun looksReadable(text: String): Boolean {
        if (text.length < MIN_READABLE_CHARS) return false
        val lower = text.lowercase()
        val jsStub = lower.contains("enable javascript") ||
            lower.contains("javascript is required") ||
            lower.contains("checking your browser")
        return !jsStub || text.length >= 600
    }

    private companion object {
        const val FETCH_TIMEOUT_SECONDS = 8L
        const val STATIC_TIMEOUT_MS = 7_000L
        const val WEBVIEW_TIMEOUT_MS = 9_000L
        const val JINA_TIMEOUT_MS = 8_000L
        const val MIN_READABLE_CHARS = 220
        const val MIN_FALLBACK_CHARS = 80
        const val MAX_JINA_CHARS = 24_000
    }
}
