package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.data.PersonalMemoryStore
import com.example.myassistant.data.testLocalFileCipher
import com.example.myassistant.nlu.NavigationParser
import java.time.LocalDateTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DailyDriverTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun time_and_date_queries_resolve_offline_without_colliding_with_reminders() = runTest {
        val fixedNow = LocalDateTime.of(2026, 12, 6, 9, 30)
        val skill = TimeDateSkill { fixedNow }
        val router = SkillRouter(listOf(skill))

        val timeReply = router.handle(stubContext, Utterance("What time is it?"))
        assertTrue(timeReply.spoken.contains("9:30"))

        val dateReply = router.handle(stubContext, Utterance("What's today's date?"))
        assertTrue(dateReply.spoken.contains("2026"))

        val dayReply = router.handle(stubContext, Utterance("What day is it today?"))
        assertTrue(dayReply.spoken.contains("Sunday"))

        assertNull(skill.match(Utterance("What time is my reminder?")))
        assertNull(skill.match(Utterance("Set an alarm for 7 am")))
        assertNull(skill.match(Utterance("Weather today")))
    }

    @Test
    fun memory_learner_captures_daily_driver_and_commute_facts_safely() = runTest {
        val store = PersonalMemoryStore(temp.newFolder(), testLocalFileCipher)
        val learner = MemoryLearner(store, allowLearning = { true })

        assertTrue(learner.learnFromUserMessage("My office is at HITEC City, Hyderabad."))
        assertTrue(learner.learnFromUserMessage("I commute by car every weekday."))
        assertTrue(learner.learnFromUserMessage("I drive a Honda City."))
        assertTrue(learner.learnFromUserMessage("I usually wake up at 6:30 AM."))
        assertTrue(learner.learnFromUserMessage("I'm allergic to peanuts."))
        assertTrue(learner.learnFromUserMessage("My wife's name is Priya."))
        assertFalse(learner.learnFromUserMessage("My api key is secret12345."))

        val saved = store.all()
        assertTrue(saved.any { it.contains("HITEC City") })
        assertTrue(saved.any { it.contains("car") })
        assertTrue(saved.any { it.contains("Honda City") })
        assertTrue(saved.any { it.contains("6:30 AM") })
        assertTrue(saved.any { it.contains("peanuts") })
        assertTrue(saved.any { it.contains("Priya") })
        assertFalse(saved.any { it.contains("secret12345") })
    }

    @Test
    fun offline_answer_detects_daily_driving_live_queries() {
        assertEquals(KnowledgeNeed.LIVE, KnowledgeNeed.detect("what is the petrol price today"))
        assertEquals(KnowledgeNeed.LIVE, KnowledgeNeed.detect("is there any road closure near me"))
        assertEquals(KnowledgeNeed.LIVE, KnowledgeNeed.detect("is it raining in hyderabad"))
        assertEquals(KnowledgeNeed.LOCAL, KnowledgeNeed.detect("help me plan my weekend drive"))
    }

    @Test
    fun daily_driver_golden_dataset_routes_without_ties() = runTest {
        val source = checkNotNull(javaClass.getResourceAsStream("/daily-driver-golden.json"))
        val cases = JSONArray(source.bufferedReader().use { it.readText() })
        assertTrue(cases.length() >= 10)

        for (i in 0 until cases.length()) {
            val item = cases.getJSONObject(i)
            val id = item.getString("id")
            val route = item.getString("route")
            val modelOutput = item.opt("model")?.takeUnless { it == org.json.JSONObject.NULL }?.toString() ?: ""
            val env = DailyEnv(modelOutput)
            val reply = env.router.handle(stubContext, Utterance(item.getString("input")))

            if (route == "fast") {
                assertEquals(id, 0, env.prompts.size)
            } else {
                assertFalse(id, env.prompts.isEmpty())
                assertTrue(id, env.prompts.first().contains("commute home"))
            }
            if (route == "ask") {
                assertNotNull(id, reply.pending)
                assertTrue(id, env.calls.isEmpty())
            }
            if (item.has("reply")) {
                env.router.handle(stubContext, Utterance(item.getString("reply")), checkNotNull(reply.pending))
            }
            assertEquals(id, listOf(item.getString("handler")), env.calls)
        }
    }

    private class DailyEnv(response: String) {
        val calls = mutableListOf<String>()
        val prompts = mutableListOf<String>()

        private val llm = object : LlmEngine {
            override val isLoaded = true
            override suspend fun generate(prompt: String, maxTokens: Int): String {
                prompts += prompt
                return response
            }
            override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flowOf(response)
            override suspend fun load() {}
            override fun unload() {}
        }

        private fun stubSkill(id: String, matcher: (Utterance) -> Match?): Skill = object : Skill {
            override val id = id
            override fun match(utterance: Utterance) = matcher(utterance)
            override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
                calls += id
                return AssistantResponse("ok:$id")
            }
        }

        private val timeDate = TimeDateSkill { LocalDateTime.of(2026, 12, 6, 9, 30) }
        private val wrappedTimeDate = object : Skill by timeDate {
            override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
                calls += id
                return timeDate.run(ctx, utterance, match)
            }
        }
        private val navigate = stubSkill("navigate") { u ->
            NavigationParser.command(u.raw)?.let { Match(1f, mapOf("destination" to it.destination)) }
        }
        private val routineDelegate = RoutineSkill(
            timerSkill = stubSkill("timer") { null },
            deviceSkill = stubSkill("device") { null },
            reminderDao = TestReminderDao(),
        )
        private val routine = stubSkill("routine") { routineDelegate.match(it) }
        private val calendar = stubSkill("create_calendar_event") { u ->
            if (u.text.contains("calendar today")) Match(1f, mapOf("agenda" to "today")) else null
        }

        private val skills = listOf(wrappedTimeDate, navigate, routine, calendar)
        private val fallback = LocalIntentFallback(
            llm = llm,
            timer = stubSkill("timer") { null },
            reminder = stubSkill("reminder") { null },
            additionalTools = listOf(phoneSkillDelegation(skills)),
        )
        val router = SkillRouter(skills, localFallback = fallback::handle)
    }
}
