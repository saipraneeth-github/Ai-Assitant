package com.example.myassistant.skills

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.web.SearchCache
import com.example.myassistant.web.SearchResult
import kotlin.time.TestTimeSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PriceFollowupPhoneTest {
    @Test
    fun screenshot_followups_use_only_approved_fixture_queries_on_android() = runBlocking {
        val context = object : SkillContext {
            override val appContext: Context = ApplicationProvider.getApplicationContext()
        }
        val noModel = object : LlmEngine {
            override val isLoaded = false
            override suspend fun load() = error("Price lookup must not consult a local model")
            override fun unload() = Unit
            override fun generateStream(prompt: String, maxTokens: Int): Flow<String> =
                error("Price lookup must not invent a quote")
        }
        val sent = mutableListOf<String>()
        lateinit var local: OfflineAnswer
        val web = WebSkill(
            lookupsEnabled = { true },
            isOnline = { true },
            providers = {
                listOf(LookupProvider("Fixture Search") { query ->
                    sent += query
                    SearchResult("Fixture prices: yesterday INR 100; today INR 102.", emptyList(), emptyList())
                })
            },
            cache = SearchCache(),
            requireConfirmation = { true },
            onSearchSubmitted = { local.recordSubmittedWebQuery(it) },
        )
        local = OfflineAnswer(
            noModel,
            lookup = { ctx, question -> web.offerLookup(ctx, question) },
            confirmLookup = { ctx, question -> web.offerLookup(ctx, question, forceConfirmation = true) },
            clock = TestTimeSource(),
        )
        val router = SkillRouter(
            emptyList(),
            localFallback = local::priceAnswerIfApplicable,
            offlineAnswer = local::answer,
            onDirectTurnStarted = local::beginTurn,
        )
        suspend fun ask(text: String) = router.handle(context, Utterance(text))
        assertTrue(ask("how much was it yesterday compared to today?").spoken.startsWith("Which item or asset"))
        val anchored = ask("What is the gold price in India in INR today?")
        router.handle(context, Utterance("yes"), checkNotNull(anchored.pending))
        for ((question, expected) in listOf(
            "how much was it yesterday compared to today?" to "gold price in India in INR for yesterday compared to today",
            "So, what was the price difference?" to "gold price in India in INR for yesterday compared to today",
            "I was just telling you to check 9 December price." to "gold price in India in INR for 9 December",
        )) {
            val before = sent.size
            val offer = ask(question)
            assertEquals("Fixture Search will receive this query:\n$expected", offer.display)
            assertEquals(before, sent.size)
            assertTrue(router.handle(context, Utterance("yes"), checkNotNull(offer.pending)).spoken.contains("INR 102"))
            assertEquals(expected, sent.last())
        }
        assertEquals(4, sent.size)
    }
}
