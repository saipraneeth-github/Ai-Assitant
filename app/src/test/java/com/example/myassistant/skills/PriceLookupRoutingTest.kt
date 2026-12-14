package com.example.myassistant.skills

import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.FakeLlmEngine
import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.nlu.PriceLookupIntent
import com.example.myassistant.web.SearchCache
import com.example.myassistant.web.SearchResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PriceLookupRoutingTest {
    private class Harness(
        private val enableLookups: Boolean = true,
        requireApproval: Boolean = false,
    ) {
        val sent = mutableListOf<String>()
        val model = FakeLlmEngine(listOf("Fixture local answer."))
        lateinit var local: OfflineAnswer
            private set
        val router: SkillRouter

        init {
            val web = WebSkill(
                lookupsEnabled = { enableLookups },
                isOnline = { true },
                providers = {
                    listOf(LookupProvider("Fixture Search") { query ->
                        sent += query
                        SearchResult("Synthetic price result.", emptyList(), emptyList())
                    })
                },
                cache = SearchCache(),
                requireConfirmation = { requireApproval },
                onSearchSubmitted = { local.recordSubmittedWebQuery(it) },
            )
            local = OfflineAnswer(
                model,
                lookupsEnabled = { enableLookups },
                lookup = { ctx, question -> web.offerLookup(ctx, question) },
                confirmLookup = { ctx, question -> web.offerLookup(ctx, question, forceConfirmation = true) },
            )
            val note = object : Skill {
                override val id = "test_note"
                override fun match(utterance: Utterance) = Match(1f).takeIf { utterance.text.startsWith("note ") }
                override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match) =
                    AssistantResponse("Synthetic note.")
            }
            router = SkillRouter(
                listOf(note, CalculatorSkill()),
                localFallback = local::priceAnswerIfApplicable,
                offlineAnswer = local::answer,
                hasConversationContext = local::hasContext,
                onDirectTurnStarted = local::beginTurn,
                onTurnCompleted = { text, response ->
                    if (response.origin != AnswerOrigin.GEMMA) local.recordTurn(text, response.display)
                },
            )
        }

        suspend fun ask(question: String, origin: InputOrigin = InputOrigin.DIRECT_USER) =
            router.handle(stubContext, Utterance(question, origin))

        suspend fun approve(offer: AssistantResponse) =
            router.handle(stubContext, Utterance("yes"), checkNotNull(offer.pending))
    }

    @Test
    fun screenshot_price_turns_ground_in_submitted_subject_and_require_single_exact_query_approval() = runTest {
        val h = Harness(requireApproval = true)
        val first = h.ask("What is the gold price in India in INR today?")
        assertTrue(h.sent.isEmpty())
        h.approve(first)
        val compare = h.ask("how much was it yesterday compared to today?")
        assertEquals("Fixture Search will receive this query:\ngold price in India in INR for yesterday compared to today", compare.display)
        assertEquals(1, h.sent.size)
        assertEquals("Synthetic price result.", h.approve(compare).spoken)

        val difference = h.ask("So, what was the price difference?")
        assertEquals(compare.display, difference.display)
        h.approve(difference)

        val dated = h.ask("I was just telling you to check 9 December price.")
        assertEquals("Fixture Search will receive this query:\ngold price in India in INR for 9 December", dated.display)
        assertEquals(3, h.sent.size)
        assertEquals("Synthetic price result.", h.approve(dated).spoken)
        assertEquals(4, h.sent.size)
        assertEquals(0, h.model.loadCount)
    }

    @Test
    fun screenshot_turns_without_submitted_subject_ask_for_the_item_and_do_not_look_up() = runTest {
        for (question in listOf(
            "how much was it yesterday compared to today?",
            "So, what was the price difference?",
            "I was just telling you to check 9 December price.",
        )) {
            val h = Harness()
            val response = h.ask(question)
            assertTrue(question, response.spoken.startsWith("Which item or asset"))
            assertNull(response.pending)
            assertTrue(h.sent.isEmpty())
            assertEquals(0, h.model.loadCount)
        }
    }

    @Test
    fun only_current_public_price_turns_can_supply_context_and_auto_still_asks_for_combined_query() = runTest {
        val h = Harness()
        h.ask("What is the copper price in London in GBP today?")
        val offer = h.ask("how much was it yesterday compared to today?")
        assertNotNull(offer.pending)
        assertEquals(1, h.sent.size)
        h.router.handle(stubContext, Utterance("yes", InputOrigin.EXTERNAL_CONTENT), offer.pending)
        assertEquals(1, h.sent.size)

        h.ask("note fixture-private-29 with the latest equipment price")
        assertTrue(h.ask("I was just telling you to check 9 December price.").spoken.startsWith("Which item or asset"))
        h.local.hydrateContext(listOf("gold price in India" to "Synthetic stored quote."))
        assertTrue(h.ask("So, what was the price difference?").spoken.startsWith("Which item or asset"))
        assertEquals(1, h.sent.size)
    }

    @Test
    fun date_scope_missing_dates_and_network_private_controls_do_not_guess() = runTest {
        val h = Harness()
        h.ask("What is Brent oil price in London in GBP today?")
        val noDates = h.ask("So, what was the price difference?")
        assertTrue(noDates.spoken.startsWith("Which two dates"))
        assertNull(noDates.pending)
        h.ask("What is Brent oil price in London in GBP today?")
        val override = h.ask("Check 2026-12-09 price in USD.")
        assertEquals("Fixture Search will receive this query:\nBrent oil price in USD for 2026-12-09", override.display)
        assertFalse(override.display.contains("GBP"))
        assertEquals(2, h.sent.size)
        h.ask("Check the price of my watch today, account number 123456789.")
        assertTrue(h.ask("What price did I pay yesterday?").spoken.contains("personal details"))
        assertEquals(2, h.sent.size)

        val disabled = Harness(enableLookups = false)
        assertTrue(disabled.ask("What is the current price of copper?").spoken.contains("offline"))
        assertTrue(disabled.sent.isEmpty())
        assertEquals(0, disabled.model.loadCount)
    }

    @Test
    fun full_price_explicit_math_and_definition_controls_stay_in_their_existing_lanes() = runTest {
        val h = Harness()
        assertEquals("Synthetic price result.", h.ask("What is the current price of copper?").spoken)
        assertEquals("the current price of copper", h.sent.single())
        assertTrue(h.ask("What is seven times eight?").spoken.endsWith(" is 56."))
        assertEquals("Fixture local answer.", h.ask("What does market price mean?").spoken)
        assertNull(PriceLookupIntent.parse("How much did it rain yesterday compared to today?"))
        assertNull(PriceLookupIntent.parse("Write an email about today's stock price."))
        assertNull(PriceLookupIntent.parse("What is the current exchange rate?"))
        assertNull(PriceLookupIntent.parse("What was the price difference between \u20B9120 and \u20B990?"))
        assertNull(PriceLookupIntent.parse("What is the cost of 12 items at 3 rupees each?"))
        assertEquals(1, h.sent.size)
    }
}
