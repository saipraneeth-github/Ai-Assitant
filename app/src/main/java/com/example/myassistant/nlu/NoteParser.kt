package com.example.myassistant.nlu

/** A parsed note command. [text] is only set for ADD. */
data class NoteCommand(val op: Op, val text: String = "", val readLimit: Int = 5) {
    enum class Op { ADD, READ, DELETE_LAST }
}

/** Pure parser for note phrases (no Android types). See docs/SPEC_INTENTS.md. */
object NoteParser {
    private val readPattern = Regex("""^(?:(read|show|list)\s+(my\s+)?notes?|what\s+was\s+my\s+last\s+note)$""")
    private val deleteLastPattern = Regex("""^delete\s+(my\s+)?last\s+note$""")
    // Match the command case-insensitively without modifying the captured note body.
    private val addPattern = Regex(
        """^(note|(?:take|make|write|save)\s+a\s+note|jot\s+down|write\s+down)(?:[,:]\s*|\s+)(.+)$""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    fun parse(text: String): NoteCommand? {
        val t = text.trim()
        if (readPattern.matches(t)) return NoteCommand(NoteCommand.Op.READ, readLimit = if (t.endsWith("note")) 1 else 5)
        if (deleteLastPattern.matches(t)) return NoteCommand(NoteCommand.Op.DELETE_LAST)
        addPattern.find(t)?.let { m ->
            val body = m.groupValues[2].trim()
            if (body.isNotEmpty()) return NoteCommand(NoteCommand.Op.ADD, body)
        }
        return null
    }
}
