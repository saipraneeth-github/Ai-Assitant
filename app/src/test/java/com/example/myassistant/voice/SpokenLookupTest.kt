package com.example.myassistant.voice

import com.example.myassistant.core.*
import com.example.myassistant.skills.GreetingSkill
import com.example.myassistant.skills.LookupProvider
import com.example.myassistant.skills.WebSkill
import com.example.myassistant.web.SearchCache
import com.example.myassistant.web.SearchReadout
import com.example.myassistant.web.WebHit
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SpokenLookupTest {
    @Test fun cricket_recognition_repairs_are_scoped_to_sports() {
        for ((heard, expected) in listOf(
            "What is the school between India vs Sri Lanka?" to "what is the score between india vs sri lanka",
            "Who on the second audio? India vs Sri Lanka" to "who won the second odi india vs sri lanka",
            "Who on the second audio in India vs Sri Lanka series?" to "who won the second odi in india vs sri lanka series",
            "Who on the Man of the Match in Second ODA?" to "who won the man of the match in second odi",
            "Who won the second ODA?" to "who won the second odi",
            "Who one the second O D I India versus 3 Lanca?" to "who won the second odi india versus sri lanka",
        )) assertEquals(expected, Utterance(Orchestrator.voiceCommand(heard)).text)
        for (text in listOf("Play the second audio", "What is the school for cricket?", "Who on my team called?",
            "Note who won the second ODA", "What is official development assistance?")) {
            assertEquals(text, Orchestrator.voiceCommand(text))
        }
    }

    @Test fun wrong_award_or_unrelated_country_never_reaches_display_or_speech() = runTest {
        val web = WebSkill(
            lookupsEnabled = { true }, isOnline = { true }, cache = SearchCache(),
            requireConfirmation = { false },
            providers = { listOf(LookupProvider("Fixture") {
                SearchReadout.cards(listOf(WebHit("India vs Sri Lanka 2nd ODI", "https://example.org/a", "Report")))
            }) },
            privateSynthesis = { _, raw ->
                AssistantResponse("Player of the Series in IND vs NZ.", sources = raw.sources)
            },
        )
        val answer = web.offerLookup(stubContext, Utterance("India vs Sri Lanka who won player of the match in second ODI"))
        assertTrue(answer.spoken.contains("couldn't verify"))
        assertFalse(answer.display.contains("NZ"))
        assertTrue(answer.keyPoints.isEmpty())
    }

    private val hits = listOf(
        WebHit("Metro expands", "https://example.org/a", "<b>Two</b> new stations opened."),
        WebHit("Science fair", "https://example.org/b", "Robotics teams won prizes."),
        WebHit("Library opens", "https://example.org/c", "Visit https://example.org/c on Monday."),
    )

    @Test fun synthesized_facts_are_spoken_once_in_auto_approved_and_cached_answers() = runTest {
        for (ask in listOf(false, true)) {
            var online = true
            var submissions = 0
            val web = WebSkill(
                lookupsEnabled = { true }, isOnline = { online }, cache = SearchCache(),
                requireConfirmation = { ask },
                providers = { listOf(LookupProvider("Test") { submissions++; SearchReadout.cards(hits) }) },
                privateSynthesis = { _, raw ->
                    AssistantResponse("The metro opens Monday.", keyPoints = listOf(
                        "The metro opens Monday.", "Tickets cost 20 rupees.", "Two stations open.", "Trains run hourly.",
                        "Extra fact."), sources = raw.sources, origin = AnswerOrigin.WEB)
                },
            )
            val request = Utterance("Latest transport news")
            val offered = web.offerLookup(stubContext, request)
            assertEquals(if (ask) 0 else 1, submissions)
            val answer = offered.pending?.onReply(Utterance("yes")) ?: offered
            assertEquals("The metro opens Monday. Tickets cost 20 rupees. Two stations open. Trains run hourly.", answer.spoken)
            assertEquals(3, answer.sources.size)
            online = false
            assertEquals("Cached result. " + answer.spoken, web.offerLookup(stubContext, request).spoken)
            assertEquals(1, submissions)
        }
    }

    @Test fun no_padding_or_source_count_when_evidence_is_sparse() {
        assertEquals("Only one result has evidence.", SearchReadout.brief("I found three sources.",
            listOf("Only one result has evidence.", "Only one result has evidence.", "https://example.org")))
    }

    @Test fun count_only_model_output_falls_back_to_the_three_actual_previews() = runTest {
        val web = WebSkill(
            lookupsEnabled = { true }, isOnline = { true }, cache = SearchCache(),
            requireConfirmation = { false },
            providers = { listOf(LookupProvider("Test") { SearchReadout.cards(hits) }) },
            privateSynthesis = { _, raw -> AssistantResponse("I found three sources.", sources = raw.sources) },
        )
        val answer = web.offerLookup(stubContext, Utterance("Check the news"))
        assertFalse(answer.spoken.contains("three sources"))
        assertTrue(answer.spoken.startsWith("Metro expands"))
        assertTrue(answer.spoken.contains("Library opens"))
        assertFalse(answer.spoken.contains("Third,"))
    }

    @Test fun greetingAndNewsReachSpeechInBothModes() = runTest {
        for (live in listOf(false, true)) {
            val submitted = mutableListOf<String>()
            val web = WebSkill(
                lookupsEnabled = { true }, isOnline = { true }, cache = SearchCache(),
                providers = { listOf(LookupProvider("Test") { q -> submitted.add(q); SearchReadout.cards(hits) }) },
                requireConfirmation = { false },
            )
            val router = SkillRouter(listOf(GreetingSkill()), offlineAnswer = { ctx, u -> web.offerLookup(ctx, u) })
            val tts = FakeTts()
            val speech = FakeStt(ArrayDeque(listOf(
                SttResult.Text("H.R.V."), SttResult.Text("Hey Jarvis"),
                SttResult.Text("Hey Jarvis, check the latest news"), SttResult.Text("stop listening"),
            )))
            val assistant = Orchestrator(speech, tts, router, stubContext, this)
            if (live) assistant.startLiveVoice() else repeat(3) { assistant.onTalk(); advanceUntilIdle() }
            advanceUntilIdle()
            assertEquals(1, submitted.size)
            assertTrue(submitted.single().contains("news"))
            assertTrue(tts.spoken.take(2).all { it.contains("ready") })
            val answer = tts.spoken[2]
            assertTrue(answer.contains("Two new stations opened"))
            assertTrue(answer.contains("Science fair"))
            assertTrue(answer.contains("Library opens"))
            assertFalse(answer.contains("http"))
            assertFalse(answer.contains("<b>"))
            assistant.onText("HRV")
            advanceUntilIdle()
            assertEquals("HRV", submitted.last().uppercase())
        }
    }

    @Test fun repair_odi_only_in_cricket_speech() {
        for (format in listOf("ODA", "O D A", "O.D.A.", "O D I", "ODI")) {
            assertEquals("india vs sri lanka odi match updates", Utterance(Orchestrator.voiceCommand(
                "Hey Jarvis, India vs Sri Lanka $format match updates")).text)
        }
        for (text in listOf("What is ODA?", "ODA aid updates", "Note ODA match", "Send ODA score to Sam", "Odia translation")) {
            assertEquals(text, Orchestrator.voiceCommand(text))
        }
    }

    @Test fun keepExplicitAcronymsAndQuotedContent() {
        for (raw in listOf("HRV", "H R V", "Hey HRV!", "Jarvis")) assertEquals("Hey Jarvis", Orchestrator.voiceCommand(raw))
        for (raw in listOf("What is HRV?", "Search for HRV", "Note Hey Jarvis", "HRV today", "Hey Jarvison")) {
            assertEquals(raw, Orchestrator.voiceCommand(raw))
        }
        assertEquals("calculate -7 plus 3", Orchestrator.voiceCommand("Hey Jarvis, calculate -7 plus 3"))
    }

    @Test fun fallbackIsBoundedAndKeepsAllCards() {
        val repeated = List(3) { hits.first() }
        val cards = SearchReadout.cards(repeated)
        assertEquals(3, cards.sources.size)
        assertEquals(1, Regex("Metro expands").findAll(cards.summary).count())
        assertTrue(SearchReadout.cards(hits.map { it.copy(snippet = "report ".repeat(400)) }).summary.length < 570)
        val empty = SearchReadout.cards(listOf(WebHit("Latest news", "", "https://example.org")))
        assertTrue(empty.summary.contains("no readable preview"))
    }
}
