package com.example.myassistant.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented v1 → v2 migration test (T-081). Creates a real v1 SQLite database with the exported
 * v1 schema, opens it through Room with [AppDatabase.MIGRATION_1_2], and verifies existing rows survive.
 * Does not require androidx.room:room-testing (no new dependency).
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @Test fun migration_1_2_preserves_notes_lists_and_reminders() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-test-${System.nanoTime()}"
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                db.execSQL("CREATE TABLE IF NOT EXISTS `notes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `text` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `list_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `listName` TEXT NOT NULL, `text` TEXT NOT NULL, `done` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `reminders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `text` TEXT NOT NULL, `triggerAt` INTEGER NOT NULL, `fired` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
                db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'ae47ce414be74832d60ffec55618b15c')")
                db.execSQL("PRAGMA user_version = 1")
                db.execSQL("INSERT INTO notes (id, text, createdAt) VALUES (1, 'keep note', 10)")
                db.execSQL("INSERT INTO list_items (id, listName, text, done) VALUES (1, 'shopping', 'milk', 0)")
                db.execSQL("INSERT INTO reminders (id, text, triggerAt, fired) VALUES (1, 'keep reminder', 20, 0)")
            }

            val db = Room.databaseBuilder(context, AppDatabase::class.java, name)
                .addMigrations(AppDatabase.MIGRATION_1_2)
                .build()
            try {
                assertEquals("keep note", db.noteDao().latest(5).single().text)
                assertEquals("milk", db.listItemDao().items("shopping").single().text)
                assertEquals("keep reminder", db.reminderDao().pending().single().text)

                val logId = db.actionLogDao().insert(
                    ActionLogEntity(
                        opType = ActionLogEntity.OP_CREATE_NOTE,
                        timestampMs = 30L,
                        outcome = ActionLogEntity.OUTCOME_SUCCESS,
                        targetTable = ActionLogEntity.TABLE_NOTES,
                        targetRowId = 1L,
                    ),
                )
                assertTrue(logId > 0)
                assertEquals(logId, db.actionLogDao().latestUndoable()?.id)
                db.toolPolicyDao().upsert(ToolPolicyEntity("call", "ASK_FIRST"))
                assertEquals("ASK_FIRST", db.toolPolicyDao().byName("call")?.policy)
            } finally {
                db.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
