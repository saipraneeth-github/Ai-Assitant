package com.example.myassistant.web

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fixture-based tests for the full JSON envelope. These run under Gradle, which adds the real
 * `org.json:json` test dependency (Android's org.json is stubbed in JVM unit tests). The fixture is
 * a synthetic placeholder until the owner saves a real [HUMAN] capture (see resources/web/README.md).
 *
 * Assertions are structural (not tied to the placeholder's exact wording) so they keep passing when
 * the fixture is replaced with a real grounded response. Exact text-format parsing is covered by
 * [GeminiTextParserTest].
 */
class GeminiResponseParserTest {

    private fun fixture(): String =
        javaClass.getResourceAsStream("/web/gemini_grounded_sample.json")!!.bufferedReader().use { it.readText() }

    @Test fun parses_summary_from_fixture() {
        val result = GeminiResponseParser.parseResponse(fixture())
        assertNotNull(result)
        assertTrue(result!!.summary.isNotEmpty())
    }

    @Test fun key_points_within_limit() {
        val result = GeminiResponseParser.parseResponse(fixture())!!
        assertTrue(result.keyPoints.size <= 5)
    }

    @Test fun parses_sources_from_fixture() {
        val result = GeminiResponseParser.parseResponse(fixture())!!
        assertTrue(result.sources.isNotEmpty())
        assertTrue(result.sources.all { it.url.isNotEmpty() && it.title.isNotEmpty() })
    }

    @Test fun malformed_json_returns_null() {
        assertNull(GeminiResponseParser.parseResponse("not json"))
    }

    @Test fun empty_candidates_returns_null() {
        assertNull(GeminiResponseParser.parseResponse("{\"candidates\":[]}"))
    }

    @Test fun blank_key_returns_null_without_network() = runBlocking {
        val provider = GeminiGroundedSearch(OkHttpClient(), apiKey = "")
        assertNull(provider.search("anything"))
    }
}
