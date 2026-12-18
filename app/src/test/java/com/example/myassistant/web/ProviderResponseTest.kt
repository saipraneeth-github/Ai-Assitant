package com.example.myassistant.web

import java.io.IOException
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderResponseTest {
    private fun read(text: String) = Response.Builder()
        .request(Request.Builder().url("https://example.org/").build())
        .protocol(Protocol.HTTP_1_1).code(200).message("OK")
        .body(text.toResponseBody()).build().use { it.providerText() }

    @Test fun accepts_complete_responses_and_rejects_oversized_unicode_before_parsing() {
        val exact = "é".repeat(512 * 1024)
        assertEquals(exact, read(exact))
        assertTrue(runCatching { read(exact + "!") }.exceptionOrNull() is IOException)
    }
}
