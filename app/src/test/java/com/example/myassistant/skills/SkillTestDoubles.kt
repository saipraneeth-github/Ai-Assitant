package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.NoteDao
import com.example.myassistant.data.NoteEntity
import com.example.myassistant.data.ReminderDao
import com.example.myassistant.data.ReminderEntity

/** In-memory NoteDao for JVM skill tests (no Room runtime in the sandbox harness). */
class TestNoteDao : NoteDao {
    val rows = mutableListOf<NoteEntity>()
    private var nextId = 1L
    override suspend fun insert(note: NoteEntity): Long {
        val id = nextId++
        rows += note.copy(id = id)
        return id
    }
    override suspend fun latest(limit: Int): List<NoteEntity> =
        rows.sortedWith(compareByDescending<NoteEntity> { it.createdAt }.thenByDescending { it.id }).take(limit)
    override suspend fun deleteLast(): Int {
        val last = latest(1).firstOrNull() ?: return 0
        rows.remove(last)
        return 1
    }
    override suspend fun deleteById(id: Long): Int {
        val before = rows.size
        rows.removeAll { it.id == id }
        return before - rows.size
    }
    override suspend fun count(): Int = rows.size
}

/** In-memory ReminderDao for JVM skill tests. */
class TestReminderDao : ReminderDao {
    val rows = mutableListOf<ReminderEntity>()
    private var nextId = 1L
    override suspend fun insert(reminder: ReminderEntity): Long {
        val id = nextId++
        rows += reminder.copy(id = id)
        return id
    }
    override suspend fun pending(): List<ReminderEntity> = rows.filter { !it.fired }.sortedBy { it.triggerAt }
    override fun observeAll(): kotlinx.coroutines.flow.Flow<List<ReminderEntity>> =
        kotlinx.coroutines.flow.flowOf(rows.sortedWith(compareBy<ReminderEntity> { it.fired }.thenBy { it.triggerAt }))
    override suspend fun all(): List<ReminderEntity> =
        rows.sortedWith(compareBy<ReminderEntity> { it.fired }.thenBy { it.triggerAt })
    override suspend fun between(start: Long, end: Long): List<ReminderEntity> =
        rows.filter { it.triggerAt in start until end }.sortedBy { it.triggerAt }
    override suspend fun byId(id: Long): ReminderEntity? = rows.firstOrNull { it.id == id }
    override fun observeById(id: Long): kotlinx.coroutines.flow.Flow<ReminderEntity?> = error("Unexpected observation")
    override suspend fun claimDelivery(id: Long, triggerAt: Long, now: Long): Int = error("Unexpected delivery")
    override suspend fun recordNotification(id: Long, attempt: Long, sent: Boolean): Int = error("Unexpected delivery")
    override suspend fun movePending(id: Long, oldTime: Long, title: String, newTime: Long): Int = error("Unexpected move")
    override suspend fun postpone(id: Long, oldTime: Long, newTime: Long): Int = error("Unexpected postpone")
    override suspend fun close(id: Long, triggerAt: Long): Int = error("Unexpected close")
    override suspend fun markFired(id: Long): Int {
        val index = rows.indexOfFirst { it.id == id }
        if (index < 0) return 0
        rows[index] = rows[index].copy(fired = true)
        return 1
    }
    override suspend fun delete(id: Long): Int {
        val before = rows.size
        rows.removeAll { it.id == id }
        return before - rows.size
    }
    override suspend fun deleteUnchanged(id: Long, time: Long, fired: Boolean, title: String): Int =
        if (byId(id)?.let { it.triggerAt == time && it.fired == fired && it.text == title } == true) delete(id) else 0
    override suspend fun deleteAll(): Int {
        val before = rows.size
        rows.clear()
        return before
    }
}

/** Records every run() dispatch so tests can assert exactly what was written, and when. */
class RecordingSkill(override val id: String, private val reply: String = "Saved.") : Skill {
    data class Call(val utterance: String, val slots: Map<String, String>)
    val calls = mutableListOf<Call>()
    override fun match(utterance: Utterance): Match? = null
    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        calls += Call(utterance.text, match.slots)
        return AssistantResponse(reply)
    }
}

/** A routine step double: always matches, records the command text, returns a fixed status. */
class StepSkill(override val id: String, private val reply: String) : Skill {
    val calls = mutableListOf<String>()
    override fun match(utterance: Utterance): Match = Match(1f)
    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        calls += utterance.text
        return AssistantResponse(reply)
    }
}
