package com.example.myassistant.skills

import android.content.ComponentCallbacks
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.ActionLogDao
import com.example.myassistant.data.ActionLogEntity
import com.example.myassistant.data.AppDatabase
import com.example.myassistant.data.ListItemDao
import com.example.myassistant.data.ListItemEntity
import com.example.myassistant.data.NoteDao
import com.example.myassistant.data.NoteEntity
import com.example.myassistant.data.ReminderDao
import com.example.myassistant.data.ReminderEntity
import com.example.myassistant.data.ToolPolicyDao
import com.example.myassistant.data.ToolPolicyEntity
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UndoSkillTest {
    @Test fun note_creation_is_logged_and_undo_removes_it_by_stable_id() = runTest {
        val db = FakeDatabase()
        val notes = NotesSkill(db)
        notes.run(ctx, Utterance("note buy coffee"), Match(1f, mapOf("op" to "add", "text" to "buy coffee")))
        val note = db.notes.single()
        val log = db.logs.single()
        assertEquals(ActionLogEntity.OP_CREATE_NOTE, log.opType)
        assertEquals(note.id, log.targetRowId)
        assertEquals("notes", log.targetTable)
        val undo = UndoSkill(db, cancelReminder = { _, _ -> error("note undo must not cancel alarms") })
        assertTrue(undo.match(Utterance("undo my last action")) != null)
        val response = undo.run(ctx, Utterance("undo my last action"), Match(1f))
        assertTrue(response.spoken.contains("Undone"))
        assertTrue(db.notes.isEmpty())
        assertTrue(db.logs.first { it.id == log.id }.undone)
        assertNull(db.actionLogDao().latestUndoable())
    }

    @Test fun reminder_undo_deletes_row_and_cancels_alarm() = runTest {
        val db = FakeDatabase()
        val scheduled = mutableListOf<Long>()
        val cancelled = mutableListOf<Long>()
        val reminder = ReminderSkill(db, schedule = { _, id, _, _ -> scheduled += id; true }, nowMillis = { 1_000L })
        reminder.run(ctx, Utterance("remind me"), Match(1f, mapOf("text" to "stretch", "triggerAt" to "2000")))
        val row = db.reminders.single()
        assertEquals(listOf(row.id), scheduled)
        val undo = UndoSkill(db, cancelReminder = { _, id -> cancelled += id }, nowMillis = { 3_000L })
        val response = undo.run(ctx, Utterance("undo that"), Match(1f))
        assertTrue(response.spoken.contains("cancelled"))
        assertTrue(db.reminders.isEmpty())
        assertEquals(listOf(row.id), cancelled)
        assertTrue(db.logs.first { it.opType == ActionLogEntity.OP_CREATE_REMINDER }.undone)
    }

    @Test fun undo_without_a_target_is_friendly() = runTest {
        val db = FakeDatabase()
        val response = UndoSkill(db).run(ctx, Utterance("undo"), Match(1f))
        assertEquals("There's nothing to undo.", response.spoken)
    }

    private val ctx = object : SkillContext {
        override val appContext: Context = object : Context() {
            override val filesDir: File get() = error("unused")
            override val cacheDir: File get() = error("unused")
            override val packageName: String get() = "com.example.myassistant"
            override val packageManager: PackageManager get() = error("unused")
            override val contentResolver: ContentResolver get() = error("unused")
            override val applicationContext: Context get() = this
            override fun getExternalFilesDir(type: String?): File? = null
            override fun startActivity(intent: Intent) = error("unused")
            override fun <T> getSystemService(serviceClass: Class<T>): T? = null
            override fun getSystemService(name: String): Any? = null
            override fun checkPermission(permission: String, pid: Int, uid: Int): Int = PackageManager.PERMISSION_GRANTED
            override fun registerComponentCallbacks(callbacks: ComponentCallbacks) {}
            override fun unregisterComponentCallbacks(callbacks: ComponentCallbacks) {}
        }
    }

    private class FakeDatabase : AppDatabase() {
        val notes = mutableListOf<NoteEntity>()
        val reminders = mutableListOf<ReminderEntity>()
        val logs = mutableListOf<ActionLogEntity>()
        private var nextId = 1L
        private val noteDao = object : NoteDao {
            override suspend fun insert(note: NoteEntity): Long {
                val id = nextId++
                notes += note.copy(id = id)
                return id
            }
            override suspend fun latest(limit: Int): List<NoteEntity> = notes.sortedByDescending { it.createdAt }.take(limit)
            override suspend fun deleteLast(): Int = notes.removeLastOrNull()?.let { 1 } ?: 0
            override suspend fun deleteById(id: Long): Int = if (notes.removeAll { it.id == id }) 1 else 0
            override suspend fun count(): Int = notes.size
        }
        private val reminderDao = object : ReminderDao {
            override suspend fun insert(reminder: ReminderEntity): Long {
                val id = nextId++
                reminders += reminder.copy(id = id)
                return id
            }
            override suspend fun pending(): List<ReminderEntity> = reminders.filter { !it.fired }
            override suspend fun byId(id: Long): ReminderEntity? = reminders.firstOrNull { it.id == id }
            override suspend fun markFired(id: Long): Int {
                val index = reminders.indexOfFirst { it.id == id }
                if (index < 0) return 0
                reminders[index] = reminders[index].copy(fired = true)
                return 1
            }
            override suspend fun delete(id: Long): Int = if (reminders.removeAll { it.id == id }) 1 else 0
        }
        private val actionLogDao = object : ActionLogDao {
            override suspend fun insert(entry: ActionLogEntity): Long {
                val id = nextId++
                logs += entry.copy(id = id)
                return id
            }
            override suspend fun latestUndoable(): ActionLogEntity? = logs
                .filter { !it.undone && it.outcome == ActionLogEntity.OUTCOME_SUCCESS && it.targetRowId != null && it.targetTable in setOf("notes", "reminders") }
                .sortedWith(compareByDescending<ActionLogEntity> { it.timestampMs }.thenByDescending { it.id })
                .firstOrNull()
            override suspend fun markUndone(id: Long): Int {
                val index = logs.indexOfFirst { it.id == id && !it.undone }
                if (index < 0) return 0
                logs[index] = logs[index].copy(undone = true)
                return 1
            }
            override suspend fun setOutcome(id: Long, outcome: String): Int {
                val index = logs.indexOfFirst { it.id == id }
                if (index < 0) return 0
                logs[index] = logs[index].copy(outcome = outcome)
                return 1
            }
            override suspend fun latest(limit: Int): List<ActionLogEntity> = logs.sortedByDescending { it.id }.take(limit)
            override fun observeLatest(limit: Int): Flow<List<ActionLogEntity>> = flowOf(logs.toList())
        }
        private val listItemDao = object : ListItemDao {
            override suspend fun insert(item: ListItemEntity): Long = error("unused")
            override suspend fun items(listName: String): List<ListItemEntity> = emptyList()
            override suspend fun removeItem(listName: String, text: String): Int = 0
            override suspend fun clear(listName: String): Int = 0
            override suspend fun setDone(id: Long, done: Boolean): Int = 0
        }
        private val toolPolicyDao = object : ToolPolicyDao {
            override suspend fun upsert(policy: ToolPolicyEntity) {}
            override suspend fun byName(toolName: String): ToolPolicyEntity? = null
            override suspend fun all(): List<ToolPolicyEntity> = emptyList()
            override fun observeAll(): Flow<List<ToolPolicyEntity>> = flowOf(emptyList())
        }
        override fun noteDao(): NoteDao = noteDao
        override fun listItemDao(): ListItemDao = listItemDao
        override fun reminderDao(): ReminderDao = reminderDao
        override fun actionLogDao(): ActionLogDao = actionLogDao
        override fun toolPolicyDao(): ToolPolicyDao = toolPolicyDao
    }
}
