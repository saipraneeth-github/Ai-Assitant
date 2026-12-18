package com.example.myassistant.skills

import android.content.Context
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.ListItemDao
import com.example.myassistant.data.ListItemEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShoppingTripTest {
    @Test fun checking_off_an_item_updates_the_next_store_briefing() = runTest {
        val rows = mutableListOf<ListItemEntity>()
        var nextId = 1L
        val dao = object : ListItemDao {
            override suspend fun insert(item: ListItemEntity): Long {
                val id = nextId++
                rows += item.copy(id = id)
                return id
            }
            override suspend fun all(): List<ListItemEntity> = rows.toList()
            override suspend fun items(listName: String) = rows.filter { it.listName == listName }
            override suspend fun setDone(id: Long, done: Boolean): Int {
                val index = rows.indexOfFirst { it.id == id }
                rows[index] = rows[index].copy(done = done)
                return 1
            }
            override suspend fun removeItem(listName: String, text: String): Int {
                val index = rows.indexOfFirst { it.listName == listName && it.text == text }
                if (index < 0) return 0
                rows.removeAt(index)
                return 1
            }
            override suspend fun clear(listName: String): Int = error("unexpected clear")
        }
        val ctx = object : SkillContext { override val appContext: Context get() = error("unexpected Android access") }
        val skill = ListsSkill(dao)
        suspend fun ask(text: String) = Utterance(text).let { skill.run(ctx, it, checkNotNull(skill.match(it))) }
        ask("Add A.B to my Work list.")
        ask("Add AB to my Work list")
        assertEquals(listOf("A.B", "AB"), ask("Read my Work list").keyPoints)
        ask("Remove A.B from my Work list")
        assertEquals(listOf("AB"), ask("Read my Work list").keyPoints)
        ask("Add milk and rice to shopping list")
        assertEquals(listOf("milk", "rice"), ask("Read my shopping list").keyPoints)
        assertEquals("Removed milk.", ask("Remove milk from shopping list").spoken)
        assertEquals(listOf("rice"), ask("Read my shopping list").keyPoints)
        ask("Remove rice from shopping list")
        ask("Add milk, rice, and Bread to my shopping list")
        assertEquals(listOf("milk", "rice", "Bread"), ask("Read my shopping list").keyPoints)
        ask("Remove Bread from my shopping list")
        ask("Add plan and review to work list")
        assertEquals(listOf("AB", "plan and review"), ask("Read my work list").keyPoints)
        assertEquals(listOf("milk", "rice"), ask("I'm at the store").keyPoints)
        ask("Check off milk on my shopping list")
        assertEquals(listOf("rice"), ask("What do I still need to buy?").keyPoints)
        assertTrue(ask("Check off milk on my shopping list").spoken.contains("already"))
    }
}
