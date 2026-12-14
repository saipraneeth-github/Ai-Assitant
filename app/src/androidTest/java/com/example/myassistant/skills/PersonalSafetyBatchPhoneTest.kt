package com.example.myassistant.skills

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.Match
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.CustomRoutineStore
import com.example.myassistant.data.LocalFileCipher
import com.example.myassistant.data.PersonalMemoryStore
import com.example.myassistant.data.ReminderDao
import com.example.myassistant.data.ReminderEntity
import com.example.myassistant.data.ToolPolicyDao
import com.example.myassistant.data.ToolPolicyEntity
import java.io.IOException
import javax.crypto.KeyGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Test

/** On-device skill integration checks; no real actions or personal data. */
@org.junit.runner.RunWith(org.junit.runners.Suite::class)
@org.junit.runners.Suite.SuiteClasses(
    AlarmSkillChecks::class,
    CustomRoutineExecutionChecks::class,
    NotificationPrivacyChecks::class,
    GroundedPhoneActionsChecks::class,
    PassiveMemoryPolicyChecks::class,
)
class PersonalSafetyBatchPhoneTest

private val stubContext = object : SkillContext {
    override val appContext: Context get() = error("Only fixture adapters may be used")
}

private val fixtureCipher = KeyGenerator.getInstance("AES").run {
    init(256)
    val key = generateKey()
    LocalFileCipher { key }
}

class NotificationDeviceLockPhoneTest {
    @Test fun production_lock_check_uses_only_the_fixture_snapshot_when_unlocked() = runBlocking {
        val fixture = InstrumentationRegistry.getInstrumentation()
        val expectLocked = InstrumentationRegistry.getArguments().getString("expectLocked") == "true"
        val ctx = object : SkillContext { override val appContext = fixture.targetContext }
        val keyguard = checkNotNull(ctx.appContext.getSystemService(android.app.KeyguardManager::class.java))
        assertEquals("Credential lock did not reach the requested state", expectLocked, keyguard.isDeviceLocked)
        if (!expectLocked) assertFalse(keyguard.isKeyguardLocked)
        var snapshots = 0
        val skill = NotificationSkill(hasAccess = { true }, snapshot = {
            snapshots++
            listOf(NotificationAppMetadata("qa.fixture", "Fixture Mail"))
        })
        val response = SkillRouter(listOf(skill)).handle(ctx, Utterance("read my notifications"))
        if (expectLocked) {
            assertEquals(0, snapshots)
            assertEquals("Unlock your phone to check notifications.", response.spoken)
            assertTrue(response.keyPoints.isEmpty())
        } else {
            assertEquals(1, snapshots)
            assertEquals(listOf("1 from Fixture Mail"), response.keyPoints)
        }
    }
}

class AlarmSkillChecks {
    @Test fun dated_and_repeating_requests_never_reach_the_clock_handoff() = runBlocking {
        val alarms = mutableListOf<Pair<Int, Int>>()
        val router = SkillRouter(listOf(AlarmSkill { _, hour, minute -> alarms += hour to minute }))
        listOf(
            "set an alarm for tomorrow at 7 pm",
            "wake me at 7 am tomorrow",
            "set an alarm today at 7 am",
            "set an alarm on Friday at 9 pm",
            "set an alarm for January 12 at 6:30 am",
            "wake me at 6 am on 2027-01-12",
            "set an alarm for the 12th at 7 am",
            "set an alarm every day at 7 am",
        ).forEach { phrase ->
            val response = router.handle(stubContext, Utterance(phrase))
            assertTrue(phrase, response.spoken.startsWith("I didn't set an alarm."))
        }
        assertTrue(alarms.isEmpty())
    }

    @Test fun undated_clock_request_hands_off_once_without_claiming_it_was_set() = runBlocking {
        val alarms = mutableListOf<Pair<Int, Int>>()
        val router = SkillRouter(listOf(AlarmSkill { _, hour, minute -> alarms += hour to minute }))
        val response = router.handle(stubContext, Utterance("wake me at 6:30 am"))
        assertEquals(listOf(6 to 30), alarms)
        assertEquals("I sent the 6:30 AM alarm request to Clock.", response.spoken)
    }

