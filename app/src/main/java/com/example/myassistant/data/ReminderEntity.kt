package com.example.myassistant.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "reminders")
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val triggerAt: Long,
    val fired: Boolean = false,
)

@Dao
interface ReminderDao {
    @Insert
    suspend fun insert(reminder: ReminderEntity): Long

    @Query("SELECT * FROM reminders WHERE fired = 0 ORDER BY triggerAt")
    suspend fun pending(): List<ReminderEntity>

    @Query("SELECT * FROM reminders ORDER BY fired ASC, triggerAt ASC")
    fun observeAll(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders ORDER BY fired ASC, triggerAt ASC")
    suspend fun all(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE triggerAt >= :start AND triggerAt < :end ORDER BY triggerAt")
    suspend fun between(start: Long, end: Long): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE id = :id")
    suspend fun byId(id: Long): ReminderEntity?

    @Query("SELECT * FROM reminders WHERE id = :id")
    fun observeById(id: Long): Flow<ReminderEntity?>

    @Query("UPDATE reminders SET fired = 1 WHERE id = :id")
    suspend fun markFired(id: Long): Int

    @Query("UPDATE reminders SET fired = 1 WHERE id = :id AND triggerAt = :triggerAt AND fired = 0")
    suspend fun claimDelivery(id: Long, triggerAt: Long): Int

    @Query("UPDATE reminders SET triggerAt = :newTime, fired = 0 WHERE id = :id AND triggerAt = :oldTime AND fired = 1")
    suspend fun postpone(id: Long, oldTime: Long, newTime: Long): Int

    @Query("DELETE FROM reminders WHERE id = :id AND triggerAt = :triggerAt AND fired = 1")
    suspend fun close(id: Long, triggerAt: Long): Int

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun delete(id: Long): Int

    @Query("DELETE FROM reminders")
    suspend fun deleteAll(): Int
}
