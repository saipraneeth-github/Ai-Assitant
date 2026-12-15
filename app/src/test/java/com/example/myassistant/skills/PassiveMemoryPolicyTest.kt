package com.example.myassistant.skills

import com.example.myassistant.core.Confirm
import com.example.myassistant.core.FakeLlmEngine
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.data.PersonalMemoryStore
import com.example.myassistant.data.ToolPolicyDao
import com.example.myassistant.data.ToolPolicyEntity
import com.example.myassistant.data.testLocalFileCipher
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PassiveMemoryPolicyTest {
    @Test fun explicit_no_storage_blocks_both_auto_paths_before_generation() = runTest {
        policies.set("memory", ToolPermission.AUTO_RUN)
        for (refusal in listOf("do not store this", "don't save this", "don\u2019t store this", "never retain this")) {
            assertFalse(learner.learnFromUserMessage("I prefer blue folders. $refusal"))
            assertFalse(learner.learnFromUserMessage("I always pack a puzzle book. $refusal"))
        }
        assertEquals(0, generations)
        assertTrue(store.all().isEmpty())
        assertTrue(learner.learnFromUserMessage("I prefer blue folders."))
    }

    @Test fun bound_undo_preserves_policy_and_never_falls_back_to_a_different_command() = runTest {
        val target = RecordingSkill("undo")
        val router = SkillRouter(listOf(PolicyEnforcedSkill(target, policies)))
        policies.set("undo", ToolPermission.DISABLED)
        assertTrue(router.quickUndo(stubContext, 41L).spoken.contains("off"))
        policies.set("undo", ToolPermission.ASK_FIRST)
        val request = router.quickUndo(stubContext, 41L)
        assertTrue(target.calls.isEmpty())
        checkNotNull(request.pending).onReply(Utterance("yes"))
        assertEquals("41", target.calls.single().slots["undoActionId"])
        router.quickUndo(stubContext, 0L)
        assertEquals(1, target.calls.size)
        assertNull(com.example.myassistant.core.AssistantResponse("Noted.").undoActionId)
    }

    @get:Rule val dir = TemporaryFolder()
    private val store by lazy { PersonalMemoryStore(dir.newFolder(), testLocalFileCipher) }
    private val dao = PolicyRows()
    private val policies = ToolPolicyStore(dao)
    private var generations = 0
    private var onGeneration: suspend () -> Unit = {}
    private val engine = object : LlmEngine by FakeLlmEngine(emptyList()) {
        override val isLoaded = true
        override suspend fun generate(prompt: String, maxTokens: Int): String {
            generations++
            onGeneration()
            return "Prefers puzzle books."
        }
    }
    private val learner by lazy { MemoryLearner(store, policies::allowsPassiveMemory, engine) }

    @Test fun missing_corrupt_ask_off_and_storage_failure_never_call_the_model_or_save() = runTest {
        assertEquals(ToolPermission.ASK_FIRST, ToolPolicyCatalog.defaultFor("memory"))
        for (value in listOf(null, "unknown", "ASK_FIRST", "DISABLED")) {
            dao.row = value?.let { ToolPolicyEntity("memory", it) }
            assertFalse(learner.learnFromUserMessage("I prefer blue folders."))
            assertFalse(learner.learnFromUserMessage("I always pack a puzzle book."))
        }
        dao.fail = true
        assertFalse(learner.learnFromUserMessage("I always pack a puzzle book."))
        assertEquals(0, generations)
        assertTrue(store.all().isEmpty())
    }

    @Test fun auto_allows_local_extraction_and_model_but_not_duplicate_writes() = runTest {
        policies.set("memory", ToolPermission.AUTO_RUN)
        assertTrue(learner.learnFromUserMessage("I prefer blue folders."))
        assertFalse(learner.learnFromUserMessage("I prefer blue folders."))
        assertTrue(learner.learnFromUserMessage("I always pack a puzzle book."))
        assertEquals(1, generations)
        assertEquals(2, store.all().size)
    }

    @Test fun revoking_during_generation_drops_the_inflight_result() = runTest {
        policies.set("memory", ToolPermission.AUTO_RUN)
        onGeneration = { policies.set("memory", ToolPermission.DISABLED) }
        assertFalse(learner.learnFromUserMessage("I always pack a puzzle book."))
        assertEquals(1, generations)
        assertTrue(store.all().isEmpty())
    }

    @Test fun deterministic_write_rechecks_policy_and_drops_an_unreadable_decision() = runTest {
        var checks = 0
        val gated = MemoryLearner(store, allowLearning = {
            if (++checks == 1) true else throw IOException("fixture")
        })
        assertFalse(gated.learnFromUserMessage("I prefer blue folders."))
        assertEquals(2, checks)
        assertTrue(store.all().isEmpty())
    }

    @Test fun memory_commands_are_guarded_not_passively_saved_and_approval_rechecks_policy() = runTest {
        val router = SkillRouter(listOf(PolicyEnforcedSkill(PersonalMemorySkill(store), policies)))
        val command = Utterance("Remember that I prefer blue folders.")
        val prompt = router.handle(stubContext, command)
        assertTrue(prompt.pending is Confirm)
        assertTrue(store.all().isEmpty())
        policies.set("memory", ToolPermission.DISABLED)
        router.handle(stubContext, Utterance("yes"), prompt.pending)
        assertTrue(store.all().isEmpty())
        assertNull(router.handle(stubContext, command).pending)
        policies.set("memory", ToolPermission.ASK_FIRST)
        val fresh = router.handle(stubContext, command)
        router.handle(stubContext, Utterance("yes"), fresh.pending)
        assertEquals(listOf("I prefer blue folders."), store.all())
        policies.set("memory", ToolPermission.AUTO_RUN)
        assertFalse(learner.learnFromUserMessage(command.raw))
        assertEquals(1, store.all().size)
    }

    @Test fun auto_skips_vetoes_quoted_commands_and_sensitive_input() = runTest {
        policies.set("memory", ToolPermission.AUTO_RUN)
        for (text in listOf("I prefer blue folders, do not save this.", "Text Sam saying I prefer blue folders.",
            "My sign-in code is 123456.", "I prefer blue folders, forget that.")) {
            assertFalse(learner.learnFromUserMessage(text))
        }
        assertEquals(0, generations)
        assertTrue(store.all().isEmpty())
    }

    @Test fun cancellation_is_not_treated_as_an_ordinary_policy_failure() = runTest {
        val gated = MemoryLearner(store, allowLearning = { throw CancellationException("fixture") })
        try {
            gated.learnFromUserMessage("I prefer blue folders.")
            error("Cancellation swallowed")
        } catch (_: CancellationException) {
            assertTrue(store.all().isEmpty())
        }
    }

    private class PolicyRows : ToolPolicyDao {
        var row: ToolPolicyEntity? = null
        var fail = false
        override suspend fun byName(toolName: String): ToolPolicyEntity? {
            if (fail) throw IOException("fixture")
            return row?.takeIf { it.toolName == toolName }
        }
        override suspend fun upsert(policy: ToolPolicyEntity) { row = policy }
        override suspend fun all() = listOfNotNull(row)
        override fun observeAll() = flowOf(listOfNotNull(row))
    }
}
