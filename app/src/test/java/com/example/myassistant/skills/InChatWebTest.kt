package com.example.myassistant.skills

import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.web.PublicPageReader
import com.example.myassistant.web.SearchCache
import com.example.myassistant.web.WikipediaSearch
import com.example.myassistant.web.isPublicPageAddress
import java.net.InetAddress
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InChatWebTest {
    @Test fun reference_lookup_without_a_key_discloses_the_query_and_renders_ranked_sources() = runTest {
        val requests = mutableListOf<Pair<String, String?>>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            requests += url.host to url.queryParameter("gsrsearch")
            fixture(chain, "application/json", """{"query":{"pages":[
                {"index":2,"title":"Orbit","extract":"A second result.","fullurl":"https://en.wikipedia.org/wiki/Orbit"},
                {"index":1,"title":"Mars","extract":"Mars is the fourth planet.","fullurl":"https://en.wikipedia.org/wiki/Mars"}
            ]}}""")
        }.build()
        val wiki = LookupProvider("Wikipedia", search = WikipediaSearch(client)::search)
        val skill = WebSkill({ true }, { true }, { emptyList() }, SearchCache(), wikipedia = wiki)
        val router = SkillRouter(listOf(skill))
        val input = Utterance("Search Wikipedia for Mars")
        val approval = router.handle(stubContext, input)
        assertEquals("Wikipedia will receive this query:\nMars", approval.display)
        assertEquals("Wikipedia will receive this query:\nMars", router.handle(stubContext,
            Utterance("Look up Mars on Wikipedia")).display)
        assertTrue(requests.isEmpty())
        val answer = router.handle(stubContext, Utterance("yes"), checkNotNull(approval.pending))
        assertEquals(listOf("en.wikipedia.org" to "Mars"), requests)
        assertEquals("From Wikipedia: Mars is the fourth planet.", answer.display)
        assertEquals("https://en.wikipedia.org/wiki/Mars", answer.sources.first().url)
        assertEquals(AnswerOrigin.WEB, answer.origin)
        assertTrue(router.handle(stubContext, Utterance("Latest news on Mars")).display.startsWith("Google Search"))
    }

    @Test fun explicit_article_fetch_produces_local_highlights_with_one_approved_get() = runTest {
        val requests = mutableListOf<String>()
        val url = "https://example.org/news/Story?Edition=1"
        val article = """<html><head><title>Local transit</title></head><body><article><h1>Local transit</h1>
            <p>The transit authority opened a new railway station on Monday. It connects two suburbs.
            The project took three years and expands service to the whole district.</p></article></body></html>"""
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests += chain.request().url.toString()
            fixture(chain, "text/html", article)
        }.build()
        var enabled = true
        val reader = PublicPageReader(client)
        val skill = WebSkill({ enabled }, { true }, { emptyList() }, SearchCache(), readPage = reader::read)
        val router = SkillRouter(listOf(DeviceSkill(), skill))
        val input = Utterance("Open $url#section")
        val first = router.handle(stubContext, input)
        assertTrue(first.display.endsWith(url))
        enabled = false
        assertTrue(router.handle(stubContext, Utterance("yes"), checkNotNull(first.pending)).display.contains("off"))
        assertTrue(requests.isEmpty())
        enabled = true
        val retry = router.handle(stubContext, input)
        val result = router.handle(stubContext, Utterance("yes"), checkNotNull(retry.pending))
        assertEquals(listOf(url), requests)
        assertTrue(result.keyPoints.any { it.contains("railway station") })
        assertEquals(url, result.sources.single().url)
    }

    @Test fun page_reader_rejects_nonpublic_targets() {
        for (url in listOf("http://example.org/a", "https://127.0.0.1/a", "https://router.local/a",
            "https://user:pass@example.org/a", "https://example.org:8443/a", "https://localhost/a")) {
            assertNull(url, PublicPageReader.parseUrl(url))
        }
        for (ip in listOf("127.0.0.1", "192.168.0.1", "100.64.0.1", "169.254.169.254", "::1", "fd00::1")) {
            assertFalse(ip, isPublicPageAddress(InetAddress.getByName(ip)))
        }
    }

    private fun fixture(chain: Interceptor.Chain, type: String, body: String): Response =
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(body.toResponseBody(type.toMediaType())).build()
}
