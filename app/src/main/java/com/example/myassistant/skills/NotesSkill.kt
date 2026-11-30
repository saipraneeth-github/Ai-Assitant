package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.NoteDao
import com.example.myassistant.data.NoteEntity
import com.example.myassistant.nlu.NoteParser

/** Saves, reads, and deletes local notes (T-023). Storage is Room; nothing leaves the phone. */
class NotesSkill(private val noteDao: NoteDao) : Skill {
    override val id = "note"

    override fun match(utterance: Utterance): Match? {
        val cmd = NoteParser.parse(utterance.text) ?: return null
        val slots = mutableMapOf("op" to cmd.op.name.lowercase())
        if (cmd.text.isNotEmpty()) slots["text"] = cmd.text
        return Match(1.0f, slots)
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse =
        when (match.slots["op"]) {
            "add" -> {
                noteDao.insert(NoteEntity(text = match.slots.getValue("text"), createdAt = System.currentTimeMillis()))
                AssistantResponse("Saved.")
            }
            "read" -> {
                val notes = noteDao.latest(5)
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
