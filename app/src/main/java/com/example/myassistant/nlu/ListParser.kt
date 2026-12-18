package com.example.myassistant.nlu

/** A parsed list command. [listName] defaults to "shopping"; [item] is set for ADD/REMOVE. */
data class ListCommand(val op: Op, val listName: String = "shopping", val item: String = "") {
    enum class Op { ADD, REMOVE, READ, CLEAR, CHECK, REMAINING }
}

/** Pure parser for shopping/to-do list phrases (no Android types). See docs/SPEC_INTENTS.md. */
object ListParser {
    private val token = Regex("""(?i)"|(?<!\d),|,(?!\d)|(?<=[\s,])and(?=\s)""")

    private fun unquote(value: String) =
        if (value.count { it == '"' } == 2) value.removeSurrounding("\"").trim().ifBlank { value } else value

    // Keep tasks and quoted product names intact, including "mac and cheese".
    fun additions(listName: String, item: String): List<String> {
        if (listName !in setOf("shopping", "grocery", "groceries")) return listOf(unquote(item))
        var quoted = false
        var start = 0
        val items = mutableListOf<String>()
        fun addUntil(end: Int) {
            val value = item.substring(start, end).trim()
            if (value.isNotEmpty()) items += unquote(value)
        }
        for (match in token.findAll(item)) {
            if (match.value == "\"") quoted = !quoted
            else if (!quoted) {
                addUntil(match.range.first)
                start = match.range.last + 1
            }
        }
        if (quoted) return listOf(item)
        addUntil(item.length)
        return items.ifEmpty { listOf(item) }
    }

    private val addPattern = Regex("""(?i)^(?:add|put)\s+(.+?)\s+(?:to|on)\s+(?:my\s+)?(.*?)\s*(?:list|groceries)$""")
    private val removePattern = Regex("""(?i)^(?:remove|delete)\s+(.+?)\s+from\s+(?:my\s+)?(.*?)\s*list$""")
    private val readPattern = Regex("""^(?:what'?s\s+on|what\s+is\s+on|read|show)\s+(?:my\s+)?(.*?)\s*list$""")
    private val clearPattern = Regex("""^clear\s+(?:my\s+)?(.*?)\s*list$""")

    private val remainingShoppingQuestion = Regex(
        """^(?:what (?:do (?:i|we) (?:still )?(?:need|have) to|(?:was|were) (?:i|we) supposed to|should (?:i|we)) (?:still )?(?:buy|get|pick up)(?: (?:here|at the store))?|what(?:'s| is) (?:still )?left (?:to buy|on (?:my |our )?shopping list))$""",
    )
    private val storeContext = Regex(
        """^(?:(?:i(?:'m| am)|we(?:'re| are)) (?:currently |already )?(?:at|by|in|inside)|just (?:got to|arrived at)) (?:the |a |my )?(?:supermarket|grocery store|market|store)(?: (?:aisles?|shelves?))? """,
    )
    private val explicitShoppingRead = Regex(
        """^(?:what do (?:i|we) (?:still )?(?:need|have) to buy|what(?:'s| is) (?:still )?left (?:to buy|on (?:my |our )?shopping list)|what (?:do (?:i|we) still (?:need|have) to|should (?:i|we) still) (?:buy|get|pick up))$""",
    )

    private fun isRemainingShoppingQuestion(text: String): Boolean {
        val withoutStore = text.replaceFirst(storeContext, "")
        return if (withoutStore != text) remainingShoppingQuestion.matches(withoutStore)
        else explicitShoppingRead.matches(text)
    }

    /** Keep item content out of command normalization, especially periods inside identifiers. */
    fun parseItem(raw: String): ListCommand? {
        val t = raw.trim().trimEnd('.', ',', '!', '?').trimEnd()
        for ((pattern, op) in listOf(
            addPattern to ListCommand.Op.ADD, removePattern to ListCommand.Op.REMOVE, checkPattern to ListCommand.Op.CHECK,
        )) {
            val match = pattern.matchEntire(t) ?: continue
            val item = match.groupValues[1].ifBlank { match.groupValues.getOrNull(3).orEmpty() }.trim()
            if (item.isNotEmpty()) return ListCommand(op, listName(match.groupValues[2].lowercase()),
                if (op == ListCommand.Op.ADD) item else unquote(item))
        }
        return null
    }

    fun parse(text: String): ListCommand? {
        val t = text.trim().replace('’', '\'')
        val shoppingQuestion = t.replace(Regex("""[.!?,;]+"""), " ").replace(Regex("""\s+"""), " ").trim()
        if (shoppingQuestion in setOf("i'm at the store", "i am at the store", "shopping list") ||
            isRemainingShoppingQuestion(shoppingQuestion)
        ) {
            return ListCommand(ListCommand.Op.REMAINING)
        }
        parseItem(t)?.let { return it }
        readPattern.find(t)?.let { m ->
            return ListCommand(ListCommand.Op.READ, listName(m.groupValues[1]))
        }
        clearPattern.find(t)?.let { m ->
            return ListCommand(ListCommand.Op.CLEAR, listName(m.groupValues[1]))
        }
        return null
    }

    private fun listName(raw: String): String = raw.trim().ifEmpty { "shopping" }
    private val checkPattern = Regex("""(?i)^(?:check off (.+?) (?:on|from) (?:my )?(.*?)\s*list|(?:bought|picked up)\s+(.+?)())$""")
}
