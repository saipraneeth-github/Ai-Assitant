package com.example.myassistant.nlu

/** A parsed list command. [listName] defaults to "shopping"; [item] is set for ADD/REMOVE. */
data class ListCommand(val op: Op, val listName: String = "shopping", val item: String = "") {
    enum class Op { ADD, REMOVE, READ, CLEAR }
}

/** Pure parser for shopping/to-do list phrases (no Android types). See docs/SPEC_INTENTS.md. */
object ListParser {
    private val addPattern = Regex("""^add\s+(.+?)\s+to\s+(?:my\s+)?(.*?)\s*list$""")
    private val removePattern = Regex("""^(?:remove|delete)\s+(.+?)\s+from\s+(?:my\s+)?(.*?)\s*list$""")
    private val readPattern = Regex("""^(?:what'?s\s+on|what\s+is\s+on|read|show)\s+(?:my\s+)?(.*?)\s*list$""")
    private val clearPattern = Regex("""^clear\s+(?:my\s+)?(.*?)\s*list$""")

    fun parse(text: String): ListCommand? {
        val t = text.trim()
        addPattern.find(t)?.let { m ->
            val item = m.groupValues[1].trim()
            if (item.isNotEmpty()) return ListCommand(ListCommand.Op.ADD, listName(m.groupValues[2]), item)
        }
        removePattern.find(t)?.let { m ->
            val item = m.groupValues[1].trim()
            if (item.isNotEmpty()) return ListCommand(ListCommand.Op.REMOVE, listName(m.groupValues[2]), item)
        }
        readPattern.find(t)?.let { m ->
            return ListCommand(ListCommand.Op.READ, listName(m.groupValues[1]))
        }
        clearPattern.find(t)?.let { m ->
            return ListCommand(ListCommand.Op.CLEAR, listName(m.groupValues[1]))
        }
        return null
    }

    private fun listName(raw: String): String = raw.trim().ifEmpty { "shopping" }
}
