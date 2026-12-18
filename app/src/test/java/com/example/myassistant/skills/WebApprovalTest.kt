package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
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
    @Test fun city_and_day_are_clean_before_approval() = runTest {
        val calls = mutableListOf<String>()
        val weather = WeatherSkill(
            geocode = { calls += it; OpenMeteoClient.Place(it, 0.0, 0.0) },
            forecast = {
                OpenMeteoClient.Weather(it, OpenMeteoClient.Current(20.0, 20.0, 60, 1),
                    OpenMeteoClient.Day(27.0, 22.0, 0, 1), OpenMeteoClient.Day(28.0, 21.0, null, 1))
            },
            lookupsEnabled = { true }, homeCity = { "" },
        )
        val router = SkillRouter(listOf(weather))
        for ((input, city) in listOf(
            "weather for tomorrow in Pune" to "pune",
            "weather in Hyderabad for tomorrow" to "hyderabad",
            "weather in New York for today" to "new york",
        )) {
            calls.clear()
            val prompt = router.handle(stubContext, Utterance(input))
            assertEquals(city, prompt.display.substringAfterLast('\n'))
            assertTrue(calls.isEmpty())
            val answer = router.handle(stubContext, Utterance("yes"), checkNotNull(prompt.pending))
            assertEquals(listOf(city), calls)
            assertTrue(answer.spoken.contains(if ("tomorrow" in input) "rain probability unavailable" else "0 percent"))
        }
    }

    @Test fun forecast_expires_at_city_midnight_and_distinguishes_unknown_rain() = runTest {
        var now = java.time.Instant.parse("2026-12-14T18:25:00Z")
        val clock = object : java.time.Clock() {
            override fun getZone() = java.time.ZoneId.of("America/New_York")
            override fun withZone(zone: java.time.ZoneId) = java.time.Clock.fixed(now, zone)
            override fun instant() = now
        }
        var requests = 0
        var days = """["2026-12-14","2026-12-15"]"""
        var rain = ""","precipitation_probability_max":[0,null]"""
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests++
            val body = """{"timezone":"Asia/Kolkata","current":{"temperature_2m":20,"apparent_temperature":18,
                "relative_humidity_2m":30,"weather_code":1},"daily":{"time":$days,
                "temperature_2m_max":[25,26],"temperature_2m_min":[10,11],"weather_code":[1,2]$rain}}"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
                .message("OK").body(body.toResponseBody()).build()
        }.build()
        val weather = OpenMeteoClient(client, clock)
        val city = OpenMeteoClient.Place("Pune", 18.5, 73.8)
        assertEquals(0, weather.forecast(city).today.rainProb)
        assertNull(weather.forecast(city).tomorrow?.rainProb)
        assertEquals(1, requests)
        now = now.plusSeconds(600)
        rain = ""","precipitation_probability_max":[0]"""
        val refreshed = weather.forecast(city)
        assertEquals(2, requests)
        assertEquals(26.0, refreshed.today.maxC, 0.01)
        assertNull(refreshed.today.rainProb)
        assertNull(refreshed.tomorrow)
        days = """["2026-12-15","2026-12-16"]"""
        rain = ""
        now = now.plusSeconds(1801)
        val unavailable = weather.forecast(city)
        assertNull(unavailable.today.rainProb)
        assertNull(checkNotNull(unavailable.tomorrow).rainProb)
        now = now.plusSeconds(86400 * 2L)
        assertTrue(runCatching { weather.forecast(city) }.exceptionOrNull() is java.io.IOException)
    }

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
    fun live_fallback_obeys_tool_ask_first_and_revocation_even_in_auto() = runTest {
        var permission = ToolPermission.ASK_FIRST
        val queries = mutableListOf<String>()
        val web = WebSkill(
            { true }, { true },
            { listOf(LookupProvider("Fixture Search") { query ->
                queries += query
                SearchResult("Fixture reply", emptyList(), emptyList())
            }) },
            SearchCache(),
            requireConfirmation = { false },
            toolPermission = { permission },
        )
        val router = SkillRouter(emptyList(), localFallback = { ctx, question -> web.offerLookup(ctx, question) })
        val input = Utterance("What's the temperature in Pune today?")
        val prompt = router.handle(stubContext, input)
        val exactQuery = prompt.display.substringAfter('\n')
        assertTrue(prompt.display.startsWith("Fixture Search"))
        assertTrue(queries.isEmpty())
        permission = ToolPermission.DISABLED
        val rejected = router.handle(stubContext, Utterance("yes"), checkNotNull(prompt.pending))
        assertTrue(rejected.spoken.contains("turned off"))
        assertTrue(queries.isEmpty())

        permission = ToolPermission.ASK_FIRST
        val fresh = router.handle(stubContext, input)
        assertEquals("Fixture reply",
            router.handle(stubContext, Utterance("yes"), checkNotNull(fresh.pending)).spoken)
        assertEquals(listOf(exactQuery), queries)
        assertTrue(exactQuery.contains("temperature in Pune today"))
    }

    @Test
    fun shared_page_does_not_dispatch_until_an_explicit_exact_url_approval() = runTest {
        var enabled = true
        var permission = ToolPermission.AUTO_RUN
        val fetched = mutableListOf<String>()
        val web = WebSkill(
            { enabled }, { true }, { emptyList() }, SearchCache(),
            requireConfirmation = { false }, toolPermission = { permission },
        )
        val address = "https://example.org/story?id=1"
        suspend fun receive() = web.offerSharedPage(address) { url ->
            fetched += url.toString()
            AssistantResponse("Read the fixture.")
        }

        val auto = receive()
        assertTrue(auto.display.endsWith(address))
        assertTrue(fetched.isEmpty())
        checkNotNull(auto.pending).onReply(Utterance("no"))
        assertTrue(fetched.isEmpty())

        permission = ToolPermission.ASK_FIRST
        val ask = receive()
        assertTrue(ask.display.endsWith(address))
        assertTrue(fetched.isEmpty())
        enabled = false
        assertTrue(checkNotNull(ask.pending).onReply(Utterance("yes")).spoken.contains("turned off"))
        assertNull(receive().pending)
        assertTrue(fetched.isEmpty())

        enabled = true
        val beforeDisable = receive()
        permission = ToolPermission.DISABLED
        assertTrue(checkNotNull(beforeDisable.pending).onReply(Utterance("yes")).spoken.contains("turned off"))
        assertNull(receive().pending)
        assertTrue(fetched.isEmpty())

        permission = ToolPermission.ASK_FIRST
        val fresh = receive()
        assertEquals("Read the fixture.", checkNotNull(fresh.pending).onReply(Utterance("yes")).spoken)
        assertEquals(listOf(address), fetched)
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
        assertEquals(InternetLookups.AUTO, InternetLookups.restore(null, null))
        assertEquals(InternetLookups.OFF, InternetLookups.restore(null, "OFFLINE"))
        assertEquals(InternetLookups.SEARCH_ONLY, InternetLookups.restore(null, "PRIVATE"))
        assertEquals(InternetLookups.AUTO, InternetLookups.restore(null, "ONLINE"))
        assertEquals(InternetLookups.OFF, InternetLookups.restore("OFF", "ONLINE"))
        assertEquals(InternetLookups.ASK_FIRST, InternetLookups.restore("ASK_FIRST", "OFFLINE"))
        assertEquals(InternetLookups.OFF, InternetLookups.restore("unknown", "ONLINE"))
    }

    @Test
    fun unconfigured_search_uses_the_browser_only_after_confirmation() = runTest {
        val opened = mutableListOf<String>()
        val web = WebSkill({ true }, { true }, { emptyList() }, SearchCache(), openBrowser = { _, query -> opened += query })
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
