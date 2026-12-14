package com.example.myassistant.web

import android.content.Context
import com.example.myassistant.BuildConfig
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Free-for-life, SSRF-guarded public article fetcher for PrivatePipeline:
 * 1. Fast OkHttp + Readability4J static HTML extraction (0 cost, ~300ms).
 * 2. Debug-only offscreen renderer for JavaScript pages. Release uses static extraction only.
 * 3. Optional Jina Reader (`https://r.jina.ai/<url>`) fallback — disabled by default so private or
 *    shared URLs never leave the device without explicit opt-in.
 */
internal class PrivatePageFetcher(
    client: OkHttpClient,
    context: Context? = null,
    private val allowExternalFallback: Boolean = false,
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
    private val webViewExtractor = context?.takeIf { BuildConfig.DEBUG }?.let { WebViewPageExtractor(it) }

    suspend fun fetch(url: String): Article? {
        if (!isSafePublicUrl(url)) return null

        // Stage 1: Fast static HTML extraction.
        val staticArticle = withTimeoutOrNull(STATIC_TIMEOUT_MS) { extractor.extract(url) }
        if (staticArticle != null && looksReadable(staticArticle.text)) {
            return staticArticle
        }

        // Stage 2: Debug-only renderer; WebView does not bind its connection to our validated DNS results.
        if (webViewExtractor != null) {
            val rendered = webViewExtractor.extract(url, timeoutMs = WEBVIEW_TIMEOUT_MS)
            if (rendered != null && looksReadable(rendered.text)) {
                return rendered
            }
        }

        // Stage 3: External Jina Reader fallback only when explicitly enabled; strips query/fragment.
        if (allowExternalFallback) {
            val jina = withTimeoutOrNull(JINA_TIMEOUT_MS) { fetchViaJinaReader(url) }
            if (jina != null && jina.text.length >= MIN_FALLBACK_CHARS) {
                return jina
            }
        }

        // Do not feed unreadable JavaScript/cookie stubs into the summarizer; let callers fall back.
        return null
    }

    private suspend fun isSafePublicUrl(url: String): Boolean = withContext(Dispatchers.IO) {
        val parsed = PublicPageReader.parseUrl(url) ?: return@withContext false
        runCatching {
            val addresses = Dns.SYSTEM.lookup(parsed.host)
            addresses.isNotEmpty() && addresses.all(::isPublicPageAddress)
        }.getOrDefault(false)
    }

    private suspend fun fetchViaJinaReader(url: String): Article? = withContext(Dispatchers.IO) {
        val sanitizedUrl = PublicPageReader.parseUrl(url)
            ?.newBuilder()
            ?.username("")
            ?.password("")
            ?.query(null)
            ?.fragment(null)
            ?.build()
            ?.toString()
            ?: return@withContext null
        val request = Request.Builder()
            .url("https://r.jina.ai/$sanitizedUrl")
            .header("Accept", "text/plain")
            .header("X-Return-Format", "markdown")
            .build()
        runCatching {
            publicClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.peekBody(MAX_JINA_CHARS.toLong() * 4L).string().take(MAX_JINA_CHARS)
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
        const val FETCH_TIMEOUT_SECONDS = 5L
        const val STATIC_TIMEOUT_MS = 4_500L
        const val WEBVIEW_TIMEOUT_MS = 5_500L
        const val JINA_TIMEOUT_MS = 6_000L
        const val MIN_READABLE_CHARS = 180
        const val MIN_FALLBACK_CHARS = 80
        const val MAX_JINA_CHARS = 24_000
    }
}