    @Test fun a_model_rewrite_cannot_invent_an_alarm_or_strip_the_day() = runBlocking {
        val alarms = mutableListOf<Pair<Int, Int>>()
        val registry = LocalToolRegistry(phoneSkillDelegation(listOf(AlarmSkill { _, hour, minute ->
            alarms += hour to minute
        })))
        val proposal = """{"intent":"phone_skill","skill":"alarm","command":"set an alarm for 7 pm"}"""
        suspend fun dispatch(original: String) = registry.dispatch(
            proposal, stubContext, Utterance(original), original,
        )
        assertNull(dispatch("what time is my alarm"))
        assertNull(dispatch("set an alarm for tomorrow at 7 pm"))
        assertNull(dispatch("set an alarm for 8 pm"))
        assertTrue(alarms.isEmpty())
        assertTrue(dispatch("wake me at 7 pm")?.spoken.orEmpty().contains("7 PM"))
        assertEquals(listOf(19 to 0), alarms)
    }

    @Test fun clock_permission_failure_is_not_reported_as_an_alarm() = runBlocking {
        val router = SkillRouter(listOf(AlarmSkill { _, _, _ -> throw SecurityException() }))
        val result = router.handle(stubContext, Utterance("set an alarm for 6:30 am"))
        assertEquals("Android didn't let me send the alarm request to Clock.", result.spoken)
    }
}

class CustomRoutineExecutionChecks {
    @get:Rule val dir = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
    private val calls = mutableListOf<String>()
    private val command = Utterance("run routine fixture")

    private suspend fun router(
        steps: List<String> = listOf("first", "second"),
        execute: suspend (String) -> AssistantResponse?,
    ): SkillRouter {
        val store = CustomRoutineStore(dir.newFolder(), fixtureCipher)
        store.save("fixture", steps)
        val routine = RoutineSkill(
            BatchStepSkill("timer", "unused"), BatchStepSkill("device", "unused"), BatchReminderDao(),
            customRoutineStore = store,
            executeRoutedStep = { _, step -> calls += step; execute(step) },
        )
        return SkillRouter(listOf(routine))
    }

    private suspend fun start(router: SkillRouter): AssistantResponse {
        val before = calls.toList()
        val preview = router.handle(stubContext, command)
        assertTrue(preview.pending is Confirm)
        assertTrue("1. first" in preview.display)
        assertEquals(before, calls)
        return router.handle(stubContext, Utterance("yes"), preview.pending)
    }

