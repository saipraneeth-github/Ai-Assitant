package com.example.myassistant.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Persisted per-tool override (T-081). [policy] is AUTO_RUN, ASK_FIRST, or DISABLED. */
@Entity(tableName = "tool_policies")
data class ToolPolicyEntity(
    @PrimaryKey val toolName: String,
    val policy: String,
)

@Dao
interface ToolPolicyDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(policy: ToolPolicyEntity)

    @Query("SELECT * FROM tool_policies WHERE toolName = :toolName")
    suspend fun byName(toolName: String): ToolPolicyEntity?

    @Query("SELECT * FROM tool_policies ORDER BY toolName")
    suspend fun all(): List<ToolPolicyEntity>

    @Query("SELECT * FROM tool_policies ORDER BY toolName")
    fun observeAll(): Flow<List<ToolPolicyEntity>>
}
