package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolGoldenTest {
    @Test
    fun golden_commands_preserve_routes_and_confirmation() = runTest {
        val source = checkNotNull(javaClass.getResourceAsStream("/tool-golden.json"))
        val cases = JSONArray(source.bufferedReader().use { it.readText() })
        assertEquals(20, cases.length())
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val id = case.getString("id")
            val route = case.getString("route")
            val environment = Environment(case.opt("model")?.toString() ?: "")
            val external = route in setOf("external", "external_reply")
            val response = environment.router.handle(
                stubContext,
                Utterance(case.getString("input"), if (external) InputOrigin.EXTERNAL_CONTENT else InputOrigin.DIRECT_USER),
                if (route == "external_reply") Confirm(onYes = { error("external text approved an action") }) else null,
            )
            when (route) {
                "fast", "blocked", "multi", "external", "external_reply" -> assertEquals(id, 0, environment.model.prompts.size)
                else -> assertFalse(id, environment.model.prompts.isEmpty())
            }
            if (route in setOf("ask", "clarify", "followup")) {
                assertNotNull(id, response.pending)
                assertTrue(id, environment.calls.isEmpty())
            }
            if (case.has("reply")) {
                environment.router.handle(stubContext, Utterance(case.getString("reply")), checkNotNull(response.pending))
            }
            if (route == "none") assertEquals(id, "unmatched", response.spoken)
            val expected = if (case.isNull("handler")) emptyList() else listOf(case.getString("handler"))
            assertEquals(id, expected, environment.calls)
            assertTrue(id, environment.model.prompts.size <= 2)
        }
    }

    @Test
    fun malformed_output_can_retry_once_and_execute_only_the_valid_proposal() = runTest {
        val env = Environment("unfinished {", """{"intent":"set_timer","duration":"five minutes"}""")
        env.router.handle(stubContext, Utterance("Give me five minutes to stretch"))
        assertEquals(listOf("timer"), env.calls)
        assertEquals(2, env.model.prompts.size)
        assertTrue(env.model.prompts.last().contains("Format retry"))
    }

    @Test
    fun registry_excludes_disabled_and_unselected_tools() = runTest {
        fun tool(name: String, permission: ToolPermission = ToolPermission.AUTO_RUN) = LocalTool(
            name, "Example", emptyMap(), decode = { Unit }, permission = permission,
            keywords = setOf(name), handler = { _, _, _, _ -> AssistantResponse(name) },
        )
        val registry = LocalToolRegistry(*Array(7) { tool("tool$it") }, tool("disabled", ToolPermission.DISABLED))
        val selected = registry.select("tool6 disabled").map { it.name }.toSet()
        assertEquals(6, selected.size)
        assertTrue("tool6" in selected)
        assertFalse("disabled" in selected)
        val input = Utterance("tool6 disabled")
        for (name in setOf("disabled", "tool5")) {
            assertEquals(null, registry.prepare("""{"intent":"$name"}""", stubContext, input, input.text, selected))
        }
    }

    private class Environment(vararg outputs: String) {
        val calls = mutableListOf<String>()
        val model = ScriptedModel(outputs.toList())
        private val timer = recording("timer", TimerSkill()::match)
        private val reminder = recording("reminder")
        private val notes = recording("note")
        private val sms = recording("sms")
        private val web = recording("web")
        private val local = LocalIntentFallback(
            model, timer, reminder,
            nowMillis = { LocalDate.of(2027, 1, 20).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() },
            additionalTools = additionalAssistantTools(notes, sms, web),
        )
        val router = SkillRouter(listOf(timer), localFallback = local::handle, noMatch = { _, _ -> AssistantResponse("unmatched") })

        private fun recording(name: String, match: (Utterance) -> Match? = { null }): Skill = object : Skill {
            override val id = name
            override fun match(utterance: Utterance) = match.invoke(utterance)
            override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
                calls += name
                return AssistantResponse(name)
            }
        }
    }

    private class ScriptedModel(private val responses: List<String>) : LlmEngine {
        val prompts = mutableListOf<String>()
        override val isLoaded = true
        override suspend fun load() = Unit
        override fun unload() = Unit
        override fun generateStream(prompt: String, maxTokens: Int): Flow<String> {
            prompts += prompt
            return flowOf(responses[(prompts.size - 1).coerceAtMost(responses.lastIndex)])
        }
    }
}