    @Test fun child_approval_then_grant_then_next_step_each_consumed_once() = runBlocking {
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

    @Test fun rejection_and_unclear_reply_make_old_cards_inert() = runBlocking {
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

    @Test fun clarification_preserves_the_child_and_can_be_cancelled_without_advancing() = runBlocking {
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

    @Test fun unsupported_or_failed_step_stops_with_partial_receipt_and_no_claim_of_success() = runBlocking {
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

    @Test fun terminal_reply_is_not_success_and_declining_the_next_step_is_final() = runBlocking {
        val router = router { AssistantResponse("The provider refused.") }
        val response = start(router)
        assertTrue("refused" in response.display)
        assertTrue("second" in response.display)
        val next = checkNotNull(response.pending)
        assertNull(next.onReply(Utterance("no")).pending)
        next.onReply(Utterance("yes"))
        assertEquals(listOf("first"), calls)
    }

    @Test fun cancellation_propagates_without_later_actions() = runBlocking {
        val router = router { throw CancellationException("fixture") }
        try {
            start(router)
            error("Cancellation swallowed")
        } catch (_: CancellationException) {
            assertEquals(listOf("first"), calls)
        }
    }
}

class NotificationPrivacyChecks {
    @Test fun read_outputs_only_app_metadata() = runBlocking {
        val response = router {
            listOf(mail, chat, mail)
        }.handle(stubContext, Utterance("read my notifications"))

        assertEquals("3 active notifications. 2 from Mail. 1 from Chat. I only share app names and counts.", response.spoken)
        assertEquals("3 active notifications (app names and counts only)", response.display)
        assertEquals(listOf("2 from Mail", "1 from Chat"), response.keyPoints)
    }

    @Test fun show_preserves_the_requested_app_filter_without_speaking_app_names() = runBlocking {
        val response = router {
            listOf(mail, chat, mail)
        }.handle(stubContext, Utterance("show notifications from mail"))

        assertEquals("2 active notifications.", response.spoken)
        assertEquals(listOf("2 from Mail"), response.keyPoints)
    }

    @Test fun locked_phone_does_not_check_permission_or_snapshot() = runBlocking {
        val skill = NotificationSkill(
            locked = { true },
            hasAccess = { throw AssertionError("permission should not be checked") },
            snapshot = { throw AssertionError("notifications should not be inspected") },
        )
        val response = SkillRouter(listOf(skill)).handle(stubContext, Utterance("read my notifications"))
        assertEquals("Unlock your phone to check notifications.", response.spoken)
        assertEquals(emptyList<String>(), response.keyPoints)
        assertNull(response.pending)
    }

    @Test fun locking_during_snapshot_discards_app_names_and_counts() = runBlocking {
        var locked = false
        val skill = NotificationSkill(
            locked = { locked },
            hasAccess = { true },
            snapshot = { locked = true; listOf(mail) },
        )
        val response = SkillRouter(listOf(skill)).handle(stubContext, Utterance("show my notifications"))
        assertEquals("Unlock your phone to check notifications.", response.display)
        assertEquals(emptyList<String>(), response.keyPoints)
    }

    @Test fun unknown_lock_state_fails_closed() = runBlocking {
        val skill = NotificationSkill(
            locked = { throw SecurityException("fixture") },
            hasAccess = { throw AssertionError("permission should not be checked") },
            snapshot = { throw AssertionError("notifications should not be inspected") },
        )
        val response = SkillRouter(listOf(skill)).handle(stubContext, Utterance("check my notifications"))
        assertEquals("Unlock your phone to check notifications.", response.spoken)
    }

    @Test fun denied_permission_never_reads_notifications_and_settings_confirm_rechecks_lock() = runBlocking {
        var locked = false
        val skill = NotificationSkill(
            locked = { locked },
            hasAccess = { false },
            snapshot = { throw AssertionError("notifications should not be inspected") },
        )
        val router = SkillRouter(listOf(skill))
        val request = router.handle(stubContext, Utterance("read my notifications"))
        assertTrue(request.pending is Confirm)
        locked = true
        val response = router.handle(stubContext, Utterance("yes"), request.pending)
        assertEquals("Unlock your phone to check notifications.", response.spoken)
    }

    @Test fun lost_notification_access_responds_without_payload() = runBlocking {
        val response = router {
            throw SecurityException("fixture")
        }.handle(stubContext, Utterance("read my notifications"))
        assertEquals("I couldn't access notifications. Check Android settings or try again.", response.spoken)
        assertEquals(emptyList<String>(), response.keyPoints)
    }

    private fun router(snapshot: () -> List<NotificationAppMetadata>?): SkillRouter =
        SkillRouter(listOf(NotificationSkill(locked = { false }, hasAccess = { true }, snapshot = { snapshot() })))

    private companion object {
        val mail = NotificationAppMetadata("example.mail", "Mail")
        val chat = NotificationAppMetadata("example.chat", "Chat")
    }
}

class GroundedPhoneActionsChecks {
    private val calls = mutableListOf<Pair<String, String>>()
    private val timer = fixture("timer", "set a timer for 5 minutes" to "300", "set a timer for 10 minutes" to "600")
    private val device = fixture("device", "turn on flashlight" to "on", "turn off flashlight" to "off")
    private val notes = fixture("note", "note Buy soap" to "Buy soap", "note Buy milk" to "Buy milk", "read my notes" to "read")
    private val notifications = fixture("notifications", "show notifications" to "show", "read notifications" to "read")
    private val registry = LocalToolRegistry(phoneSkillDelegation(listOf(timer, device, notes, notifications)))

    @Test fun unrelated_or_negated_requests_cannot_become_model_suggested_actions() = runBlocking {
        assertNull(dispatch("How long does rice take?", "timer", "set a timer for 5 minutes"))
        assertNull(dispatch("Don't turn on the flashlight", "device", "turn on flashlight"))
        assertNull(dispatch("How do I save a note?", "note", "note Buy soap"))
        assertNull(dispatch("What's a notification?", "notifications", "read notifications"))
        assertTrue(calls.isEmpty())
    }

    @Test fun a_real_request_does_not_let_the_model_change_the_action_or_its_details() = runBlocking {
        assertNull(dispatch("set a timer for 10 minutes", "timer", "set a timer for 5 minutes"))
        assertNull(dispatch("turn off flashlight", "device", "turn on flashlight"))
        assertNull(dispatch("note Buy milk", "note", "note Buy soap"))
        assertNull(dispatch("read my notes", "note", "note Buy soap"))
        assertNull(dispatch("show notifications", "notifications", "read notifications"))
        assertTrue(calls.isEmpty())
    }

    @Test fun exact_user_commands_still_work_but_external_content_cannot_drive_phone_skills() = runBlocking {
        assertNull(dispatch("turn on flashlight", "device", "turn on flashlight", InputOrigin.EXTERNAL_CONTENT))
        assertTrue(calls.isEmpty())
        assertNotNull(dispatch("set a timer for 5 minutes", "timer", "set a timer for 5 minutes"))
        assertNotNull(dispatch("turn on flashlight", "device", "turn on flashlight"))
        assertNotNull(dispatch("note Buy soap", "note", "note Buy soap"))
        assertNotNull(dispatch("show notifications", "notifications", "show notifications"))
        assertEquals(
            listOf(
                "timer" to "set a timer for 5 minutes", "device" to "turn on flashlight",
                "note" to "note Buy soap", "notifications" to "show notifications",
            ),
            calls,
        )
    }

    private suspend fun dispatch(
        raw: String, id: String, command: String, origin: InputOrigin = InputOrigin.DIRECT_USER,
    ): AssistantResponse? = registry.dispatch(
        JSONObject().put("intent", "phone_skill").put("skill", id).put("command", command).toString(),
        stubContext, Utterance(raw, origin), raw,
    )

    private fun fixture(name: String, vararg phrases: Pair<String, String>) = object : Skill {
        override val id = name
        override fun match(utterance: Utterance): Match? =
            phrases.firstOrNull { it.first.equals(utterance.raw, ignoreCase = true) }
                ?.let { Match(1f, mapOf("value" to it.second)) }

        override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
            calls += id to utterance.raw
            return AssistantResponse("Fixture ran.")
        }
    }
}

class PassiveMemoryPolicyChecks {
    @get:Rule val dir = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
    private val storeDirectory by lazy { dir.newFolder() }
    private val store by lazy { PersonalMemoryStore(storeDirectory, fixtureCipher) }
    private val dao = PolicyRows()
    private val policies = ToolPolicyStore(dao)
    private var generations = 0
    private var onGeneration: suspend () -> Unit = {}
    private val engine = object : LlmEngine {
        override suspend fun load() = Unit
        override fun unload() = Unit
        override fun generateStream(prompt: String, maxTokens: Int) = error("Streaming is outside this fixture")
        override val isLoaded = true
        override suspend fun generate(prompt: String, maxTokens: Int): String {
            generations++
            onGeneration()
            return "Prefers puzzle books."
        }
    }
    private val learner by lazy { MemoryLearner(store, policies::allowsPassiveMemory, engine) }

    @Test fun missing_corrupt_ask_off_and_storage_failure_never_call_the_model_or_save() = runBlocking {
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

    @Test fun auto_allows_local_extraction_and_model_but_not_duplicate_writes() = runBlocking {
        policies.set("memory", ToolPermission.AUTO_RUN)
        assertTrue(learner.learnFromUserMessage("I prefer blue folders."))
        assertFalse(learner.learnFromUserMessage("I prefer blue folders."))
        assertTrue(learner.learnFromUserMessage("I always pack a puzzle book."))
        assertEquals(1, generations)
        assertEquals(2, store.all().size)
    }

    @Test fun revoking_during_generation_drops_the_inflight_result() = runBlocking {
        policies.set("memory", ToolPermission.AUTO_RUN)
        onGeneration = { policies.set("memory", ToolPermission.DISABLED) }
        assertFalse(learner.learnFromUserMessage("I always pack a puzzle book."))
        assertEquals(1, generations)
        assertTrue(store.all().isEmpty())
    }

    @Test fun deterministic_write_rechecks_policy_and_drops_an_unreadable_decision() = runBlocking {
        var checks = 0
        val gated = MemoryLearner(store, allowLearning = {
            if (++checks == 1) true else throw IOException("fixture")
        })
        assertFalse(gated.learnFromUserMessage("I prefer blue folders."))
        assertEquals(2, checks)
        assertTrue(store.all().isEmpty())
    }

    @Test fun memory_commands_are_guarded_not_passively_saved_and_approval_rechecks_policy() = runBlocking {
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
        assertEquals(store.all(), PersonalMemoryStore(storeDirectory, fixtureCipher).all())
        policies.set("memory", ToolPermission.AUTO_RUN)
        assertFalse(learner.learnFromUserMessage(command.raw))
        assertEquals(1, store.all().size)
    }

    @Test fun auto_skips_vetoes_quoted_commands_and_sensitive_input() = runBlocking {
        policies.set("memory", ToolPermission.AUTO_RUN)
        for (text in listOf("I prefer blue folders, do not save this.", "Text Sam saying I prefer blue folders.",
            "My sign-in code is 123456.", "I prefer blue folders, forget that.")) {
            assertFalse(learner.learnFromUserMessage(text))
        }
        assertEquals(0, generations)
        assertTrue(store.all().isEmpty())
    }

    @Test fun cancellation_is_not_treated_as_an_ordinary_policy_failure() = runBlocking {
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

private class BatchReminderDao : ReminderDao {
    val rows = mutableListOf<ReminderEntity>()
    private var nextId = 1L
    override suspend fun insert(reminder: ReminderEntity): Long {
        val id = nextId++
        rows += reminder.copy(id = id)
        return id
    }
    override suspend fun pending(): List<ReminderEntity> = rows.filter { !it.fired }.sortedBy { it.triggerAt }
    override fun observeAll(): kotlinx.coroutines.flow.Flow<List<ReminderEntity>> =
        kotlinx.coroutines.flow.flowOf(rows.sortedWith(compareBy<ReminderEntity> { it.fired }.thenBy { it.triggerAt }))
    override suspend fun all(): List<ReminderEntity> =
        rows.sortedWith(compareBy<ReminderEntity> { it.fired }.thenBy { it.triggerAt })
    override suspend fun between(start: Long, end: Long): List<ReminderEntity> =
        rows.filter { it.triggerAt in start until end }.sortedBy { it.triggerAt }
    override suspend fun byId(id: Long): ReminderEntity? = rows.firstOrNull { it.id == id }
    override fun observeById(id: Long): kotlinx.coroutines.flow.Flow<ReminderEntity?> = error("Unexpected observation")
    override suspend fun claimDelivery(id: Long, triggerAt: Long, now: Long): Int = error("Unexpected delivery")
    override suspend fun recordNotification(id: Long, attempt: Long, sent: Boolean): Int = error("Unexpected delivery")
    override suspend fun movePending(id: Long, oldTime: Long, title: String, newTime: Long): Int = error("Unexpected move")
    override suspend fun postpone(id: Long, oldTime: Long, newTime: Long): Int = error("Unexpected postpone")
    override suspend fun close(id: Long, triggerAt: Long): Int = error("Unexpected close")
    override suspend fun markFired(id: Long): Int {
        val index = rows.indexOfFirst { it.id == id }
        if (index < 0) return 0
        rows[index] = rows[index].copy(fired = true)
        return 1
    }
    override suspend fun delete(id: Long): Int {
        val before = rows.size
        rows.removeAll { it.id == id }
        return before - rows.size
    }
    override suspend fun deleteUnchanged(id: Long, time: Long, fired: Boolean, title: String): Int =
        if (byId(id)?.let { it.triggerAt == time && it.fired == fired && it.text == title } == true) delete(id) else 0
    override suspend fun deleteAll(): Int {
        val before = rows.size
        rows.clear()
        return before
    }
}

private class BatchStepSkill(override val id: String, private val reply: String) : Skill {
    val calls = mutableListOf<String>()
    override fun match(utterance: Utterance): Match = Match(1f)
    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        calls += utterance.text
        return AssistantResponse(reply)
    }
}


