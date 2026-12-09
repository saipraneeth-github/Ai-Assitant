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
    @Test fun briefing_only_sends_the_city_after_explicit_approval_and_rechecks_settings() = runTest {
        var enabled = true
        val requests = mutableListOf<String?>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests += chain.request().url.queryParameter("name")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
                .message("OK").body("""{"results":[]}""".toResponseBody()).build()
        }.build()
        val weather = WeatherSkill(OpenMeteoClient(client), { enabled }, { "Pune" })
        val briefing = BriefingSkill(reminders, notes, lists, weather, countNotifications = { 2 }) { "Pune" }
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
        override suspend fun claimDelivery(id: Long, triggerAt: Long): Int = error("Unexpected delivery")
        override suspend fun postpone(id: Long, oldTime: Long, newTime: Long): Int = error("Unexpected postpone")
        override suspend fun close(id: Long, triggerAt: Long): Int = error("Unexpected close")
        override suspend fun markFired(id: Long): Int = error("Unexpected write")
        override suspend fun delete(id: Long): Int = error("Unexpected write")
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
