package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.nlu.ListParser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ShoppingReadRoutingTest {
    private val dispatched = mutableListOf<String>()
    private val listSkill = object : Skill {
        override val id = "list"
        override fun match(utterance: Utterance): Match? {
            val command = ListParser.parse(utterance.text) ?: return null
            return Match(1f, mapOf("op" to command.op.name.lowercase(), "listName" to command.listName))
        }

        override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
            dispatched += match.slots.getValue("op")
            return AssistantResponse("Synthetic pending groceries")
        }
    }

    @Test fun store_question_uses_production_deterministic_routing_before_model() = runTest {
        val router = SkillRouter(listOf(listSkill), localFallback = { _, _ -> error("No model needed for this read") })
        val response = router.handle(stubContext, Utterance(storeQuestion))
        assertEquals("Synthetic pending groceries", response.spoken)
        assertNull(response.pending)
        assertEquals(listOf("remaining"), dispatched)
    }

    @Test fun known_list_read_only_accepts_the_same_operation_and_list() = runTest {
        val registry = LocalToolRegistry(phoneSkillDelegation(listOf(listSkill)))
        assertNull(registry.delegate(storeQuestion, "check off milk on my shopping list"))
        assertNull(registry.delegate(storeQuestion, "clear my shopping list"))
        assertNull(registry.delegate(storeQuestion, "read my to do list"))
        val accepted = registry.delegate(storeQuestion, "what do I still need to buy")
        assertNotNull(accepted)
        assertNull(accepted?.pending)
        assertEquals(listOf("remaining"), dispatched)
    }

    @Test fun even_unmatched_list_questions_cannot_propose_a_write_but_reported_pickup_still_can() = runTest {
        val registry = LocalToolRegistry(phoneSkillDelegation(listOf(listSkill)))
        val checkOff = "check off milk on my shopping list"
        listOf(
            "Did I pick up milk?",
            "Which items did I put in my basket?",
            "Could you tell me whether I already bought milk?",
            "Check whether milk is already checked off.",
            "Do not check off milk on my shopping list.",
            "I'm here. What else am I supposed to get?",
        ).forEach { assertNull(it, registry.delegate(it, checkOff)) }
        val preview = registry.delegate("The milk is already in my basket", checkOff)
        assertNotNull(preview?.pending)
        assertEquals(emptyList<String>(), dispatched)
    }

    private suspend fun LocalToolRegistry.delegate(original: String, proposedCommand: String): AssistantResponse? {
        val request = Utterance(original)
        return dispatch(
            """{"intent":"phone_skill","skill":"list","command":"$proposedCommand"}""",
            stubContext,
            request,
            request.text,
        )
    }

    private companion object {
        const val storeQuestion = "I'm by the supermarket shelves. What was I supposed to pick up?"
    }
}
