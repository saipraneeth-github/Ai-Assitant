package com.example.myassistant.web

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-057: Brave Search parsing. The fixture is a SYNTHETIC placeholder shaped like the real
 * response (verified against Brave's official brave/brave-search-skills docs); replace it with a
 * real [HUMAN] capture — see resources/web/README.md. The third result has no "description"
 * (the field is optional), which must parse to an empty snippet, not crash.
 */
class BraveSearchParserTest {

    private fun fixture(): String =
        javaClass.getResourceAsStream("/web/brave_search_sample.json")!!.bufferedReader().use { it.readText() }

    @Test
    fun parses_hits_from_fixture() {
        val hits = BraveSearchParser.parse(fixture())
        assertEquals(3, hits.size)
        assertTrue(hits.all { it.url.startsWith("https://") && it.title.isNotEmpty() })
    }

    @Test
    fun hit_fields_map_title_url_description() {
        val first = BraveSearchParser.parse(fixture()).first()
        assertEquals("https://example.com/news/flood-barrier", first.url)
        assertEquals("City council approves flood barrier upgrade", first.title)
        assertTrue(first.snippet.contains("900 crore"))
    }

    @Test
    fun missing_description_becomes_empty_snippet() {
        val third = BraveSearchParser.parse(fixture())[2]
        assertEquals("", third.snippet)
        assertEquals("https://example.net/longform/monsoon", third.url)
    }

    @Test
    fun missing_web_or_results_returns_empty() {
        assertTrue(BraveSearchParser.parse("{\"type\":\"search\"}").isEmpty())
        assertTrue(BraveSearchParser.parse("{\"web\":{\"results\":[]}}").isEmpty())
    }

    @Test
    fun malformed_json_returns_empty() {
        assertTrue(BraveSearchParser.parse("not json").isEmpty())
        assertTrue(BraveSearchParser.parse("").isEmpty())
    }

    @Test
    fun result_without_url_is_skipped() {
        val json = "{\"web\":{\"results\":[{\"title\":\"no url\"},{\"title\":\"ok\",\"url\":\"https://example.com/x\"}]}}"
        val hits = BraveSearchParser.parse(json)
        assertEquals(1, hits.size)
        assertEquals("https://example.com/x", hits[0].url)
    }

    @Test
    fun unconfigured_provider_returns_empty_without_network() = runBlocking {
        assertTrue(BraveSearch(OkHttpClient(), apiKey = "").search("anything").isEmpty())
    }
}
