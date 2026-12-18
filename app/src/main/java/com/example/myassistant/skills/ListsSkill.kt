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
        val cmd = ListParser.parseItem(utterance.raw)
            ?: ListParser.parse(utterance.text)?.takeIf { it.item.isEmpty() }
            ?: return null
        val slots = mutableMapOf("op" to cmd.op.name.lowercase(), "listName" to cmd.listName)
        if (cmd.item.isNotEmpty()) slots["item"] = cmd.item
        return Match(1.0f, slots)
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val listName = match.slots.getValue("listName")
        return when (match.slots["op"]) {
            "add" -> {
                val item = match.slots.getValue("item")
                val items = ListParser.additions(listName, item)
                listItemDao.addItems(items.map { ListItemEntity(listName = listName, text = it) })
                AssistantResponse("Added ${items.joinToString(", ")}.")
            }
            "remaining" -> {
                val pending = listItemDao.items(listName).filterNot { it.done }.map { it.text }
                if (pending.isEmpty()) AssistantResponse("Everything on your shopping list is checked off or your list is empty.")
                else AssistantResponse("Still to buy: ${pending.joinToString(", ")}.", display = "Still to buy", keyPoints = pending)
            }
            "check" -> {
                val item = match.slots.getValue("item")
                val rows = listItemDao.items(listName).filter { it.text.equals(item, ignoreCase = true) }
                val open = rows.firstOrNull { !it.done }
                when {
                    rows.isEmpty() -> AssistantResponse("I couldn't find $item on your $listName list.")
                    open == null -> AssistantResponse("$item is already checked off.")
                    listItemDao.setDone(open.id, true) > 0 -> AssistantResponse("Checked off $item.")
                    else -> AssistantResponse("Your list changed. Read it again to check what's left.")
                }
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
