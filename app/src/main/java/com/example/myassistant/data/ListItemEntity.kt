package com.example.myassistant.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query

@Entity(tableName = "list_items")
data class ListItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val listName: String,
    val text: String,
    val done: Boolean = false,
)

@Dao
interface ListItemDao {
    @Insert
    suspend fun insert(item: ListItemEntity): Long

    @androidx.room.Transaction
    suspend fun addItems(items: List<ListItemEntity>) {
        for (item in items) insert(item)
    }

    @Query("SELECT * FROM list_items ORDER BY id DESC")
    suspend fun all(): List<ListItemEntity>

    @Query("SELECT * FROM list_items WHERE listName = :listName ORDER BY id")
    suspend fun items(listName: String): List<ListItemEntity>

    @Query("DELETE FROM list_items WHERE id = (SELECT id FROM list_items WHERE listName = :listName AND text = :text COLLATE NOCASE ORDER BY (text = :text) DESC, id LIMIT 1)")
    suspend fun removeItem(listName: String, text: String): Int

    @Query("DELETE FROM list_items WHERE listName = :listName")
    suspend fun clear(listName: String): Int

    @Query("UPDATE list_items SET done = :done WHERE id = :id")
    suspend fun setDone(id: Long, done: Boolean): Int
}
