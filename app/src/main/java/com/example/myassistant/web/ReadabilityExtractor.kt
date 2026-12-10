package com.example.myassistant.web

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.dankito.readability4j.Readability4J
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/**
 * Fetches a page and extracts the article body (T-053):
 * OkHttp (browser UA, 6 s connect/read timeouts, 2 MB cap, follows redirects)
 * → Readability4J + preserved HTML data tables → title + clean text; falls back to Jsoup
 * `body().text()` when Readability4J finds no article.
 */
class ReadabilityExtractor(client: OkHttpClient, followRedirects: Boolean = true) {

    private val client: OkHttpClient = client.newBuilder()
        .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .followRedirects(followRedirects)
        .followSslRedirects(followRedirects)
        .build()

    /**
     * Fetch + extract. Null = unreachable, HTTP error, non-HTML, or no text.
     * IOException never escapes; CancellationException propagates (ARCHITECTURE §6).
     */
    suspend fun extract(url: String): Article? = withContext(Dispatchers.IO) {
        val bytes = try {
            fetch(url)
        } catch (e: IOException) {
            return@withContext null
        } ?: return@withContext null
        try {
            // charsetName = null → Jsoup detects the charset from the page's <meta> tags.
            parseDocument(Jsoup.parse(bytes.inputStream(), null, url), url)
        } catch (e: IOException) {
            null
        }
    }

    /** Parses already-fetched HTML. Used by [extract] and by the fixture unit tests. */
    fun parse(html: String, url: String): Article? = parseDocument(Jsoup.parse(html, url), url)

    private fun fetch(url: String): ByteArray? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body
            val type = body.contentType()?.toString()?.lowercase().orEmpty()
            if (type.isNotEmpty() && !type.contains("html") && !type.contains("xml") && !type.contains("text/")) {
                return null // PDFs, images, JSON feeds… are not articles
            }
            return readCapped(body.byteStream(), MAX_BYTES)
        }
    }

    private fun parseDocument(document: Document, url: String): Article? {
        // Extract structured HTML table rows before Readability4J mutates/strips tables
        // (critical for price tables, scoreboards, schedules, and comparison pages).
        val tableSummary = extractCompactTables(document)
        val article = try {
            Readability4J(url, document.clone()).parse()
        } catch (e: Exception) {
            null // a malformed page must not crash the pipeline; fall back below
        }
        val text = article?.textContent?.trim().orEmpty()
        if (text.isNotEmpty()) {
            val title = article?.title?.trim()?.takeIf { it.isNotEmpty() } ?: document.title()
            val combined = if (tableSummary.isNotEmpty() && !text.contains(tableSummary.take(40))) {
                "$tableSummary\n\n$text"
            } else {
                text
            }
            return Article(url, title, combined)
        }
        // Fallback: whole-body text (better than nothing for pages Readability4J cannot score).
        val fallback = document.body()?.text()?.trim().orEmpty()
        val combinedFallback = when {
            tableSummary.isNotEmpty() && fallback.isNotEmpty() -> "$tableSummary\n\n$fallback"
            tableSummary.isNotEmpty() -> tableSummary
            else -> fallback
        }
        if (combinedFallback.isEmpty()) return null
        return Article(url, document.title(), combinedFallback)
    }

    /** Extracts concise, data-bearing HTML table rows as clean sentences. */
    private fun extractCompactTables(document: Document): String {
        val rows = mutableListOf<String>()
        for (table in document.select("table")) {
            val trs = table.select("tr")
            if (trs.size < 2) continue
            for (tr in trs.take(12)) {
                val cells = tr.select("th, td")
                    .map { it.text().replace(Regex("\\s+"), " ").trim() }
                    .filter { it.isNotEmpty() && it.length <= 80 }
                if (cells.size < 2) continue
                val line = cells.joinToString(": ")
                if (line.length in 8..220 && line !in rows) {
                    rows += if (line.endsWith('.')) line else "$line."
                }
                if (rows.size >= MAX_TABLE_ROWS) break
            }
            if (rows.size >= MAX_TABLE_ROWS) break
        }
        return rows.joinToString("\n")
    }

    /** Reads at most [cap] bytes; longer pages are truncated (article text fits well inside 2 MB). */
    private fun readCapped(input: InputStream, cap: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        input.use {
            while (out.size() < cap) {
                val read = it.read(buffer, 0, minOf(buffer.size, cap - out.size()))
                if (read < 0) break
                out.write(buffer, 0, read)
            }
        }
        return out.toByteArray()
    }

    companion object {
        private const val TIMEOUT_SECONDS = 6L
        private const val MAX_BYTES = 2 * 1024 * 1024
        private const val MAX_TABLE_ROWS = 20

        // Desktop-browser UA: some sites serve degraded or blocked pages to unknown agents.
        private const val USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
    }
}
