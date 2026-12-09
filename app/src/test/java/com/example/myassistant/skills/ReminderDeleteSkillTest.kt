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
