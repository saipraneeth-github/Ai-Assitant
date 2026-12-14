package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.data.CustomRoutineStore
import com.example.myassistant.data.LocalFileCipher
import com.example.myassistant.data.testLocalFileCipher
import java.io.File
import java.security.KeyStoreException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RoutineWorkflowTest {
    @get:Rule val dir = TemporaryFolder()
    private val home by lazy { dir.newFolder() }
    private val journal get() = File(home, "routine_progress.v1")
    private val calls = mutableListOf<String>()
    private val steps = listOf("first fixture step", "second fixture step")
    private val initial = "run routine paper"
    private val resume = "resume routine paper"
    private val discard = "discard routine paper"

    private suspend fun save(plan: List<String> = steps) {
        CustomRoutineStore(home, testLocalFileCipher).save("paper", plan)
    }

    private fun reopen(
        cipher: LocalFileCipher = testLocalFileCipher,
        adapter: suspend (String) -> AssistantResponse = { AssistantResponse("Private fixture receipt.") },
    ) = SkillRouter(listOf(RoutineSkill(
        StepSkill("timer", "unused"), StepSkill("device", "unused"), TestReminderDao(),
        customRoutineStore = CustomRoutineStore(home, cipher),
        executeRoutedStep = { _, command -> calls += command; adapter(command) },
    )))

    private suspend fun SkillRouter.ask(text: String) = handle(stubContext, Utterance(text))
    private suspend fun SkillRouter.answer(prompt: AssistantResponse, text: String = "yes") =
        handle(stubContext, Utterance(text), checkNotNull(prompt.pending))

    @Test fun preview_is_read_only_and_a_denied_or_external_answer_never_starts() = runTest {
        save()
        val router = reopen()
        val view = router.ask("preview routine paper")
        assertTrue("1. first fixture step\n2. second fixture step" in view.display)
        assertNull(view.pending)
        val offered = router.ask(initial)
        assertTrue(offered.pending is Confirm)
        assertTrue("1. first fixture step\n2. second fixture step" in offered.display)
        router.handle(stubContext, Utterance("yes", InputOrigin.EXTERNAL_CONTENT), offered.pending)
        router.answer(offered, "no")
        router.answer(offered)
        assertTrue(calls.isEmpty())
        assertFalse(journal.exists())
    }

    @Test fun reopen_requires_a_new_decision_and_advances_only_the_selected_next_step() = runTest {
        save()
        val old = reopen()
        val before = old.answer(old.ask(initial))
        val bytes = journal.readBytes()
        assertEquals("MYA1", bytes.copyOfRange(0, 4).decodeToString())
        assertFalse("first fixture step" in bytes.decodeToString())
        assertFalse("Private fixture receipt" in testLocalFileCipher.decryptFromBytes(bytes))
        val fresh = reopen()
        assertNull(fresh.ask(initial).pending)
        val offer = fresh.ask(resume)
        assertTrue("Resume at step 2" in offer.display)
        assertEquals(listOf(steps.first()), calls)
        fresh.answer(offer)
        old.answer(before)
        assertEquals(steps, calls)
        assertNull(reopen().ask(resume).pending)
        assertFalse("first fixture step" in testLocalFileCipher.decryptFromBytes(journal.readBytes()))
    }

    @Test fun reopening_an_interrupted_child_permission_or_confirmation_never_replays_it() = runTest {
        save()
        for (variant in listOf("approval", "permission")) {
            val router = reopen {
                if (variant == "approval") AssistantResponse("Approve?", pending = Confirm(onYes = {
                    calls += "unexpected approval"
                    AssistantResponse("Action")
                })) else AssistantResponse("Permission?", needsPermission = "fixture",
                    afterPermissionGranted = { calls += "unexpected grant"; AssistantResponse("Action") })
            }
            val pending = router.answer(router.ask(initial))
            val fresh = reopen()
            val unknown = fresh.ask(resume)
            assertNull(unknown.pending)
            assertTrue("can't verify" in unknown.spoken)
            assertNull(fresh.ask(initial).pending)
            assertNull(fresh.ask("preview routine paper").pending)
            fresh.answer(fresh.ask(discard), "no")
            assertNull(fresh.ask(initial).pending)
            fresh.answer(fresh.ask(discard))
            pending.pending?.onReply(Utterance("yes"))
            pending.afterPermissionGranted?.invoke()
            assertEquals(listOf(steps.first()), calls)
            assertTrue(fresh.ask(initial).pending is Confirm)
            calls.clear()
        }
    }

    @Test fun an_edited_plan_cannot_reuse_start_or_resume_approval() = runTest {
        save()
        val router = reopen()
        val start = router.ask(initial)
        save(listOf("changed first", "changed second"))
        router.answer(start)
        assertTrue(calls.isEmpty())
        save()
        router.answer(router.ask(initial))
        val offer = reopen().ask(resume)
        save(listOf("first fixture step", "changed second"))
        router.answer(offer)
        assertNull(reopen().ask(resume).pending)
        assertEquals(listOf(steps.first()), calls)
    }

    @Test fun one_active_checkpoint_blocks_replacement_and_stale_discard_or_approval() = runTest {
        save()
        val router = reopen()
        val oldStart = router.ask(initial)
        router.answer(router.ask(initial))
        val oldDiscard = router.ask(discard)
        CustomRoutineStore(home, testLocalFileCipher).save("other", listOf("different"))
        assertNull(reopen().ask("run routine other").pending)
        router.answer(router.ask(resume))
        router.answer(oldStart)
        router.answer(oldDiscard)
        assertEquals(steps, calls)
        assertNull(reopen().ask(resume).pending)
    }

    @Test fun nested_routines_and_research_are_rejected_before_the_first_step() = runTest {
        val router = reopen()
        for (nested in listOf("preview routine paper", "resume routine paper", "discard routine paper",
            "please start routine paper", "run routine paper", "research project updates")) {
            save(listOf("first fixture step", nested))
            assertNull(router.ask(initial).pending)
        }
        assertTrue(calls.isEmpty())
    }

    @Test fun unreadable_or_plaintext_progress_is_not_erased_or_executed() = runTest {
        save()
        val router = reopen()
        router.answer(router.ask(initial))
        val corrupted = journal.readBytes().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        for (bytes in listOf(corrupted, """{"version":1,"revision":"12345678-1234-1234-1234-123456789012"}""".toByteArray())) {
            journal.writeBytes(bytes)
            assertNull(reopen().ask(resume).pending)
            assertNull(reopen().ask(initial).pending)
            assertNull(reopen().ask(discard).pending)
            assertTrue(bytes.contentEquals(journal.readBytes()))
        }
        assertEquals(listOf(steps.first()), calls)
    }

    @Test fun failure_to_write_the_marker_prevents_dispatch() = runTest {
        save()
        val router = reopen()
        val approval = router.ask(initial)
        val tmp = File(home, "routine_progress.v1.tmp")
        assertTrue(tmp.mkdir())
        val refused = router.answer(approval)
        assertTrue("stopped" in refused.spoken)
        assertTrue(calls.isEmpty())
    }

    @Test fun unavailable_key_does_not_erase_existing_progress() = runTest {
        save()
        val router = reopen()
        router.answer(router.ask(initial))
        val before = journal.readBytes()
        val locked = reopen(LocalFileCipher { throw KeyStoreException("fixture") })
        assertNull(locked.ask(resume).pending)
        assertNull(locked.ask(discard).pending)
        assertTrue(before.contentEquals(journal.readBytes()))
        assertEquals(listOf(steps.first()), calls)
    }
}
