package com.example.myassistant.web

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

/**
 * On-device offscreen Android WebView extractor (100% free for life, zero API keys, zero servers).
 * Renders JavaScript-heavy SPAs natively on the phone with strict SSRF, scheme, cookie, and
 * storage isolation, and extracts clean visible text for Gemma summarization.
 */
internal class WebViewPageExtractor(private val context: Context) {
    private val extractMutex = Mutex()
    private val hostSafetyCache = ConcurrentHashMap<String, Pair<Boolean, Long>>()

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun extract(url: String, timeoutMs: Long = 9_000L): Article? = extractMutex.withLock {
        withTimeoutOrNull(timeoutMs) {
            val safeUrl = withContext(Dispatchers.IO) { isPublicHttpsUrl(url) }
            if (!safeUrl) return@withTimeoutOrNull null
            val article = withContext(Dispatchers.Main) {
            val loaded = CompletableDeferred<Boolean>()
            val webView = runCatching { WebView(context.applicationContext) }.getOrNull()
                ?: return@withContext null
            try {
                with(webView.settings) {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    databaseEnabled = false
                    loadsImagesAutomatically = false
                    blockNetworkImage = true
                    allowFileAccess = false
                    allowContentAccess = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    cacheMode = WebSettings.LOAD_NO_CACHE
                }
                runCatching {
                    val cookies = CookieManager.getInstance()
                    cookies.setAcceptCookie(false)
                    cookies.setAcceptThirdPartyCookies(webView, false)
                }
                webView.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val target = request?.url?.toString() ?: return true
                        return !looksLikeSafeHttpsTarget(target)
                    }

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val target = request?.url?.toString()
                        if (target == null || !isPublicHttpsUrl(target)) {
                            return blockedResponse()
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                        loaded.complete(true)
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?,
                    ) {
                        if (request?.isForMainFrame == true) loaded.complete(false)
                    }
                }
                webView.loadUrl(url)
                if (!loaded.await()) return@withContext null
                // Give modern JS frameworks (React/Next/Vue) a brief window to hydrate content.
                delay(850L)

                val extracted = CompletableDeferred<Pair<String, String>?>()
                val js = """
                    (function() {
                      var t = document.title || '';
                      var root = document.querySelector('article') || document.querySelector('main') || document.body;
                      var b = root ? (root.innerText || '') : '';
                      return JSON.stringify({ title: t, text: b.slice(0, 24000) });
                    })();
                """.trimIndent()
                webView.evaluateJavascript(js) { raw ->
                    val parsed = parseJsResult(raw)
                    extracted.complete(parsed)
                }
                val (title, text) = withTimeoutOrNull(2_000L) { extracted.await() } ?: return@withContext null
                val cleanText = text.replace(Regex("\\s+"), " ").trim()
                if (cleanText.length < 80) null else Article(url, title.ifBlank { url }, cleanText)
            } finally {
                runCatching {
                    webView.webViewClient = WebViewClient()
                    webView.stopLoading()
                    webView.clearCache(true)
                    webView.clearHistory()
                    webView.clearFormData()
                    webView.removeAllViews()
                    webView.destroy()
                }
            }
        }
            withContext(Dispatchers.IO) { clearGlobalEphemeralState() }
            article
        }
    }

    private fun clearGlobalEphemeralState() {
        runCatching {
            val cookies = CookieManager.getInstance()
            cookies.removeAllCookies(null)
            cookies.flush()
        }
        runCatching { WebStorage.getInstance().deleteAllData() }
    }

    private fun looksLikeSafeHttpsTarget(raw: String): Boolean {
        val parsed = raw.toHttpUrlOrNull() ?: return false
        if (parsed.scheme != "https" || parsed.port != 443) return false
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return false
        val cached = hostSafetyCache[parsed.host]
        return cached == null || (System.currentTimeMillis() - cached.second >= 60_000L) || cached.first
    }

    private fun isPublicHttpsUrl(raw: String): Boolean {
        val parsed = raw.toHttpUrlOrNull() ?: return false
        if (parsed.scheme != "https" || parsed.port != 443) return false
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return false
        val now = System.currentTimeMillis()
        hostSafetyCache[parsed.host]?.let { (safe, at) ->
            if (now - at < 60_000L) return safe
        }
        val safe = runCatching {
            val addresses = Dns.SYSTEM.lookup(parsed.host)
            addresses.isNotEmpty() && addresses.all(::isPublicPageAddress)
        }.getOrDefault(false)
        if (hostSafetyCache.size > 128) hostSafetyCache.clear()
        hostSafetyCache[parsed.host] = safe to now
        return safe
    }

    private fun blockedResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "utf-8",
        403,
        "Blocked",
        emptyMap(),
        ByteArrayInputStream(ByteArray(0)),
    )

    private fun parseJsResult(raw: String?): Pair<String, String>? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return runCatching {
            // evaluateJavascript returns a JSON-encoded string literal; unwrap it first.
            val unwrapped = JSONObject("{\"v\":$raw}").getString("v")
            val obj = JSONObject(unwrapped)
            obj.optString("title").trim() to obj.optString("text").trim()
        }.getOrNull()
    }
}
