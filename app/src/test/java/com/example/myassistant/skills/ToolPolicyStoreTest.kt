package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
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
    @Test fun safety_floor_clamps_auto_run_to_ask_first() {
        for (tool in ToolPolicyStore.SAFETY_FLOOR) {
            assertEquals(ToolPermission.ASK_FIRST, ToolPolicyStore.clamp(tool, ToolPermission.AUTO_RUN))
            assertEquals(ToolPermission.DISABLED, ToolPolicyStore.clamp(tool, ToolPermission.DISABLED))
        }
        assertEquals(ToolPermission.AUTO_RUN, ToolPolicyStore.clamp("note", ToolPermission.AUTO_RUN))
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

    private class FakePolicyDao : ToolPolicyDao {
        private val rows = linkedMapOf<String, ToolPolicyEntity>()
        override suspend fun upsert(policy: ToolPolicyEntity) { rows[policy.toolName] = policy }
        override suspend fun byName(toolName: String): ToolPolicyEntity? = rows[toolName]
        override suspend fun all(): List<ToolPolicyEntity> = rows.values.toList()
        override fun observeAll(): Flow<List<ToolPolicyEntity>> = flowOf(allBlocking())
        private fun allBlocking(): List<ToolPolicyEntity> = rows.values.toList()
    }
}
