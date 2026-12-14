package com.example.myassistant.skills

import com.example.myassistant.core.AssistantEvent
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.FakeStt
import com.example.myassistant.core.FakeTts
import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.Orchestrator
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.data.CustomRoutineStore
import com.example.myassistant.data.testLocalFileCipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

@OptIn(ExperimentalCoroutinesApi::class)
class CustomRoutineExecutionTest {
    @get:Rule val dir = TemporaryFolder()
    private val calls = mutableListOf<String>()
    private val command = Utterance("run routine fixture")

    private suspend fun router(
        steps: List<String> = listOf("first", "second"),
        execute: suspend (String) -> AssistantResponse?,
    ): SkillRouter {
        val store = CustomRoutineStore(dir.newFolder(), testLocalFileCipher)
        store.save("fixture", steps)
        val routine = RoutineSkill(
            StepSkill("timer", "unused"), StepSkill("device", "unused"), TestReminderDao(),
            customRoutineStore = store,
            executeRoutedStep = { _, step -> calls += step; execute(step) },
        )
        return SkillRouter(listOf(routine))
    }

    @Test fun typed_approval_is_exact_and_expired_or_duplicate_cards_do_not_run_steps() = runTest {
        val clock = TestTimeSource()
        val router = router { step -> AssistantResponse("Receipt: $step.") }
        val assistant = Orchestrator(FakeStt(ArrayDeque()), FakeTts(), router, stubContext, backgroundScope, clock = clock)
        assistant.onText(command.raw)
        val expired = assistant.approval.filterNotNull().first()
        assertTrue(expired.preview.contains("second"))
        clock += 46.seconds
        assistant.onApproval(expired.id, true)
        runCurrent()
        assertTrue(calls.isEmpty())
        assistant.onText(command.raw)
        val fresh = assistant.approval.filterNotNull().first()
        assistant.onApproval(expired.id, true)
        assistant.onApproval(fresh.id, true)
        assistant.onApproval(fresh.id, true)
        val next = assistant.approval.filterNotNull().first()
        assertEquals(listOf("first"), calls)
        assistant.onApproval(fresh.id, true)
        assistant.onApproval(next.id, true)
        assistant.onApproval(next.id, true)
        assistant.events.first { it is AssistantEvent.Responded }
        assertEquals(listOf("first", "second"), calls)
        assertNull(assistant.approval.value)
    }

    private suspend fun start(router: SkillRouter): AssistantResponse {
        val before = calls.toList()
        val preview = router.handle(stubContext, command)
        assertTrue(preview.pending is Confirm)
        assertTrue("1. first" in preview.display)
        assertEquals(before, calls)
        return router.handle(stubContext, Utterance("yes"), preview.pending)
    }

    @Test fun child_approval_then_grant_then_next_step_each_consumed_once() = runTest {
        val router = router { step ->
            if (step == "second") AssistantResponse("Second receipt.")
            else AssistantResponse("Approve exact operation?", pending = Confirm(onYes = {
                calls += "approved"
                AssistantResponse("Grant access.", needsPermission = "fixture.permission", afterPermissionGranted = {
                    calls += "granted"
                    AssistantResponse("Handed to the provider.")
                })
            }))
        }
        val first = start(router)
        assertTrue(first.pending is Confirm)
        router.handle(stubContext, Utterance("yes", InputOrigin.EXTERNAL_CONTENT), first.pending)
        assertEquals(listOf("first"), calls)
        val permission = router.handle(stubContext, Utterance("yes"), first.pending)
        assertEquals("fixture.permission", permission.needsPermission)
        assertNull(permission.pending)
        first.pending!!.onReply(Utterance("yes"))
        val grant = checkNotNull(permission.afterPermissionGranted)
        val advance = grant()
        assertNull(grant().pending)
        assertEquals(listOf("first", "approved", "granted"), calls)
        assertTrue(advance.pending is Confirm)
        val done = router.handle(stubContext, Utterance("yes"), advance.pending)
        advance.pending!!.onReply(Utterance("yes"))
        assertEquals(listOf("first", "approved", "granted", "second"), calls)
        assertTrue(done.keyPoints.any { "Handed to the provider." in it })
        assertTrue("Second receipt." in done.display)
        assertNull(done.pending)
    }

    @Test fun rejection_and_unclear_reply_make_old_cards_inert() = runTest {
        val router = router {
            AssistantResponse("Do this?", pending = Confirm(onYes = { error("Must not execute") }))
        }
        val first = checkNotNull(start(router).pending)
        val retry = checkNotNull(first.onReply(Utterance("maybe")).pending)
        assertTrue(retry is Confirm)
        assertTrue("no longer waiting" in first.onReply(Utterance("yes")).spoken)
        val stop = retry.onReply(Utterance("no"))
        assertTrue("stopped" in stop.spoken)
        assertNull(stop.pending)
        assertTrue("no longer waiting" in retry.onReply(Utterance("yes")).spoken)
        assertEquals(listOf("first"), calls)
    }

    @Test fun clarification_preserves_the_child_and_can_be_cancelled_without_advancing() = runTest {
        val router = router {
            AssistantResponse("Which one?", pending = object : PendingAction {
                override suspend fun onReply(reply: Utterance): AssistantResponse {
                    calls += reply.text
                    return AssistantResponse("Review ${reply.text}?", pending = Confirm(onYes = { error("Unexpected action") }))
                }
            })
        }
        val question = checkNotNull(start(router).pending)
        val review = question.onReply(Utterance("blue"))
        assertTrue(review.pending is Confirm)
        assertTrue("Review blue?" in review.display)
        question.onReply(Utterance("red"))
        val stopped = review.pending!!.onReply(Utterance("cancel"))
        assertNull(stopped.pending)
        assertEquals(listOf("first", "blue"), calls)
    }

    @Test fun unsupported_or_failed_step_stops_with_partial_receipt_and_no_claim_of_success() = runTest {
        for (failure in listOf("unknown", "exception", "permission")) {
            val router = router(listOf("first", failure, "never")) { step ->
                when (step) {
                    "first" -> AssistantResponse("First receipt.")
                    "unknown" -> null
                    "permission" -> AssistantResponse("Missing access.", needsPermission = "fixture.permission")
                    else -> error("Unverified")
                }
            }
            val prompt = start(router)
            val blocked = router.handle(stubContext, Utterance("yes"), prompt.pending)
            assertTrue("stopped" in blocked.spoken)
            assertFalse("Ran fixture" in blocked.spoken)
            assertTrue(blocked.keyPoints.any { "First receipt" in it })
            assertNull(blocked.pending)
            assertNull(blocked.afterPermissionGranted)
            assertEquals(listOf("first", failure), calls)
            calls.clear()
        }
    }

    @Test fun terminal_reply_is_not_success_and_declining_the_next_step_is_final() = runTest {
        val router = router { AssistantResponse("The provider refused.") }
        val response = start(router)
        assertTrue("refused" in response.display)
        assertTrue("second" in response.display)
        val next = checkNotNull(response.pending)
        assertNull(next.onReply(Utterance("no")).pending)
        next.onReply(Utterance("yes"))
        assertEquals(listOf("first"), calls)
    }

    @Test fun cancellation_propagates_without_later_actions() = runTest {
        val router = router { throw CancellationException("fixture") }
        try {
            start(router)
            error("Cancellation swallowed")
        } catch (_: CancellationException) {
            assertEquals(listOf("first"), calls)
        }
    }
}
