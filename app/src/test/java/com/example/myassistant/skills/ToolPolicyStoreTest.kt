package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Match
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.data.ToolPolicyDao
import com.example.myassistant.data.ToolPolicyEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolPolicyStoreTest {
    @Test fun disabling_parent_blocks_clear_even_after_prompt() = runTest {
        for (id in listOf("memory", "list")) {
            val store = ToolPolicyStore(FakePolicyDao())
            var writes = 0
            val skill = guarded(id, store) {
                AssistantResponse("Confirm?", pending = Confirm(onYes = { writes++; AssistantResponse("Done") }))
            }
            suspend fun start() = skill.run(stubContext, Utterance("clear"), Match(1f, mapOf("op" to "clear")))
            val approval = checkNotNull(start().pending)
            store.set(id, ToolPermission.DISABLED)
            assertTrue(approval.onReply(Utterance("yes")).spoken.contains("turned off"))
            assertTrue(start().spoken.contains("turned off"))
            assertEquals(0, writes)
        }
    }
    @Test fun reminder_changes_recheck_policy_when_confirmed() = runTest {
        val store = ToolPolicyStore(FakePolicyDao())
        val dao = TestReminderDao()
        dao.insert(com.example.myassistant.data.ReminderEntity(text = "example", triggerAt = 123L))
        val skill = ReminderStatusSkill(dao)
        val router = com.example.myassistant.core.SkillRouter(
            listOf(PolicyEnforcedSkill(skill, store)),
            onDirectTurnStarted = skill::beginTurn,
        )
        router.handle(stubContext, Utterance("show my reminders"))
        val prompt = router.handle(stubContext, Utterance("cancel it"))
        assertTrue(prompt.pending is Confirm)
        store.set("reminder", ToolPermission.DISABLED)
        val result = prompt.pending!!.onReply(Utterance("yes"))
        assertTrue(result.spoken.contains("turned off"))
        assertEquals(1, dao.all().size)
    }

    @Test fun safety_floor_clamps_auto_run_to_ask_first() {
        for (tool in ToolPolicyStore.SAFETY_FLOOR) {
            assertEquals(ToolPermission.ASK_FIRST, ToolPolicyStore.clamp(tool, ToolPermission.AUTO_RUN))
            assertEquals(ToolPermission.DISABLED, ToolPolicyStore.clamp(tool, ToolPermission.DISABLED))
        }
        assertEquals(ToolPermission.AUTO_RUN, ToolPolicyStore.clamp("note", ToolPermission.AUTO_RUN))
    }

    @Test fun search_must_not_bypass_individual_tool_approvals() = runTest {
        val store = ToolPolicyStore(FakePolicyDao())
        store.set("note", ToolPermission.DISABLED)
        store.set("list", ToolPermission.ASK_FIRST)
        assertEquals(setOf("Document", "Place"), store.searchableSources(implicit = true))
        assertTrue("memory" !in store.searchableSources(implicit = false))
        store.set("memory", ToolPermission.AUTO_RUN)
        assertTrue("memory" in store.searchableSources(implicit = false))
        store.set("personal_search", ToolPermission.ASK_FIRST)
        assertTrue(store.searchableSources(implicit = true).isEmpty())
    }

    @Test fun persisted_call_override_cannot_become_auto_run() = runTest {
        val dao = FakePolicyDao()
        val store = ToolPolicyStore(dao)
        store.set("call", ToolPermission.AUTO_RUN)
        assertEquals("ASK_FIRST", dao.byName("call")?.policy)
        assertEquals(ToolPermission.ASK_FIRST, store.effective("call", ToolPermission.AUTO_RUN))
        store.set("call", ToolPermission.DISABLED)
        assertEquals(ToolPermission.DISABLED, store.effective("call", ToolPermission.ASK_FIRST))
    }

    @Test fun registry_asks_before_a_safety_floor_tool_even_if_default_is_auto() = runTest {
        var ran = false
        val tool = LocalTool(
            name = "call",
            description = "Place a call.",
            slots = emptyMap(),
            decode = { Unit },
            permission = ToolPermission.AUTO_RUN,
            handler = { _, _, _, _ -> ran = true; AssistantResponse("called") },
        )
        val registry = LocalToolRegistry(tool, policies = ToolPolicyStore(FakePolicyDao()))
        val action = registry.prepare("""{"intent":"call"}""", stubContext, Utterance("call"), "call", setOf("call"))
        val response = checkNotNull(action).invoke()
        assertTrue(response?.pending is Confirm)
        assertEquals(false, ran)
        assertNull(registry.prepare("""{"intent":"call"}""", stubContext, Utterance("call"), "call", emptySet()))
    }

    @Test fun disabling_a_self_confirming_tool_blocks_yes_but_preserves_preview_cancel_and_retry() = runTest {
        val store = ToolPolicyStore(FakePolicyDao())
        var ran = 0
        val skill = guarded("whatsapp_reply", store) {
            AssistantResponse("Approve fixture?", display = "Exact fixture preview", pending = Confirm(onYes = {
                ran++
                AssistantResponse("Submitted to fake sink")
            }, onNo = AssistantResponse("Not sent")))
        }
        suspend fun start() = skill.run(stubContext, Utterance("fixture"), Match(1f))
        val first = start()
        assertEquals("Exact fixture preview", first.display)
        assertTrue(first.pending is Confirm)
        val clarification = checkNotNull(first.pending).onReply(Utterance("maybe"))
        assertTrue(clarification.pending is Confirm)
        store.set("whatsapp_reply", ToolPermission.DISABLED)
        assertEquals("That tool is turned off in Settings.", checkNotNull(clarification.pending).onReply(Utterance("yes")).spoken)
        assertEquals("Not sent", checkNotNull(first.pending).onReply(Utterance("no")).spoken)
        assertEquals(0, ran)
        store.set("whatsapp_reply", ToolPermission.ASK_FIRST)
        assertEquals("Submitted to fake sink", checkNotNull(start().pending).onReply(Utterance("yes")).spoken)
        assertEquals(1, ran)
    }

    @Test fun disabling_a_tool_after_approval_blocks_a_pending_runtime_permission_callback() = runTest {
        val store = ToolPolicyStore(FakePolicyDao())
        var calls = 0
        val skill = guarded("call", store) {
            AssistantResponse("Approve fixture?", pending = Confirm(onYes = {
                AssistantResponse("Grant permission", needsPermission = "fixture.permission", afterPermissionGranted = {
                    calls++
                    AssistantResponse("Called only the fake sink")
                })
            }))
        }
        suspend fun requestPermission(): AssistantResponse {
            val first = skill.run(stubContext, Utterance("fixture"), Match(1f))
            return checkNotNull(first.pending).onReply(Utterance("yes"))
        }
        val pending = requestPermission()
        assertEquals("fixture.permission", pending.needsPermission)
        store.set("call", ToolPermission.DISABLED)
        assertEquals("That tool is turned off in Settings.", checkNotNull(pending.afterPermissionGranted).invoke().spoken)
        assertEquals(0, calls)
        store.set("call", ToolPermission.ASK_FIRST)
        assertEquals("Called only the fake sink", checkNotNull(requestPermission().afterPermissionGranted).invoke().spoken)
        assertEquals(1, calls)
    }

    @Test fun disabling_during_a_nested_continuation_or_generic_prompt_never_runs_delegate() = runTest {
        val store = ToolPolicyStore(FakePolicyDao())
        var steps = 0
        val skill = guarded("sms", store) {
            AssistantResponse("Who?", pending = object : PendingAction {
                override suspend fun onReply(reply: Utterance): AssistantResponse {
                    steps++
                    return AssistantResponse("Exact message?", pending = Confirm(onYes = {
                        steps++
                        AssistantResponse("Submitted to fake sink")
                    }))
                }
            })
        }
        suspend fun generic() = skill.run(stubContext, Utterance("fixture"), Match(1f))
        val first = generic()
        val name = checkNotNull(first.pending).onReply(Utterance("yes"))
        val exact = checkNotNull(name.pending).onReply(Utterance("test recipient"))
        assertTrue(exact.pending is Confirm)
        store.set("send_sms_draft", ToolPermission.DISABLED)
        assertEquals("That tool is turned off in Settings.", checkNotNull(exact.pending).onReply(Utterance("yes")).spoken)
        assertEquals(Spoken.CANCELLED, checkNotNull(name.pending).onReply(Utterance("no")).spoken)
        assertEquals(1, steps)
        assertEquals("That tool is turned off in Settings.", checkNotNull(first.pending).onReply(Utterance("yes")).spoken)
        assertEquals(1, steps)
    }

    private fun guarded(tool: String, store: ToolPolicyStore, apply: suspend () -> AssistantResponse) =
        PolicyEnforcedSkill(object : Skill {
            override val id = tool
            override fun match(utterance: Utterance) = Match(1f)
            override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match) = apply()
        }, store)

    private class FakePolicyDao : ToolPolicyDao {
        private val rows = linkedMapOf<String, ToolPolicyEntity>()
        override suspend fun upsert(policy: ToolPolicyEntity) { rows[policy.toolName] = policy }
        override suspend fun byName(toolName: String): ToolPolicyEntity? = rows[toolName]
        override suspend fun all(): List<ToolPolicyEntity> = rows.values.toList()
        override fun observeAll(): Flow<List<ToolPolicyEntity>> = flowOf(allBlocking())
        private fun allBlocking(): List<ToolPolicyEntity> = rows.values.toList()
    }
}
