package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.data.ListItemDao
import com.example.myassistant.data.ListItemEntity
import com.example.myassistant.data.NoteDao
import com.example.myassistant.data.NoteEntity
import com.example.myassistant.data.ReminderDao
import com.example.myassistant.data.ReminderEntity
import com.example.myassistant.web.OpenMeteoClient
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BriefingAndRoutinesTest {
    @Test fun briefing_respects_lock_changes_and_disabled_sources() = runTest {
        val rows = TestReminderDao()
        rows.insert(ReminderEntity(text = "Hidden", triggerAt = 2000L))
        var locked = true
        var restricted = false
        var reads = 0
        val brief = BriefingSkill(rows, notes, lists, weatherFixture(mutableListOf()),
            countNotifications = { reads++; locked = true; 7 }, nowMillis = { 1000L },
            locked = { locked }, policy = { if (restricted) ToolPermission.DISABLED else ToolPermission.AUTO_RUN },
        ) { "Fixture" }
        val router = SkillRouter(listOf(brief))
        suspend fun ask(text: String) = router.handle(stubContext, Utterance(text))
        assertTrue(ask("Daily briefing").spoken.startsWith("Unlock"))
        assertEquals(0, reads)
        locked = false
        assertTrue(ask("Daily briefing").spoken.startsWith("Unlock"))
        assertEquals(1, reads)
        locked = false
        restricted = true
        val result = ask("Daily briefing with weather")
        assertNull(result.pending)
        assertTrue(result.keyPoints.isEmpty())
        assertTrue(!result.spoken.contains("Hidden"))
        assertTrue(ask("Plan my day").keyPoints.isEmpty())
        assertEquals(1, reads)
    }

    @Test fun greeting_is_not_a_brief_and_overdue_is_not_upcoming() = runTest {
        val rows = TestReminderDao()
        rows.insert(ReminderEntity(text = "Past", triggerAt = 500L))
        rows.insert(ReminderEntity(text = "Due now", triggerAt = 1_000L))
        rows.insert(ReminderEntity(text = "Future", triggerAt = 2_000L))
        val brief = BriefingSkill(rows, notes, lists, weatherFixture(mutableListOf()),
            locked = { false }, countNotifications = { 0 }, nowMillis = { 1_000L }) { "" }
        val router = SkillRouter(listOf(GreetingSkill(enabled = { it != "timer" }), brief))
        val help = router.handle(stubContext, Utterance("What can you do?"))
        assertTrue(help.spoken.contains("shopping list"))
        assertTrue(!help.spoken.contains("timer"))
        assertTrue(GreetingSkill().match(Utterance("What can you do about rain?")) == null)
        val hello = router.handle(stubContext, Utterance("Good morning!"))
        assertTrue(hello.spoken.startsWith("Good morning"))
        assertTrue(hello.keyPoints.isEmpty())
        val report = router.handle(stubContext, Utterance("Daily briefing"))
        assertTrue(report.spoken.contains("2 overdue reminders."))
        assertTrue(report.spoken.contains("1 upcoming reminder: Future"))
        val routine = RoutineSkill(StepSkill("timer", "unused"), StepSkill("device", "Unmuted."), rows, nowMillis = { 1_000L })
        val morning = Utterance("Start my day")
        val summary = routine.run(stubContext, morning, checkNotNull(routine.match(morning)))
        assertTrue(summary.spoken.contains("Future"))
        assertTrue(!summary.spoken.contains("Past"))
    }

    @Test fun missing_city_keeps_the_weather_turn_local_until_approval_and_respects_revocation() = runTest {
        val calls = mutableListOf<String>()
        var enabled = true
        val weather = WeatherSkill(
            geocode = { city -> calls += city; null },
            forecast = { error("No place was found") },
            lookupsEnabled = { enabled }, homeCity = { "" },
        )
        val router = SkillRouter(listOf(weather), offlineAnswer = { _, _ -> error("Unexpected model") })
        val request = Utterance("Can you tell me the weather today?")
        for (name in listOf("Hyderabad", "Set my city as Hyderabad", "In New York")) {
            val cityPrompt = router.handle(stubContext, request)
            val prompt = router.handle(stubContext, Utterance(name), checkNotNull(cityPrompt.pending))
            assertTrue(prompt.display.contains("Open-Meteo"))
            assertTrue(prompt.display.contains(if (name == "In New York") "new york" else "hyderabad"))
            assertTrue(calls.isEmpty())
            val rejected = router.handle(stubContext, Utterance("no"), checkNotNull(prompt.pending))
            assertNull(rejected.pending)
        }
        val cityPrompt = router.handle(stubContext, request)
        val prompt = router.handle(stubContext, Utterance("Hyderabad"), checkNotNull(cityPrompt.pending))
        enabled = false
        assertTrue(router.handle(stubContext, Utterance("yes"), checkNotNull(prompt.pending)).spoken.contains("off"))
        assertNull(router.handle(stubContext, request).pending)
        assertTrue(calls.isEmpty())
        enabled = true
        val fresh = router.handle(stubContext, request)
        val approval = router.handle(stubContext, Utterance("Hyderabad"), checkNotNull(fresh.pending))
        assertTrue(calls.isEmpty())
        router.handle(stubContext, Utterance("yes"), checkNotNull(approval.pending))
        assertEquals(listOf("hyderabad"), calls)
    }

    @Test fun briefing_only_sends_the_city_after_explicit_approval_and_rechecks_settings() = runTest {
        var enabled = true
        val requests = mutableListOf<String?>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests += chain.request().url.queryParameter("name")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
                .message("OK").body("""{"results":[]}""".toResponseBody()).build()
        }.build()
        val weather = WeatherSkill(OpenMeteoClient(client), { enabled }, { "Pune" })
        val briefing = BriefingSkill(reminders, notes, lists, weather, locked = { false }, countNotifications = { 2 }) { "Pune" }
        val router = SkillRouter(listOf(briefing, weather))
        val local = router.handle(stubContext, Utterance("Daily briefing"))
        assertNull(local.pending)
        assertTrue(local.keyPoints.contains("2 active notifications waiting."))
        val request = Utterance("Daily briefing with weather")
        val first = router.handle(stubContext, request)
        assertTrue(first.display.contains("Open-Meteo") && first.display.contains("Pune"))
        router.handle(stubContext, Utterance("yes", InputOrigin.EXTERNAL_CONTENT), checkNotNull(first.pending))
        enabled = false
        router.handle(stubContext, Utterance("yes"), first.pending)
        assertTrue(requests.isEmpty())
        enabled = true
        val retry = router.handle(stubContext, request)
        router.handle(stubContext, Utterance("yes"), checkNotNull(retry.pending))
        assertEquals(listOf("Pune"), requests)
    }

    @Test fun tomorrow_does_not_relabel_todays_forecast_if_second_day_is_missing() = runTest {
        val calls = mutableListOf<String>()
        val weather = weatherFixture(calls, tomorrow = null)
        val router = SkillRouter(listOf(weather))
        val request = Utterance("Weather in Fixture City tomorrow")
        val prompt = router.handle(stubContext, request)
        assertTrue(calls.isEmpty())
        val result = router.handle(stubContext, Utterance("yes"), checkNotNull(prompt.pending))
        assertEquals(listOf("geocode:fixture city", "forecast:Fixture City"), calls)
        assertTrue(result.spoken.contains("don't have a forecast for tomorrow"))
        assertTrue(!result.spoken.contains("31") && !result.spoken.contains("27"))
    }

    @Test fun briefing_can_neither_offer_nor_run_weather_when_the_tool_is_disabled() = runTest {
        var toolEnabled = false
        val calls = mutableListOf<String>()
        val weather = weatherFixture(calls, toolEnabled = { toolEnabled })
        val briefing = BriefingSkill(reminders, notes, lists, weather, locked = { false }, countNotifications = { 0 }) { "Fixture City" }
        val router = SkillRouter(listOf(briefing))
        val request = Utterance("Daily briefing with weather")

        val blocked = router.handle(stubContext, request)
        assertNull(blocked.pending)
        assertTrue(blocked.spoken.contains("Weather is turned off"))
        assertTrue(blocked.keyPoints.any { it.contains("shopping list") })
        assertTrue(calls.isEmpty())

        toolEnabled = true
        val prompt = router.handle(stubContext, request)
        assertTrue(prompt.display.contains("Open-Meteo") && prompt.display.contains("Fixture City"))
        assertTrue(calls.isEmpty())
        toolEnabled = false
        val revoked = router.handle(stubContext, Utterance("yes"), checkNotNull(prompt.pending))
        assertTrue(revoked.spoken.contains("Weather is turned off"))
        assertTrue(revoked.keyPoints.any { it.contains("shopping list") })
        assertTrue(calls.isEmpty())

        toolEnabled = true
        val fresh = router.handle(stubContext, request)
        val approved = router.handle(stubContext, Utterance("yes"), checkNotNull(fresh.pending))
        assertEquals(listOf("geocode:Fixture City", "forecast:Fixture City"), calls)
        assertTrue(approved.keyPoints.any { it.contains("27 degrees") })
    }

    @Test fun revocation_during_geocoding_does_not_send_coordinates_for_the_forecast() = runTest {
        var enabled = true
        val calls = mutableListOf<String>()
        val weather = weatherFixture(calls, toolEnabled = { enabled }, onGeocode = { enabled = false })
        val router = SkillRouter(listOf(weather))
        val prompt = router.handle(stubContext, Utterance("weather"))
        val blocked = router.handle(stubContext, Utterance("yes"), checkNotNull(prompt.pending))
        assertEquals(listOf("geocode:Fixture City"), calls)
        assertTrue(blocked.spoken.contains("Weather is turned off"))
    }

    @Test fun explicit_tomorrow_uses_only_the_second_day() = runTest {
        val calls = mutableListOf<String>()
        val weather = weatherFixture(calls)
        val router = SkillRouter(listOf(weather))
        val prompt = router.handle(stubContext, Utterance("Weather tomorrow"))
        val result = router.handle(stubContext, Utterance("yes"), checkNotNull(prompt.pending))
        assertTrue(result.spoken.contains("Tomorrow in Fixture City"))
        assertTrue(result.spoken.contains("high 17") && !result.spoken.contains("high 31"))
    }

    private fun weatherFixture(
        calls: MutableList<String>,
        tomorrow: OpenMeteoClient.Day? = OpenMeteoClient.Day(17.0, 11.0, 70, 61),
        toolEnabled: suspend () -> Boolean = { true },
        onGeocode: () -> Unit = {},
    ) = WeatherSkill(
        geocode = { city ->
            calls += "geocode:$city"
            onGeocode()
            OpenMeteoClient.Place("Fixture City", 1.0, 2.0)
        },
        forecast = { place ->
            calls += "forecast:${place.name}"
            OpenMeteoClient.Weather(
                place, OpenMeteoClient.Current(27.0, 27.0, 60, 0),
                OpenMeteoClient.Day(31.0, 21.0, 10, 0), tomorrow,
            )
        },
        lookupsEnabled = { true },
        homeCity = { "Fixture City" },
        toolEnabled = toolEnabled,
    )

    @Test fun routines_use_the_real_slots_and_report_failed_steps() = runTest {
        val calls = mutableListOf<Map<String, String>>()
        val timer = fakeSkill(TimerSkill(), calls, "Clock unavailable.")
        val device = fakeSkill(DeviceSkill(), calls, "Device step failed.")
        val router = SkillRouter(listOf(RoutineSkill(timer, device, reminders)))
        val invalid = router.handle(stubContext, Utterance("Focus mode for forty days"))
        assertTrue(invalid.spoken.contains("between one minute and four hours"))
        assertTrue(calls.isEmpty())
        val focus = router.handle(stubContext, Utterance("Pomodoro for 1.5 minutes"))
        assertEquals(listOf("Clock unavailable.", "Device step failed."), focus.keyPoints)
        assertEquals("90", calls[0]["seconds"])
        assertEquals("VOLUME_MUTE", calls[1]["action"])
        val bedtime = router.handle(stubContext, Utterance("Bedtime"))
        assertEquals("FLASHLIGHT_OFF", calls.last()["action"])
        assertTrue(bedtime.keyPoints.contains("Device step failed."))
    }

    @Test fun conversions_handle_temperature_pairs_and_reject_ambiguous_decimal_input() = runTest {
        val router = SkillRouter(listOf(UnitConvertSkill()))
        suspend fun response(text: String) = router.handle(stubContext, Utterance(text)).spoken
        assertEquals("32 fahrenheit is 273.15 kelvin.", response("Convert 32°F to kelvin"))
        assertEquals("5 kilometers is 3.11 miles.", response("Convert 5 kilometers to miles"))
        assertTrue(response("Convert 1,5 kilograms to pounds").startsWith("Try a conversion"))
        assertTrue(response("Convert 2 kilograms to kilometers").startsWith("I can't convert"))
    }

    private fun fakeSkill(real: Skill, calls: MutableList<Map<String, String>>, result: String) = object : Skill by real {
        override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
            calls += match.slots
            return AssistantResponse(result)
        }
    }

    private val reminders = object : ReminderDao {
        override suspend fun pending(): List<ReminderEntity> = emptyList()
        override fun observeAll(): kotlinx.coroutines.flow.Flow<List<ReminderEntity>> = kotlinx.coroutines.flow.flowOf(emptyList())
        override suspend fun all(): List<ReminderEntity> = emptyList()
        override suspend fun between(start: Long, end: Long): List<ReminderEntity> = error("Unexpected read")
        override suspend fun insert(reminder: ReminderEntity): Long = error("Unexpected write")
        override suspend fun byId(id: Long): ReminderEntity? = error("Unexpected read")
        override fun observeById(id: Long): kotlinx.coroutines.flow.Flow<ReminderEntity?> = error("Unexpected observation")
        override suspend fun claimDelivery(id: Long, triggerAt: Long, now: Long): Int = error("Unexpected delivery")
        override suspend fun recordNotification(id: Long, attempt: Long, sent: Boolean): Int = error("Unexpected delivery")
        override suspend fun movePending(id: Long, oldTime: Long, title: String, newTime: Long): Int = error("Unexpected move")
        override suspend fun postpone(id: Long, oldTime: Long, newTime: Long): Int = error("Unexpected postpone")
        override suspend fun close(id: Long, triggerAt: Long): Int = error("Unexpected close")
        override suspend fun markFired(id: Long): Int = error("Unexpected write")
        override suspend fun delete(id: Long): Int = error("Unexpected write")
        override suspend fun deleteUnchanged(id: Long, time: Long, fired: Boolean, title: String): Int =
            if (byId(id)?.let { it.triggerAt == time && it.fired == fired && it.text == title } == true) delete(id) else 0
        override suspend fun deleteAll(): Int = error("Unexpected write")
    }

    private val notes = object : NoteDao {
        override suspend fun count(): Int = 1
        override suspend fun insert(note: NoteEntity): Long = error("Unexpected write")
        override suspend fun latest(limit: Int): List<NoteEntity> = error("Unexpected read")
        override suspend fun deleteLast(): Int = error("Unexpected write")
        override suspend fun deleteById(id: Long): Int = error("Unexpected write")
    }

    private val lists = object : ListItemDao {
        override suspend fun all(): List<ListItemEntity> = listOf(ListItemEntity(listName = "shopping", text = "Milk"))
        override suspend fun items(listName: String): List<ListItemEntity> = listOf(ListItemEntity(listName = listName, text = "Milk"))
        override suspend fun insert(item: ListItemEntity): Long = error("Unexpected write")
        override suspend fun removeItem(listName: String, text: String): Int = error("Unexpected write")
        override suspend fun clear(listName: String): Int = error("Unexpected write")
        override suspend fun setDone(id: Long, done: Boolean): Int = error("Unexpected write")
    }
}
