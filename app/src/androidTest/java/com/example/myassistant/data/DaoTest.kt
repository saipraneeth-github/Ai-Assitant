package com.example.myassistant.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented DAO test (T-022). Runs on a device/emulator:
 *   ./gradlew :app:connectedDebugAndroidTest
 * Uses an in-memory database so it never touches real data.
 */
@RunWith(AndroidJUnit4::class)
class DaoTest {
    private lateinit var db: AppDatabase

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun note_insert_read_deleteLast() = runBlocking {
        val dao = db.noteDao()
        dao.insert(NoteEntity(text = "buy milk", createdAt = 1L))
        dao.insert(NoteEntity(text = "call bank", createdAt = 2L))
        val latest = dao.latest(5)
        assertEquals(2, latest.size)
        assertEquals("call bank", latest[0].text)
        assertEquals(2, dao.count())
        dao.deleteLast()
        assertEquals(1, dao.count())
        assertEquals("buy milk", dao.latest(5)[0].text)
    }

    @Test
    fun list_item_add_read_remove_clear() = runBlocking {
        val dao = db.listItemDao()
        dao.insert(ListItemEntity(listName = "shopping", text = "eggs"))
        dao.insert(ListItemEntity(listName = "shopping", text = "milk"))
        assertEquals(2, dao.items("shopping").size)
        dao.removeItem("shopping", "eggs")
        val remaining = dao.items("shopping")
        assertEquals(1, remaining.size)
        assertEquals("milk", remaining[0].text)
        dao.clear("shopping")
        assertEquals(0, dao.items("shopping").size)
    }

    @Test
    fun reminder_insert_pending_fire() = runBlocking {
        val dao = db.reminderDao()
        val id = dao.insert(ReminderEntity(text = "stretch", triggerAt = 100L))
        assertEquals(1, dao.pending().size)
        dao.markFired(id)
        assertEquals(0, dao.pending().size)
        assertTrue(dao.byId(id)?.fired == true)
    }
}
