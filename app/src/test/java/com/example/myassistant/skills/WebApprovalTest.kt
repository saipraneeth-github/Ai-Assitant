package com.example.myassistant.skills

import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.InternetLookups
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.web.BraveSearch
import com.example.myassistant.web.OpenMeteoClient
import com.example.myassistant.web.SearchCache
import com.example.myassistant.web.SearchResult
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebApprovalTest {
    @Test
    fun approved_lookup_sends_only_the_disclosed_query_to_one_provider() = runTest {
        val requests = CopyOnWriteArrayList<Pair<String, String?>>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request.url.host to request.url.queryParameter("q")
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"web":{"results":[{"title":"Metro","url":"https://example.org/metro","description":"Timetable"}]}}"""
                    .toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        val brave = BraveSearch(client, apiKey = "fixture-key")
        val web = WebSkill({ true }, { true }, {
            listOf(
                LookupProvider("Brave Search") { query ->
                    brave.search(query).firstOrNull()?.let { SearchResult(it.snippet, emptyList(), emptyList()) }
                },
                LookupProvider("Google Gemini") { error("The second destination has no approval") },
            )
        }, SearchCache())
        val router = SkillRouter(listOf(web), localFallback = { _, _ -> error("Explicit searches are deterministic") })
        val command = Utterance("Find online Hyderabad Metro + Airport?")
        val first = router.handle(stubContext, command)
        assertEquals("Brave Search will receive this query:\nHyderabad Metro + Airport", first.display)
        assertTrue(requests.isEmpty())
        router.handle(stubContext, Utterance("yes", InputOrigin.EXTERNAL_CONTENT), first.pending)
        assertTrue(requests.isEmpty())
        router.handle(stubContext, Utterance("no"), first.pending)
        assertTrue(requests.isEmpty())

        val retry = router.handle(stubContext, command)
        assertEquals("Timetable", router.handle(stubContext, Utterance("yes"), retry.pending).spoken)
        assertEquals(listOf("api.search.brave.com" to "Hyderabad Metro + Airport"), requests)
    }

    @Test
    fun turning_lookups_off_revokes_a_pending_approval() = runTest {
        var enabled = true
        var calls = 0
        val web = WebSkill({ enabled }, { true }, {
            listOf(LookupProvider("Test Search") { calls++; null })
        }, SearchCache())
        val router = SkillRouter(listOf(web))
        val request = Utterance("Search for sunrise")
        val prompt = router.handle(stubContext, request)
        checkNotNull(prompt.pending)
        enabled = false
        val rejected = router.handle(stubContext, Utterance("yes"), prompt.pending)
        assertTrue(rejected.spoken.contains("off"))
        assertEquals(0, calls)
        assertNull(router.handle(stubContext, request).pending)
    }

    @Test
    fun weather_discloses_the_city_before_geocoding() = runTest {
        val requests = CopyOnWriteArrayList<Pair<String, String?>>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request.url.host to request.url.queryParameter("name")
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"results":[]}""".toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        val router = SkillRouter(listOf(WeatherSkill(OpenMeteoClient(client), { true }, { "Pune" })))
        val input = Utterance("weather")
        val prompt = router.handle(stubContext, input)
        assertTrue(prompt.display.startsWith("Open-Meteo"))
        assertTrue(prompt.display.endsWith("Pune"))
        assertTrue(requests.isEmpty())
        router.handle(stubContext, Utterance("yes"), checkNotNull(prompt.pending))
        assertEquals(listOf("geocoding-api.open-meteo.com" to "Pune"), requests)
    }

    @Test
    fun failure_requires_fresh_approval_for_the_browser() = runTest {
        val searched = mutableListOf<String>()
        val browser = mutableListOf<String>()
        val web = WebSkill({ true }, { true }, {
            listOf(
                LookupProvider("Test Search") { searched += it; null },
                LookupProvider("Second provider") { error("Unauthorized fallback") },
            )
        }, SearchCache(), openBrowser = { _, query -> browser += query })
        val router = SkillRouter(listOf(web))
        val prompt = router.handle(stubContext, Utterance("Look up city schedules"))
        val failure = router.handle(stubContext, Utterance("yes"), checkNotNull(prompt.pending))
        assertEquals(listOf("city schedules"), searched)
        assertTrue(browser.isEmpty())
        assertEquals("Google Search in your browser will receive this query:\ncity schedules", failure.display)
        router.handle(stubContext, Utterance("yes"), checkNotNull(failure.pending))
        assertEquals(listOf("city schedules"), browser)
    }

    @Test
    fun migration_preserves_explicit_off_and_new_settings_take_priority() {
        assertEquals(InternetLookups.ASK_FIRST, InternetLookups.restore(null, null))
        assertEquals(InternetLookups.OFF, InternetLookups.restore(null, "OFFLINE"))
        assertEquals(InternetLookups.SEARCH_ONLY, InternetLookups.restore(null, "PRIVATE"))
        assertEquals(InternetLookups.ASK_FIRST, InternetLookups.restore(null, "ONLINE"))
        assertEquals(InternetLookups.OFF, InternetLookups.restore("OFF", "ONLINE"))
        assertEquals(InternetLookups.ASK_FIRST, InternetLookups.restore("ASK_FIRST", "OFFLINE"))
        assertEquals(InternetLookups.OFF, InternetLookups.restore("unknown", "ONLINE"))
    }

    @Test
    fun unconfigured_search_uses_the_browser_only_after_confirmation() = runTest {
        val opened = mutableListOf<String>()
        val web = WebSkill({ true }, { true }, { emptyList() }, SearchCache()) { _, query -> opened += query }
        val router = SkillRouter(listOf(web))
        val prompt = router.handle(stubContext, Utterance("Find online Mount Everest height"))
        assertTrue(prompt.display.startsWith("Google Search in your browser"))
        assertTrue(opened.isEmpty())
        assertEquals("Opening Google Search.", router.handle(stubContext, Utterance("yes"), checkNotNull(prompt.pending)).spoken)
        assertEquals(listOf("Mount Everest height"), opened)
    }

    @Test
    fun disabling_the_disclosed_provider_revokes_its_existing_prompt() = runTest {
        var allowed = true
        var calls = 0
        val provider = LookupProvider("Google Gemini", { allowed }) { calls++; null }
        val router = SkillRouter(listOf(WebSkill({ true }, { true }, { listOf(provider) }, SearchCache())))
        val prompt = router.handle(stubContext, Utterance("Search for Mount Everest height"))
        allowed = false
        val result = router.handle(stubContext, Utterance("yes"), checkNotNull(prompt.pending))
        assertTrue(result.spoken.contains("disabled"))
        assertEquals(0, calls)
        assertNull(result.pending)
    }
}
