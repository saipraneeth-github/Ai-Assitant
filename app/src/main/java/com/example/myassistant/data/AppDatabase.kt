package com.example.myassistant.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Local Room database for notes, list items, and reminders (T-022).
 * Schema is exported to app/schemas (see the ksp block in app/build.gradle.kts).
 * Data stays on the phone; allowBackup=false in the manifest.
 */
@Database(
    entities = [NoteEntity::class, ListItemEntity::class, ReminderEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao
    abstract fun listItemDao(): ListItemDao
    abstract fun reminderDao(): ReminderDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "myassistant.db",
            ).build().also { instance = it }
        }
    }
}
