package com.example.myassistant.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * PII-free action log (T-081). Only operation type, time, outcome, and an opaque target row id are
 * stored. Never put note text, reminder text, contact names, queries, or message bodies here.
 */
@Entity(tableName = "action_log")
data class ActionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val opType: String,
    val timestampMs: Long,
    val outcome: String,
    val targetTable: String? = null,
    val targetRowId: Long? = null,
    val undone: Boolean = false,
) {
    companion object {
        const val TABLE_NOTES = "notes"
        const val TABLE_REMINDERS = "reminders"
        const val OP_CREATE_NOTE = "CREATE_NOTE"
        const val OP_CREATE_REMINDER = "CREATE_REMINDER"
        const val OP_UNDO = "UNDO"
        const val OUTCOME_SUCCESS = "SUCCESS"
        const val OUTCOME_FAILED = "FAILED"
        const val OUTCOME_MISSING = "MISSING"
    }
}

@Dao
interface ActionLogDao {
    @Insert
    suspend fun insert(entry: ActionLogEntity): Long

    @Query(
        "SELECT * FROM action_log WHERE undone = 0 AND outcome = 'SUCCESS' " +
            "AND targetTable IN ('notes', 'reminders') AND targetRowId IS NOT NULL " +
            "ORDER BY timestampMs DESC, id DESC LIMIT 1",
    )
    suspend fun latestUndoable(): ActionLogEntity?

    @Query("UPDATE action_log SET undone = 1 WHERE id = :id AND undone = 0")
    suspend fun markUndone(id: Long): Int

    @Query("UPDATE action_log SET outcome = :outcome WHERE id = :id")
    suspend fun setOutcome(id: Long, outcome: String): Int

    @Query("SELECT * FROM action_log ORDER BY timestampMs DESC, id DESC LIMIT :limit")
    suspend fun latest(limit: Int): List<ActionLogEntity>

    @Query("SELECT * FROM action_log ORDER BY timestampMs DESC, id DESC LIMIT :limit")
    fun observeLatest(limit: Int): Flow<List<ActionLogEntity>>
}
