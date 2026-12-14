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
import com.example.myassistant.data.ToolPolicyDao
import com.example.myassistant.data.ToolPolicyEntity
import com.example.myassistant.web.SearchCache
import com.example.myassistant.web.SearchResult
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
                "fast", "direct_ask", "blocked", "multi", "external", "external_reply" ->
                    assertEquals(id, 0, environment.model.prompts.size)
                else -> assertFalse(id, environment.model.prompts.isEmpty())
            }
            if (route in setOf("ask", "direct_ask", "clarify", "followup")) {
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
    fun a_valid_json_timer_with_a_fabricated_duration_is_revised_before_dispatch() = runTest {
        val env = Environment(
            """{"intent":"set_timer","duration":"one hour"}""",
            """{"intent":"set_timer","duration":"five minutes"}""",
        )
        env.router.handle(stubContext, Utterance("Give me five minutes to stretch"))
        assertEquals(listOf("timer"), env.calls)
        assertEquals(2, env.model.prompts.size)
        assertTrue(env.model.prompts.last().contains("Validation retry"))
        assertFalse(env.model.prompts.last().contains("one hour"))
    }

    @Test
    fun a_revised_message_still_requires_confirmation() = runTest {
        val env = Environment(
            """{"intent":"send_sms_draft","recipient":"Sam","body":"Wrong message"}""",
            """{"intent":"send_sms_draft","recipient":"Sam","body":"Running late"}""",
        )
        val response = env.router.handle(stubContext, Utterance("Tell Sam Running late"))
        assertEquals(2, env.model.prompts.size)
        assertTrue(env.calls.isEmpty())
        env.router.handle(stubContext, Utterance("no"), checkNotNull(response.pending))
        assertTrue(env.calls.isEmpty())
    }

    @Test
    fun explicit_decline_ends_refinement_without_another_model_call() = runTest {
        val env = Environment("""{"intent":"none"}""")
        val response = env.router.handle(stubContext, Utterance("Give me five minutes to stretch"))
        assertEquals("unmatched", response.spoken)
        assertEquals(1, env.model.prompts.size)
        assertTrue(env.calls.isEmpty())
    }

    @Test
    fun grounded_note_uses_complete_raw_text_without_a_model_even_after_a_previous_action() = runTest {
        val env = Environment("""{"intent":"set_timer","duration":"five minutes"}""")
        env.router.handle(stubContext, Utterance("Give me five minutes to stretch"))
        val note = "Actually, buy  AA batteries, not AAA!"
        env.router.handle(stubContext, Utterance("Could you jot down $note"))
        assertEquals(listOf("timer", "note"), env.calls)
        assertEquals(listOf(note), env.noteBodies)
        assertEquals(1, env.model.prompts.size)
    }

    @Test
    fun note_tool_rejects_fabricated_partial_lowercased_and_non_command_inputs() = runTest {
        val env = Environment()
        val request = "Could you jot down Buy batteries and tape"
        suspend fun propose(raw: String, body: String) = env.propose(raw, JSONObject().put("intent", "add_note").put("text", body))
        assertNull(propose(request, "Buy batteries"))
        assertNull(propose(request, "buy batteries and tape"))
        assertNull(propose(request, "Buy a laptop"))
        assertNull(propose("Do not jot down Buy batteries and tape", "Buy batteries and tape"))
        assertNull(propose("Example: jot down Buy batteries and tape", "Buy batteries and tape"))
        assertNull(propose("Jot down Buy batteries and remind me tomorrow", "Buy batteries and remind me tomorrow"))
        assertTrue(env.calls.isEmpty())
        assertNotNull(propose(request, "Buy batteries and tape"))
        assertEquals(listOf("Buy batteries and tape"), env.noteBodies)
    }

    @Test
    fun grounded_notes_honor_disabled_and_ask_first_policy() = runTest {
        val policies = ToolPolicyStore(NotePolicyDao())
        val env = Environment(policies = policies)
        val request = Utterance("Jot down Buy batteries")
        policies.set("add_note", ToolPermission.DISABLED)
        assertEquals("unmatched", env.router.handle(stubContext, request).spoken)
        assertTrue(env.calls.isEmpty())

        policies.set("add_note", ToolPermission.ASK_FIRST)
        val review = env.router.handle(stubContext, request)
        assertTrue(review.spoken.contains("Buy batteries"))
        assertTrue(env.calls.isEmpty())
        env.router.handle(stubContext, Utterance("yes"), checkNotNull(review.pending))
        assertEquals(listOf("Buy batteries"), env.noteBodies)
        assertTrue(env.model.prompts.isEmpty())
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

    private class Environment(vararg outputs: String, policies: ToolPolicyStore? = null) {
        val calls = mutableListOf<String>()
        val noteBodies = mutableListOf<String>()
        val model = ScriptedModel(outputs.toList())
        private val timer = recording("timer", TimerSkill()::match)
        private val reminder = recording("reminder")
        private val notes = recording("note")
        private val sms = recording("sms")
        private val web = WebSkill(
            lookupsEnabled = { true },
            isOnline = { true },
            providers = { listOf(LookupProvider("Test Search") {
                calls += "web"
                SearchResult("Web search result", emptyList(), emptyList())
            }) },
            cache = SearchCache(),
        )
        private val local = LocalIntentFallback(
            model, timer, reminder,
            nowMillis = { LocalDate.of(2027, 1, 20).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() },
            additionalTools = additionalAssistantTools(notes, sms),
            policies = policies,
        )
        val router = SkillRouter(listOf(timer, web), localFallback = local::handle, noMatch = { _, _ -> AssistantResponse("unmatched") })

        suspend fun propose(raw: String, proposal: JSONObject): AssistantResponse? {
            val registry = LocalToolRegistry(*additionalAssistantTools(notes, sms).toTypedArray())
            return registry.dispatch(proposal.toString(), stubContext, Utterance(raw), raw)
        }

        private fun recording(name: String, match: (Utterance) -> Match? = { null }): Skill = object : Skill {
            override val id = name
            override fun match(utterance: Utterance) = match.invoke(utterance)
            override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
                calls += name
                if (name == "note") noteBodies += match.slots.getValue("text")
                return AssistantResponse(name)
            }
        }
    }

    private class NotePolicyDao : ToolPolicyDao {
        private val rows = mutableMapOf<String, ToolPolicyEntity>()
        override suspend fun upsert(policy: ToolPolicyEntity) { rows[policy.toolName] = policy }
        override suspend fun byName(toolName: String): ToolPolicyEntity? = rows[toolName]
        override suspend fun all(): List<ToolPolicyEntity> = rows.values.toList()
        override fun observeAll(): Flow<List<ToolPolicyEntity>> = flowOf(rows.values.toList())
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
