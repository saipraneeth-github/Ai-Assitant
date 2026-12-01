package com.example.myassistant.web

import com.example.myassistant.core.Source
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

/** Fetches only the approved public page. Extracted text stays local and is treated as data. */
internal class PublicPageReader(client: OkHttpClient) {
    private val extractor = ReadabilityExtractor(
        client.newBuilder().proxy(Proxy.NO_PROXY).dns { host ->
            Dns.SYSTEM.lookup(host).filter(::isPublicPageAddress).ifEmpty {
                throw UnknownHostException("No public address")
            }
        }.callTimeout(14, TimeUnit.SECONDS).build(),
        followRedirects = false,
    )

    suspend fun read(url: HttpUrl): SearchResult? {
        val article = extractor.extract(url.toString()) ?: return null
        return withContext(Dispatchers.Default) {
            val sentences = SentenceSplitter.split(article.text.take(24_000)).take(80)
                .map { it.replace(Regex("\\s+"), " ").trim() }
            val highlights = TextRank.topSentences(sentences, 5).map { it.take(500) }
            if (highlights.isEmpty()) return@withContext null
            val title = article.title.ifBlank { url.host }.take(180)
            SearchResult("Highlights from $title", highlights, listOf(Source(title, url.toString())))
        }
    }

    companion object {
        fun parseUrl(raw: String): HttpUrl? = raw.takeIf { it.length <= 2048 && it.none(Char::isISOControl) }
            ?.toHttpUrlOrNull()?.takeIf { url ->
                url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
                    url.host.contains('.') && url.host.last().isLetter() &&
                    !url.host.endsWith(".local") && !url.host.endsWith(".localhost")
            }?.newBuilder()?.fragment(null)?.build()
    }
}

internal fun isPublicPageAddress(address: InetAddress): Boolean {
    if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
        address.isSiteLocalAddress || address.isMulticastAddress) return false
    val bytes = address.address
    val first = bytes[0].toInt() and 255
    val second = bytes[1].toInt() and 255
    if (bytes.size == 16) return first in 32..63 && !(first == 32 && second == 2) &&
        !(first == 32 && second == 1 && bytes[2].toInt() == 0 && bytes[3].toInt() == 0)
    return first in 1..223 && !(first == 100 && second in 64..127) &&
        !(first == 198 && second in 18..19) && !(first == 192 && second == 0)
}
