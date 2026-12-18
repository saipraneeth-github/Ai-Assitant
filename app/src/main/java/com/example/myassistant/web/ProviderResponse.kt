package com.example.myassistant.web

import java.io.IOException
import okhttp3.Response

/** Bound decoded bytes even for compressed or chunked provider responses. Never parse a partial result. */
internal fun Response.providerText(): String {
    val limit = 1024L * 1024L
    return peekBody(limit + 1).use { sample ->
        if (sample.contentLength() > limit) throw IOException("Provider response too large")
        sample.string()
    }
}
