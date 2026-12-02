package com.example.myassistant.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ListParserTest {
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

    // negatives
    @Test fun unrelated() = assertNull(p("call mom"))
    @Test fun no_list_word() = assertNull(p("add eggs"))
    @Test fun question() = assertNull(p("what is a list"))
}
