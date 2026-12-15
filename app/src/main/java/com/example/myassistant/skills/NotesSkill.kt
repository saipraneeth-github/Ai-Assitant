package com.example.myassistant.skills

import androidx.room.withTransaction
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.ActionLogEntity
import com.example.myassistant.data.AppDatabase
import com.example.myassistant.data.NoteEntity
import com.example.myassistant.nlu.NoteCommand
import com.example.myassistant.nlu.NoteParser

/** Saves, reads, and deletes local notes. Creation is logged transactionally for undo (T-081). */
class NotesSkill(private val database: AppDatabase) : Skill {
    override val id = "note"

    private val noteDao = database.noteDao()

    override fun match(utterance: Utterance): Match? {
        if (looksLikeCapture(utterance.text)) return null
        val cmd = NoteParser.parse(utterance.raw)?.takeIf { it.op == NoteCommand.Op.ADD }
            ?: NoteParser.parse(utterance.text)?.takeUnless { it.op == NoteCommand.Op.ADD }
            ?: return null
        val slots = mutableMapOf("op" to cmd.op.name.lowercase())
        if (cmd.op == NoteCommand.Op.READ) slots["limit"] = cmd.readLimit.toString()
        if (cmd.text.isNotEmpty()) slots["text"] = cmd.text
        return Match(1.0f, slots)
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse =
        when (match.slots["op"]) {
            "add" -> {
                val text = match.slots.getValue("text")
                val logId = database.withTransaction {
                    val id = noteDao.insert(NoteEntity(text = text, createdAt = System.currentTimeMillis()))
                    database.actionLogDao().insert(
                        ActionLogEntity(
                            opType = ActionLogEntity.OP_CREATE_NOTE,
                            timestampMs = System.currentTimeMillis(),
                            outcome = ActionLogEntity.OUTCOME_SUCCESS,
                            targetTable = ActionLogEntity.TABLE_NOTES,
                            targetRowId = id,
                        ),
                    )
                }
                AssistantResponse("Saved.", undoActionId = logId)
            }
            "read" -> {
                val notes = noteDao.latest(if (match.slots["limit"] == "1") 1 else 5)
                if (notes.isEmpty()) {
                    AssistantResponse("You have no notes.")
                } else {
                    AssistantResponse(
                        spoken = notes.joinToString(". ") { it.text },
                        display = notes.joinToString("\n") { "• ${it.text}" },
                        keyPoints = notes.map { it.text },
                    )
                }
            }
            "delete_last" -> {
                val note = noteDao.latest(1).firstOrNull()
                if (note == null) AssistantResponse("You have no notes.") else AssistantResponse("Delete this note? ${note.text}", pending = Confirm(onYes = {
                    if (noteDao.deleteById(note.id) > 0) AssistantResponse("Deleted your note.")
                    else AssistantResponse("That note is already gone.")
                }))
            }
            else -> AssistantResponse(Spoken.failed("notes"))
        }
}
