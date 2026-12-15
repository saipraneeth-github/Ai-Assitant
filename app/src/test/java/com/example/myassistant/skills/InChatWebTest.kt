package com.example.myassistant.skills

import com.example.myassistant.chatSkills
import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.CommandCorrections
import com.example.myassistant.core.FakeLlmEngine
import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.Source
import com.example.myassistant.web.SearchResult
import org.json.JSONObject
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
    @Test fun production_chat_routes_all_three_explicit_requests_without_model_fallback() = runTest {
        val h = ChatHarness()
        for ((input, expected) in listOf(
            "Search Wikipedia for Olympus Mons" to "Wikipedia:Olympus Mons",
            "Summarize $ARTICLE" to "page:$ARTICLE",
            "Search the web for Olympus Mons" to "Search:Olympus Mons",
        )) {
            val result = h.ask(input)
            assertEquals(AnswerOrigin.WEB, result.origin)
            assertEquals(expected, result.sources.single().title)
            assertEquals(expected, h.calls.last())
        }
        assertEquals(3, h.calls.size)
        assertEquals(0, h.fallbacks)
    }

    @Test fun production_approval_preserves_destination_query_and_revocation() = runTest {
        val h = ChatHarness()
        h.permission = ToolPermission.ASK_FIRST
        val request = "Search Wikipedia for Olympus Mons"
        val first = h.ask(request)
        assertEquals("Wikipedia will receive this query:\nOlympus Mons", first.display)
        h.router.handle(stubContext, Utterance("no"), checkNotNull(first.pending))
        h.permission = ToolPermission.AUTO_RUN
        h.askFirst = true
        val page = h.ask("Summarize $ARTICLE")
        assertEquals("en.wikipedia.org will receive a request for this address:\n$ARTICLE", page.display)
        h.enabled = false
        val denied = h.router.handle(stubContext, Utterance("yes"), checkNotNull(page.pending))
        assertTrue(denied.display.contains("off"))
        assertNull(h.ask(request).pending)
        h.enabled = true
        val prompt = h.ask("Search the web for Olympus Mons")
        assertEquals("Search will receive this query:\nOlympus Mons", prompt.display)
        assertTrue(h.calls.isEmpty())
        h.router.handle(stubContext, Utterance("yes"), checkNotNull(prompt.pending))
        assertEquals(listOf("Search:Olympus Mons"), h.calls)
        h.permission = ToolPermission.DISABLED
        assertTrue(h.ask(ARTICLE).display.contains("off"))
        assertEquals(1, h.calls.size)
    }

    @Test fun production_web_is_not_an_inferred_action_or_routine_step() = runTest {
        val h = ChatHarness()
        val command = "Search the web for Olympus Mons"
        for (text in listOf("What is Olympus Mons?", "Search my notes for Olympus Mons",
            "Can you explain the format of $ARTICLE in this sentence?", "Write a story about the latest news.")) {
            assertEquals("local", h.ask(text).display)
        }
        assertTrue(h.ask("Search the web for my passwords").display.contains("won't send"))
        assertTrue(h.ask("Summarize http://localhost/").display.contains("public HTTPS"))
        h.router.handle(stubContext, Utterance(command, InputOrigin.EXTERNAL_CONTENT))
        val alias = h.ask("saved alias")
        h.router.handle(stubContext, Utterance("yes"), checkNotNull(alias.pending))
        val routedStep = SkillRouter(h.shared, noMatch = { _, _ -> AssistantResponse("unsupported") })
        assertEquals("unsupported", routedStep.handle(stubContext, Utterance(command)).display)
        for (name in listOf("web", "explicit_web")) {
            val proposal = JSONObject().put("intent", "phone_skill").put("skill", name).put("command", command)
            assertNull(phoneSkillDelegation(h.shared).prepare(stubContext, Utterance("hello"), "hello", proposal))
        }
        assertTrue(h.calls.isEmpty())
    }

    @Test fun production_recent_news_keeps_the_existing_confirmation_even_in_auto() = runTest {
        val h = ChatHarness()
        val news = "What happened today in space news?"
        val first = h.ask(news)
        assertEquals(1, h.fallbacks)
        assertEquals("Search will receive this query:\nWhat happened today in space news", first.display)
        assertTrue(h.calls.isEmpty())
        h.router.handle(stubContext, Utterance("yes"), checkNotNull(first.pending))
        assertEquals(listOf("Search:What happened today in space news"), h.calls)
    }

    private class ChatHarness {
        val calls = mutableListOf<String>()
        var fallbacks = 0
        var enabled = true
        var askFirst = false
        var permission = ToolPermission.AUTO_RUN
        val shared = listOf(DeviceSkill())
        private fun result(name: String): SearchResult {
            calls += name
            return SearchResult("Fixture", emptyList(), listOf(Source(name, ARTICLE)))
        }
        private val web = WebSkill(
            { enabled }, { true }, { listOf(LookupProvider("Search") { result("Search:$it") }) },
            SearchCache(), wikipedia = LookupProvider("Wikipedia") { result("Wikipedia:$it") },
            readPage = { result("page:$it") }, requireConfirmation = { askFirst }, toolPermission = { permission },
        )
        private val local = OfflineAnswer(
            FakeLlmEngine(emptyList()), { enabled }, lookup = { ctx, u -> web.offerLookup(ctx, u) },
            confirmLookup = { ctx, u -> web.offerLookup(ctx, u, forceConfirmation = true) },
        )
        val router = SkillRouter(
            chatSkills(shared, web),
            localFallback = { _, _ -> fallbacks++; null },
            offlineAnswer = { ctx, u ->
                if (KnowledgeNeed.isRecentEvent(u.text)) local.answer(ctx, u) else AssistantResponse("local")
            },
            corrections = CommandCorrections(
                load = { mapOf("saved alias" to "Search the web for Olympus Mons") },
                update = { _, _ -> false },
            ),
        )
        suspend fun ask(text: String) = router.handle(stubContext, Utterance(text))
    }

    private companion object {
        const val ARTICLE = "https://en.wikipedia.org/wiki/Olympus_Mons"
    }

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
