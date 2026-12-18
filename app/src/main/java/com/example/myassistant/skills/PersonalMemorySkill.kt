package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.MemoryEditResult
import com.example.myassistant.data.PersonalMemoryStore
import java.io.IOException

class PersonalMemorySkill(private val store: PersonalMemoryStore) : Skill {
    override val id = "memory"

    private val remember = Regex("""remember\s+(?:that\s+)?(.+)""", RegexOption.IGNORE_CASE)
    private val recall = Regex("""what do you remember(?: about (.+))?""")

    override fun match(utterance: Utterance): Match? {
        val text = utterance.text
        if (text == "clear my memory" || text == "forget all memories") return Match(1f, mapOf("op" to "clear"))
        if (text == "remember" || text == "remember that") return Match(1f, mapOf("op" to "save"))
        recall.matchEntire(text)?.let {
            return Match(1f, mapOf("op" to "read", "keyword" to it.groupValues[1]))
        }
        val entry = remember.matchEntire(utterance.raw.trim())?.groupValues?.get(1) ?: return null
        return Match(1f, mapOf("op" to "save", "entry" to entry))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse = try {
        when (match.slots.getValue("op")) {
            "clear" -> AssistantResponse(
                spoken = "Clear all saved memories?",
                pending = Confirm(onYes = {
                    try {
                        AssistantResponse(if (store.clear()) "Saved memory cleared." else "You have no saved memories.")
                    } catch (_: IOException) {
                        AssistantResponse("I couldn't clear your saved memory.")
                    }
                }),
            )
            "read" -> {
                val keyword = match.slots.getValue("keyword")
                val memories = store.recall(keyword)
                if (memories.isEmpty()) {
                    AssistantResponse(if (keyword.isEmpty()) "You have no saved memories." else "I didn't find a matching memory.")
                } else {
                    AssistantResponse(
                        spoken = memories.joinToString(". "),
                        display = memories.joinToString("\n") { "• $it" },
                    )
                }
            }
            else -> {
                val entry = match.slots["entry"]
                if (entry.isNullOrBlank()) {
                    AssistantResponse("What would you like me to remember?")
                } else {
                    when (store.addResult(entry)) {
                        MemoryEditResult.SAVED -> AssistantResponse("Saved to memory.")
                        MemoryEditResult.DUPLICATE -> AssistantResponse("This fact is already saved.")
                        else -> AssistantResponse("What would you like me to remember?")
                    }
                }
            }
        }
    } catch (_: IOException) {
        AssistantResponse("I couldn't access your saved memory.")
    }
}
