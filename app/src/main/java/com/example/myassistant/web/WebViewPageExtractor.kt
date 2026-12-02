package com.example.myassistant.web

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * On-device offscreen Android WebView extractor (100% free for life, zero API keys, zero servers).
 * Renders JavaScript-heavy SPAs natively on the phone (with images blocked for speed and file
 * access disabled for security) and extracts clean visible text for Gemma summarization.
 */
internal class WebViewPageExtractor(private val context: Context) {

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun extract(url: String, timeoutMs: Long = 9_000L): Article? = withTimeoutOrNull(timeoutMs) {
        withContext(Dispatchers.Main) {
            val loaded = CompletableDeferred<Boolean>()
            val webView = runCatching { WebView(context.applicationContext) }.getOrNull()
                ?: return@withContext null
            try {
                with(webView.settings) {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    loadsImagesAutomatically = false
                    blockNetworkImage = true
                    allowFileAccess = false
                    allowContentAccess = false
                }
                webView.webViewClient = object : WebViewClient() {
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
                    webView.stopLoading()
                    webView.loadUrl("about:blank")
                    webView.destroy()
                }
            }
        }
    }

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
