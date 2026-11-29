package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.ListItemDao
import com.example.myassistant.data.ListItemEntity
import com.example.myassistant.nlu.ListParser

/** Shopping / to-do lists (T-024). Clearing a list asks for confirmation via [Confirm]. */
class ListsSkill(private val listItemDao: ListItemDao) : Skill {
    override val id = "list"

    override fun match(utterance: Utterance): Match? {
        val cmd = ListParser.parse(utterance.text) ?: return null
        val slots = mutableMapOf("op" to cmd.op.name.lowercase(), "listName" to cmd.listName)
        if (cmd.item.isNotEmpty()) slots["item"] = cmd.item
        return Match(1.0f, slots)
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val listName = match.slots.getValue("listName")
        return when (match.slots["op"]) {
            "add" -> {
                val item = match.slots.getValue("item")
                listItemDao.insert(ListItemEntity(listName = listName, text = item))
                AssistantResponse("Added $item.")
            }
            "read" -> {
                val items = listItemDao.items(listName)
                if (items.isEmpty()) {
                    AssistantResponse("Your $listName list is empty.")
                } else {
                    AssistantResponse(
                        spoken = items.joinToString(". ") { it.text },
                        display = items.joinToString("\n") { "• ${it.text}" },
                        keyPoints = items.map { it.text },
                    )
                }
            }
            "remove" -> {
                val item = match.slots.getValue("item")
                if (listItemDao.removeItem(listName, item) > 0) AssistantResponse("Removed $item.")
                else AssistantResponse("I couldn't find $item on your $listName list.")
            }
            "clear" -> AssistantResponse(
                spoken = "Clear your $listName list?",
                pending = Confirm(onYes = {
                    listItemDao.clear(listName)
                    AssistantResponse("Cleared your $listName list.")
                }),
            )
            else -> AssistantResponse(Spoken.failed("lists"))
        }
    }
}
