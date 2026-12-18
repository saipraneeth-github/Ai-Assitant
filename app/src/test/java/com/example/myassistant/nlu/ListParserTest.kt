package com.example.myassistant.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ListParserTest {
    @Test fun mixed_shopping_items_keep_quantities_and_quoted_names() {
        assertEquals(listOf("1,000 g rice", "mac and cheese", "milk"),
            ListParser.additions("shopping", "1,000 g rice, \"mac and cheese\", and milk"))
        assertEquals("mac and cheese", p("remove \"mac and cheese\" from shopping list")?.item)
        assertEquals(listOf("fix and test"), ListParser.additions("work", "fix and test"))
    }
    private fun p(s: String) = ListParser.parse(s)

    @Test fun store_trip_reads_remaining_items() =
        assertEquals(ListCommand(ListCommand.Op.REMAINING), p("i'm at the store"))

    @Test fun check_off_item_requires_an_explicit_list() {
        assertEquals(ListCommand(ListCommand.Op.CHECK, "shopping", "brown rice"), p("check off brown rice on my shopping list"))
        assertNull(p("check off brown rice"))
    }

    @Test fun add_to_shopping() = assertEquals(ListCommand(ListCommand.Op.ADD, "shopping", "eggs"), p("add eggs to my shopping list"))
    @Test fun add_default_list() = assertEquals(ListCommand(ListCommand.Op.ADD, "shopping", "eggs"), p("add eggs to my list"))
    @Test fun add_named_list() = assertEquals(ListCommand(ListCommand.Op.ADD, "grocery", "milk"), p("add milk to my grocery list"))
    @Test fun read_shopping() = assertEquals(ListCommand(ListCommand.Op.READ, "shopping"), p("what's on my shopping list"))
    @Test fun read_what_is() = assertEquals(ListCommand(ListCommand.Op.READ, "shopping"), p("what is on my shopping list"))
    @Test fun read_default() = assertEquals(ListCommand(ListCommand.Op.READ, "shopping"), p("read my list"))
    @Test fun remove_item() = assertEquals(ListCommand(ListCommand.Op.REMOVE, "shopping", "eggs"), p("remove eggs from my shopping list"))
    @Test fun delete_item() = assertEquals(ListCommand(ListCommand.Op.REMOVE, "shopping", "eggs"), p("delete eggs from my shopping list"))
    @Test fun clear_list() = assertEquals(ListCommand(ListCommand.Op.CLEAR, "shopping"), p("clear my shopping list"))
    @Test fun clear_named() = assertEquals(ListCommand(ListCommand.Op.CLEAR, "todo"), p("clear my todo list"))

    @Test fun store_context_reads_pending_purchases_without_guessing_an_item() {
        listOf(
            "i'm by the supermarket shelves. what was i supposed to pick up?",
            "i’m at the grocery store, what do i still need to buy?",
            "we're in the supermarket what were we supposed to get",
            "just got to the market what should i pick up",
            "what's left on my shopping list",
            "what do i still have to get",
        ).forEach { assertEquals(it, ListCommand(ListCommand.Op.REMAINING), p(it)) }
    }

    @Test fun only_open_ended_remaining_shopping_questions_are_read_as_lists() {
        listOf(
            "what was i supposed to pick up",
            "i'm at the supermarket what should i pick up for dinner",
            "i'm by the supermarket shelves did i pick up milk",
            "i'm at the supermarket what did i pick up",
            "i'm at the store call mom",
            "can i buy milk here",
            "what's left on my moving list",
            "what was the supermarket supposed to pick up",
        ).forEach { assertNull(it, p(it)) }
        assertEquals(ListCommand(ListCommand.Op.CHECK, item = "milk"), p("picked up milk"))
    }

    // negatives
    @Test fun unrelated() = assertNull(p("call mom"))
    @Test fun no_list_word() = assertNull(p("add eggs"))
    @Test fun question() = assertNull(p("what is a list"))
}
