package com.example.myassistant.skills

import android.content.Context
import com.example.myassistant.core.Match
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.ActionLogEntity
import com.example.myassistant.data.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UndoSkillTest {
    @Test fun note_creation_is_logged_and_undo_removes_it_by_stable_id() = runBlocking {
        val notes = NotesSkill(db)
        notes.run(ctx, Utterance("note buy coffee"), Match(1f, mapOf("op" to "add", "text" to "buy coffee")))
        val note = db.noteDao().latest(10).single()
        val log = db.actionLogDao().latest(10).single()
        assertEquals(ActionLogEntity.OP_CREATE_NOTE, log.opType)
        assertEquals(note.id, log.targetRowId)
        assertEquals("notes", log.targetTable)
        val undo = UndoSkill(db, cancelReminder = { _, _ -> error("note undo must not cancel alarms") })
        assertTrue(undo.match(Utterance("undo my last action")) != null)
        val response = undo.run(ctx, Utterance("undo my last action"), Match(1f))
        assertTrue(response.spoken.contains("Undone"))
        assertTrue(db.noteDao().latest(10).isEmpty())
        assertTrue(db.actionLogDao().latest(10).first { it.id == log.id }.undone)
        assertNull(db.actionLogDao().latestUndoable())
    }

    @Test fun reminder_undo_deletes_row_and_cancels_alarm() = runBlocking {
        val scheduled = mutableListOf<Long>()
        val cancelled = mutableListOf<Long>()
        val reminder = ReminderSkill(db, schedule = { _, id, _, _ -> scheduled += id; true }, nowMillis = { 1_000L })
        reminder.run(ctx, Utterance("remind me"), Match(1f, mapOf("text" to "stretch", "triggerAt" to "2000")))
        val row = db.reminderDao().pending().single()
        assertEquals(listOf(row.id), scheduled)
        val undo = UndoSkill(db, cancelReminder = { _, id -> cancelled += id }, nowMillis = { 3_000L })
        val response = undo.run(ctx, Utterance("undo that"), Match(1f))
        assertTrue(response.spoken.contains("cancelled"))
        assertTrue(db.reminderDao().pending().isEmpty())
        assertEquals(listOf(row.id), cancelled)
        assertTrue(db.actionLogDao().latest(10).first { it.opType == ActionLogEntity.OP_CREATE_REMINDER }.undone)
    }

    @Test fun undo_without_a_target_is_friendly() = runBlocking {
        val response = UndoSkill(db).run(ctx, Utterance("undo"), Match(1f))
        assertEquals("There's nothing to undo.", response.spoken)
    }

    private val ctx = object : SkillContext {
        override val appContext: Context = object : android.content.ContextWrapper(
            androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>()
        ) {
            override fun checkPermission(permission: String, pid: Int, uid: Int): Int =
                if (permission == android.Manifest.permission.POST_NOTIFICATIONS) android.content.pm.PackageManager.PERMISSION_GRANTED
                else super.checkPermission(permission, pid, uid)
        }
    }
    private lateinit var db: AppDatabase

    @org.junit.Before fun openDatabase() {
        db = androidx.room.Room.inMemoryDatabaseBuilder(ctx.appContext, AppDatabase::class.java).build()
    }

    @org.junit.After fun closeDatabase() = db.close()
}
