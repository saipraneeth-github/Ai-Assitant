package com.example.myassistant.web

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-057: Programmable Search (Custom Search JSON API) parsing. The fixture is a SYNTHETIC
 * placeholder shaped like the real response (verified against Google's discovery document);
 * replace it with a real [HUMAN] capture — see resources/web/README.md. Assertions are structural.
 * Runs under Gradle with the real org.json test dependency, and on the standalone harness.
 */
class ProgrammableSearchParserTest {

    private fun fixture(): String =
        javaClass.getResourceAsStream("/web/programmable_search_sample.json")!!.bufferedReader().use { it.readText() }

    @Test
    fun parses_hits_from_fixture() {
        val hits = ProgrammableSearchParser.parse(fixture())
        assertEquals(3, hits.size)
        assertTrue(hits.all { it.url.startsWith("https://") && it.title.isNotEmpty() })
        assertTrue(hits[0].snippet.isNotEmpty())
    }

    @Test
    fun hit_fields_map_title_link_snippet() {
        val first = ProgrammableSearchParser.parse(fixture()).first()
        assertEquals("https://example.com/news/flood-barrier", first.url)
        assertEquals("City council approves flood barrier upgrade", first.title)
        assertTrue(first.snippet.contains("900 crore"))
    }

    @Test
    fun missing_items_returns_empty() {
        assertTrue(ProgrammableSearchParser.parse("{\"kind\":\"customsearch#search\"}").isEmpty())
        assertTrue(ProgrammableSearchParser.parse("{\"items\":[]}").isEmpty())
    }

    @Test
    fun malformed_json_returns_empty() {
        assertTrue(ProgrammableSearchParser.parse("not json").isEmpty())
        assertTrue(ProgrammableSearchParser.parse("").isEmpty())
    }

    @Test
    fun item_without_link_is_skipped() {
        val json = "{\"items\":[{\"title\":\"no link\"},{\"title\":\"ok\",\"link\":\"https://example.com/x\"}]}"
        val hits = ProgrammableSearchParser.parse(json)
        assertEquals(1, hits.size)
        assertEquals("https://example.com/x", hits[0].url)
    }

    @Test
    fun unconfigured_provider_returns_empty_without_network() = runBlocking {
        val provider = ProgrammableSearch(OkHttpClient(), apiKey = "", engineId = "")
        assertTrue(provider.search("anything").isEmpty())
        // Key without engine id is also unconfigured:
        assertTrue(ProgrammableSearch(OkHttpClient(), apiKey = "k", engineId = "").search("q").isEmpty())
    }
}
