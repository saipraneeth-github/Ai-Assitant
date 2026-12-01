package com.example.myassistant.web

import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dns
import okhttp3.OkHttpClient

/** Public-only article fetcher for PrivatePipeline. Blocks private/loopback DNS answers (SSRF guard). */
internal class PrivatePageFetcher(client: OkHttpClient) {
    private val extractor = ReadabilityExtractor(
        client.newBuilder()
            .proxy(Proxy.NO_PROXY)
            .dns { host ->
                Dns.SYSTEM.lookup(host).filter(::isPublicPageAddress).ifEmpty {
                    throw UnknownHostException("No public address")
                }
            }
            .callTimeout(FETCH_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build(),
        followRedirects = false,
    )

    suspend fun fetch(url: String): Article? = withTimeoutOrNull(FETCH_TIMEOUT_MS) { extractor.extract(url) }

    private companion object {
        const val FETCH_TIMEOUT_SECONDS = 8L
        const val FETCH_TIMEOUT_MS = 8_000L
    }
}
