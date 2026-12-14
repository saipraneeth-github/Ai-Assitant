package com.example.myassistant.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Local Room database for notes, list items, reminders, action history, and tool policies.
 * Schema is exported to app/schemas (see the ksp block in app/build.gradle.kts).
 * Data stays on the phone; allowBackup=false in the manifest.
 */
@Database(
    entities = [
        NoteEntity::class,
        ListItemEntity::class,
        ReminderEntity::class,
        ActionLogEntity::class,
        ToolPolicyEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao
    abstract fun listItemDao(): ListItemDao
    abstract fun reminderDao(): ReminderDao
    abstract fun actionLogDao(): ActionLogDao
    abstract fun toolPolicyDao(): ToolPolicyDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        /** Explicit v1 → v2 migration (T-081). Never use fallbackToDestructiveMigration(). */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `action_log` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`opType` TEXT NOT NULL, " +
                        "`timestampMs` INTEGER NOT NULL, " +
                        "`outcome` TEXT NOT NULL, " +
                        "`targetTable` TEXT, " +
                        "`targetRowId` INTEGER, " +
                        "`undone` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `tool_policies` (" +
                        "`toolName` TEXT NOT NULL, " +
                        "`policy` TEXT NOT NULL, " +
                        "PRIMARY KEY(`toolName`))",
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reminders ADD COLUMN triggeredAt INTEGER")
                db.execSQL("ALTER TABLE reminders ADD COLUMN notificationRequested INTEGER")
            }
        }

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "myassistant.db",
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { instance = it }
        }
    }
}
