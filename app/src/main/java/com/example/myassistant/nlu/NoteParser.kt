package com.example.myassistant.nlu

/** A parsed note command. [text] is only set for ADD. */
data class NoteCommand(val op: Op, val text: String = "") {
    enum class Op { ADD, READ, DELETE_LAST }
}

/** Pure parser for note phrases (no Android types). See docs/SPEC_INTENTS.md. */
object NoteParser {
    private val readPattern = Regex("""^(?:(read|show|list)\s+(my\s+)?notes?|what\s+was\s+my\s+last\s+note)$""")
    private val deleteLastPattern = Regex("""^delete\s+(my\s+)?last\s+note$""")
    private val addPattern = Regex("""^(note|take a note|make a note|write a note|save a note|jot down|write down)\s+(.+)$""")

    fun parse(text: String): NoteCommand? {
        val t = text.trim()
        if (readPattern.matches(t)) return NoteCommand(NoteCommand.Op.READ)
        if (deleteLastPattern.matches(t)) return NoteCommand(NoteCommand.Op.DELETE_LAST)
        addPattern.find(t)?.let { m ->
            val body = m.groupValues[2].trim()
            if (body.isNotEmpty()) return NoteCommand(NoteCommand.Op.ADD, body)
        }
        return null
    }
}
