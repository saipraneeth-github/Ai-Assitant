package com.example.myassistant.skills

import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.YesNo
import com.example.myassistant.core.stubContext
import com.example.myassistant.data.ReminderEntity
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderDeleteSkillTest {

    @Test
    fun low_signal_named_targets_do_not_delete_an_unrelated_single_reminder() = runTest {
        val dao = TestReminderDao()
        val id = dao.insert(ReminderEntity(text = "pay rent", triggerAt = triggerAt(17)))
        val cancelled = mutableListOf<Long>()
        val skill = ReminderStatusSkill(dao) { cancelled += it }

        for (query in listOf("delete reminder x", "delete reminder #", "delete reminder pay x")) {
            val u = Utterance(query)
            val result = skill.run(stubContext, u, skill.match(u)!!)
            assertTrue("Expected a no-match response for $query", result.spoken.contains("couldn't find"))
            assertEquals(null, result.pending)
            assertEquals(listOf(id), dao.all().map { it.id })
        }
        assertTrue(cancelled.isEmpty())
    }

    @Test
    fun short_target_requires_an_exact_title() = runTest {
        val dao = TestReminderDao()
        val exact = dao.insert(ReminderEntity(text = "X", triggerAt = triggerAt(17)))
        val other = dao.insert(ReminderEntity(text = "pick up X", triggerAt = triggerAt(18)))
        val cancelled = mutableListOf<Long>()
        val skill = ReminderStatusSkill(dao) { cancelled += it }
        val u = Utterance("delete reminder x")

        val result = skill.run(stubContext, u, skill.match(u)!!)

        assertEquals("Deleted reminder: X.", result.spoken)
        assertEquals(listOf(exact), cancelled)
        assertEquals(listOf(other), dao.all().map { it.id })
    }

    @Test
    fun unspecified_delete_does_not_silently_delete_the_only_saved_reminder() = runTest {
        val dao = TestReminderDao()
        val id = dao.insert(ReminderEntity(text = "pay rent", triggerAt = triggerAt(17)))
        val cancelled = mutableListOf<Long>()
        val skill = ReminderStatusSkill(dao) { cancelled += it }
        val u = Utterance("delete reminder")

        val result = skill.run(stubContext, u, skill.match(u)!!)
        assertTrue(result.pending is Confirm)
        assertEquals(listOf(id), dao.all().map { it.id })
        assertTrue(cancelled.isEmpty())

        result.pending!!.onReply(Utterance("no"))
        assertEquals(listOf(id), dao.all().map { it.id })
        assertTrue(cancelled.isEmpty())
    }

    @Test
    fun bulk_deletion_respects_filters_and_skips_new_or_changed_rows() = runTest {
        val tomorrow = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        for ((command, expected) in mapOf(
            "delete all fired reminders" to listOf(1L),
            "delete all pending reminders" to listOf(2L, 3L),
            "clear reminders for today" to listOf(1L, 2L),
            "delete all reminders for tomorrow" to listOf(3L),
        )) {
            val dao = TestReminderDao()
            dao.insert(ReminderEntity(text = "first", triggerAt = triggerAt(9), fired = true))
            dao.insert(ReminderEntity(text = "second", triggerAt = triggerAt(10)))
            dao.insert(ReminderEntity(text = "third", triggerAt = tomorrow))
            val changed = dao.insert(ReminderEntity(text = "changed", triggerAt = triggerAt(11)))
            val cancelled = mutableListOf<Long>()
            val skill = ReminderStatusSkill(dao) { cancelled += it }
            val u = Utterance(command)
            val preview = skill.run(stubContext, u, skill.match(u)!!)
            assertTrue(cancelled.isEmpty())
            dao.markFired(changed)
            dao.insert(ReminderEntity(text = "new", triggerAt = tomorrow))
            preview.pending!!.onReply(Utterance("yes"))
            assertEquals(command, expected, cancelled.sorted())
            assertEquals(5 - expected.size, dao.all().size)
        }
    }

    @Test
    fun unsupported_scope_never_expands_and_pending_excludes_triggered_rows() = runTest {
        val dao = TestReminderDao()
        dao.insert(ReminderEntity(text = "finished", triggerAt = triggerAt(9), fired = true))
        val skill = ReminderStatusSkill(dao)
        suspend fun ask(text: String) = Utterance(text).let { skill.run(stubContext, it, skill.match(it)!!) }
        assertEquals(null, ask("delete all reminders except tomorrow").pending)
        assertTrue(ask("show pending reminders").keyPoints.isEmpty())
        assertTrue(ask("show fired reminders").keyPoints.single().contains("finished"))
        assertEquals(1, dao.all().size)
        dao.insert(ReminderEntity(text = "late", triggerAt = 1L))
        dao.insert(ReminderEntity(text = "future", triggerAt = System.currentTimeMillis() + 86400000L))
        assertTrue(ask("show overdue reminders").keyPoints.single().contains("late"))
        assertTrue(ask("show missed reminders").keyPoints.none { it.contains("future") })
    }

    @Test
    fun choosing_all_in_a_follow_up_requires_approval() = runTest {
        val dao = TestReminderDao()
        repeat(2) { dao.insert(ReminderEntity(text = "call", triggerAt = triggerAt(9 + it))) }
        val skill = ReminderStatusSkill(dao)
        val u = Utterance("delete reminder call")
        val choice = skill.run(stubContext, u, skill.match(u)!!)
        val confirm = choice.pending!!.onReply(Utterance("all"))
        assertTrue(confirm.pending is Confirm)
        confirm.pending!!.onReply(Utterance("no"))
        assertEquals(2, dao.all().size)
    }

    @Test
    fun immediate_time_question_requires_one_recent_reminder() = runTest {
        val dao = TestReminderDao()
        dao.insert(ReminderEntity(text = "meeting", triggerAt = triggerAt(10), fired = true))
        val skill = ReminderStatusSkill(dao)
        val query = Utterance("show fired reminders")
        val follow = Utterance("when did it fire?")
        suspend fun show() {
            skill.beginTurn(query, false)
            skill.run(stubContext, query, skill.match(query)!!)
        }
        show()
        skill.beginTurn(follow, false)
        val answer = skill.run(stubContext, follow, skill.match(follow)!!)
        assertTrue(answer.spoken.contains("10:00"))
        assertTrue(answer.spoken.contains("exact delivery time"))
        dao.rows[0] = dao.rows[0].copy(triggeredAt = triggerAt(10, 12), notificationRequested = false)
        show()
        skill.beginTurn(follow, false)
        val delayed = skill.run(stubContext, follow, skill.match(follow)!!)
        assertTrue(delayed.spoken.contains("10:12"))
        assertTrue(delayed.spoken.contains("couldn't post"))

        show()
        skill.beginTurn(Utterance("hello"), false)
        skill.beginTurn(follow, false)
        assertEquals(null, skill.match(follow))
        dao.insert(ReminderEntity(text = "other", triggerAt = triggerAt(12), fired = true))
        show()
        skill.beginTurn(follow, false)
        assertEquals(null, skill.match(follow))
    }

    @Test
    fun ordinal_references_move_only_after_approval_and_skip_changed_rows() = runTest {
        val dao = TestReminderDao()
        val tomorrow = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault())
        dao.insert(ReminderEntity(text = "first task", triggerAt = tomorrow.plusHours(9).toInstant().toEpochMilli()))
        val second = dao.insert(ReminderEntity(text = "second task", triggerAt = tomorrow.plusHours(11).toInstant().toEpochMilli()))
        val moves = mutableListOf<Pair<Long, Long>>()
        val skill = ReminderStatusSkill(dao, moveReminder = { row, time -> moves.add(row.id to time) })
        val router = com.example.myassistant.core.SkillRouter(listOf(skill), onDirectTurnStarted = skill::beginTurn)
        suspend fun ask(text: String) = router.handle(stubContext, Utterance(text))
        ask("show pending reminders")
        assertTrue(ask("cancel it").spoken.contains("identify one reminder"))
        assertEquals(2, dao.all().size)
        ask("show pending reminders")
        val move = ask("move the second one to 6 pm")
        assertTrue(move.spoken.contains("second task"))
        assertTrue(moves.isEmpty())
        move.pending!!.onReply(Utterance("yes"))
        assertEquals(listOf(second to tomorrow.plusHours(18).toInstant().toEpochMilli()), moves)
        ask("show pending reminders")
        ask("cancel the first one").pending!!.onReply(Utterance("no"))
        assertEquals(2, dao.all().size)
        ask("show pending reminders")
        val cancel = ask("delete the second one")
        dao.markFired(second)
        cancel.pending!!.onReply(Utterance("yes"))
        assertEquals(2, dao.all().size)
        ask("show pending reminders")
        assertEquals(null, ask("move it to friday at 7 pm").pending)
        assertEquals(1, moves.size)
    }

    private fun triggerAt(hour: Int, minute: Int = 0): Long {
        val zone = ZoneId.systemDefault()
        return LocalDate.now(zone).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
    }

    @Test
    fun deletes_matching_reminder_by_text_and_cancels_alarm() = runTest {
        val dao = TestReminderDao()
        val id1 = dao.insert(ReminderEntity(text = "buy milk", triggerAt = triggerAt(17, 0)))
        val id2 = dao.insert(ReminderEntity(text = "call mom", triggerAt = triggerAt(19, 0)))
        val cancelled = mutableListOf<Long>()
        val skill = ReminderStatusSkill(dao) { id -> cancelled += id }

        val u = Utterance("delete my reminder to buy milk")
        val match = skill.match(u)
        assertNotNull(match)
        val resp = skill.run(stubContext, u, match!!)

        assertEquals("Deleted reminder: buy milk.", resp.spoken)
        assertEquals(listOf(id1), cancelled)
        assertEquals(listOf(id2), dao.all().map { it.id })
    }

    @Test
    fun cancels_matching_reminder_by_time() = runTest {
        val dao = TestReminderDao()
        val id1 = dao.insert(ReminderEntity(text = "take medicine", triggerAt = triggerAt(17, 0)))
        dao.insert(ReminderEntity(text = "evening walk", triggerAt = triggerAt(20, 0)))
        val cancelled = mutableListOf<Long>()
        val skill = ReminderStatusSkill(dao) { id -> cancelled += id }

        val u = Utterance("cancel the 5 pm reminder")
        val resp = skill.run(stubContext, u, skill.match(u)!!)

        assertEquals("Deleted reminder: take medicine.", resp.spoken)
        assertEquals(listOf(id1), cancelled)
        assertEquals(1, dao.all().size)
    }

    @Test
    fun asks_and_narrows_when_multiple_reminders_match() = runTest {
        val dao = TestReminderDao()
        val id1 = dao.insert(ReminderEntity(text = "pay electricity bill", triggerAt = triggerAt(10, 0)))
        val id2 = dao.insert(ReminderEntity(text = "call plumber", triggerAt = triggerAt(14, 0)))
        val cancelled = mutableListOf<Long>()
        val skill = ReminderStatusSkill(dao) { id -> cancelled += id }

        val u = Utterance("delete reminder")
        val first = skill.run(stubContext, u, skill.match(u)!!)
        assertNotNull(first.pending)
        assertEquals(2, first.keyPoints.size)

        val second = first.pending!!.onReply(Utterance("electricity"))
        assertEquals("Deleted reminder: pay electricity bill.", second.spoken)
        assertEquals(listOf(id1), cancelled)
        assertEquals(listOf(id2), dao.all().map { it.id })
    }

    @Test
    fun delete_all_reminders_requires_confirmation() = runTest {
        val dao = TestReminderDao()
        val id1 = dao.insert(ReminderEntity(text = "task one", triggerAt = triggerAt(9, 0)))
        val id2 = dao.insert(ReminderEntity(text = "task two", triggerAt = triggerAt(11, 0)))
        val cancelled = mutableListOf<Long>()
        val skill = ReminderStatusSkill(dao) { id -> cancelled += id }

        val u = Utterance("delete all reminders")
        val resp = skill.run(stubContext, u, skill.match(u)!!)
        assertTrue(resp.pending is Confirm)
        assertEquals(2, dao.all().size)

        val confirmed = (resp.pending as Confirm).onReply(Utterance("yes"))
        assertEquals("Deleted all 2 reminders.", confirmed.spoken)
        assertEquals(listOf(id1, id2), cancelled)
        assertTrue(dao.all().isEmpty())
    }

    @Test
    fun lists_pending_reminders_across_dates_via_canonical_command() = runTest {
        val dao = TestReminderDao()
        val futureMs = System.currentTimeMillis() + 86_400_000L * 2
        dao.insert(ReminderEntity(text = "pay rent", triggerAt = futureMs))
        val skill = ReminderStatusSkill(dao)

        val u = Utterance("show my reminders")
        val m = skill.match(u)
        assertNotNull(m)
        val resp = skill.run(stubContext, u, m!!)
        assertTrue(resp.spoken.contains("pay rent"))
    }

    @Test
    fun yes_no_accepts_complete_approval_phrases() {
        assertTrue(YesNo.isYes("yes please"))
        assertTrue(YesNo.isYes("okay go ahead"))
        assertTrue(!YesNo.isYes("yes lets review it"))
        assertTrue(!YesNo.isYes("yes no cancel"))
        assertTrue(!YesNo.isYes("please"))
    }

    @Test
    fun single_reminder_containing_everything_is_not_treated_as_bulk_delete() = runTest {
        val dao = TestReminderDao()
        dao.insert(ReminderEntity(text = "pack everything", triggerAt = triggerAt(9, 0)))
        dao.insert(ReminderEntity(text = "pay internet", triggerAt = triggerAt(11, 0)))
        val skill = ReminderStatusSkill(dao)

        val u = Utterance("delete my reminder to pack everything")
        val resp = skill.run(stubContext, u, skill.match(u)!!)
        org.junit.Assert.assertNull(resp.pending)
        assertEquals("Deleted reminder: pack everything.", resp.spoken)
        assertEquals(listOf("pay internet"), dao.all().map { it.text })
    }

    @Test
    fun reminders_list_phrase_does_not_tie_with_list_skill() {
        assertEquals(null, ReminderStatusSkill(TestReminderDao()).match(Utterance("show my reminders list")))
    }
}
