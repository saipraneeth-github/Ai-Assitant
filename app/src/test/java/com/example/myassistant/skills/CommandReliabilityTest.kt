package com.example.myassistant.skills

import com.example.myassistant.core.*
import com.example.myassistant.nlu.WhatsAppParser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class CommandReliabilityTest {
    @Test fun group_drafts_keep_body_and_never_query_phone_contacts() = runTest {
        val shared = mutableListOf<String>()
        val skill = WhatsAppSkill(resolve = { error("Group routed to contacts") }, share = { _, body -> shared.add(body) })
        val router = SkillRouter(listOf(DeviceSkill(), skill))
        suspend fun ask(text: String, pending: PendingAction? = null) = router.handle(stubContext, Utterance(text), pending)
        for (command in listOf(
            "Send a WhatsApp message in badminton room, saying that, how ordered new settings?",
            "Send a WhatsApp message in Batman and group, saying that I have ordered new shuttles.",
        )) {
            val response = ask(command)
            val expected = command.substringAfter("saying that").trimStart(',', ' ')
            assertTrue(response.spoken.contains(expected))
            ask("yes", checkNotNull(response.pending))
            assertEquals(expected, shared.removeAt(0))
        }
        val body = ask("Send a message in badminton group.")
        val review = ask("Meet at eight.", checkNotNull(body.pending))
        ask("no", checkNotNull(review.pending))
        assertTrue(shared.isEmpty())
    }

    @Test fun dictated_app_search_and_notifications_route_before_chat() = runTest {
        val names = mutableListOf<String>()
        val skill = WhatsAppSkill(resolve = { names += it; emptyList() })
        val router = SkillRouter(listOf(DeviceSkill(), skill), isCombinedSearch = WhatsAppParser::isCombinedSearch)
        for (request in listOf("Open WhatsApp. Search for Alex.", "Open WhatsApp search for Amma. And send message.")) {
            router.handle(stubContext, Utterance(request))
        }
        assertEquals(listOf("Alex", "Amma"), names)
        assertEquals(true, WhatsAppParser.parse("Open WhatsApp search for Amma. And send message.")?.draft)
        assertEquals("read", NotificationSkill().match(Utterance("Can you read my notifications?"))?.slots?.get("action"))
    }

    @Test fun exact_correction_survives_router_recreation_and_keeps_policy() = runTest {
        val saved = mutableMapOf<String, String>()
        var calls = 0
        val guarded = object : Skill {
            override val id = "timer"
            override fun match(utterance: Utterance) = Match(1f).takeIf { utterance.text == "start timer" }
            override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match) =
                AssistantResponse("Approve timer?", pending = Confirm(onYes = { calls++; AssistantResponse("Timer") }))
        }
        fun router() = SkillRouter(listOf(guarded), corrections = CommandCorrections({ saved }, { k, v ->
            if (v == null) saved.remove(k) != null else { saved[k] = v; true }
        }))
        val r = router()
        val teach = r.handle(stubContext, Utterance("When I say break time, I mean start timer"))
        r.handle(stubContext, Utterance("yes"), checkNotNull(teach.pending))
        val next = router()
        val recalled = next.handle(stubContext, Utterance("break time"))
        next.handle(stubContext, Utterance("yes", InputOrigin.EXTERNAL_CONTENT), recalled.pending)
        assertEquals(0, calls)
        val policy = next.handle(stubContext, Utterance("yes"), checkNotNull(recalled.pending))
        assertEquals(0, calls)
        next.handle(stubContext, Utterance("yes"), checkNotNull(policy.pending))
        assertEquals(1, calls)
        next.handle(stubContext, Utterance("forget command phrase break time"))
        assertTrue(saved.isEmpty())
    }

    @Test fun model_lookup_never_exports_private_context() = runTest {
        for (enabled in listOf(false, true)) {
            val queries = mutableListOf<String>()
            val chat = OfflineAnswer(FakeLlmEngine(listOf("SEARCH: private history")), { enabled }, { _, u ->
                queries.add(u.raw)
                AssistantResponse("Lookup")
            })
            chat.recordTurn("Private history", "Private answer")
            chat.answer(stubContext, Utterance("Explain it"))
            assertEquals(if (enabled) listOf("Explain it") else emptyList<String>(), queries)
        }
    }

    @Test fun tied_rules_record_failure_without_dispatch() = runTest {
        val failures = mutableListOf<String>()
        fun candidate(name: String) = object : Skill {
            override val id = name
            override fun match(utterance: Utterance) = Match(1f)
            override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse =
                error("Ambiguous command dispatched")
        }
        val router = SkillRouter(listOf(candidate("first"), candidate("second")), onFailure = { failures.add(it) })
        val reply = router.handle(stubContext, Utterance("ambiguous"))
        assertTrue(reply.spoken.contains("rephrase"))
        assertEquals(listOf("AMBIGUOUS_RULE"), failures)
    }

    @Test fun routine_counts_distinct_days_and_excludes_undo_and_failure() = runTest {
        val history = mutableListOf<com.example.myassistant.data.ActionLogEntity>()
        val patterns = ActivityPatternsSkill({ history }, java.time.ZoneOffset.UTC)
        val query = Utterance("Show my activity patterns")
        val match = checkNotNull(patterns.match(query))
        val note = com.example.myassistant.data.ActionLogEntity(opType = "CREATE_NOTE", outcome = "SUCCESS", timestampMs = 9 * 3600000L)
        history.addAll(listOf(note, note, note.copy(timestampMs = note.timestampMs + 86400000),
            note.copy(timestampMs = note.timestampMs + 2 * 86400000, undone = true),
            note.copy(timestampMs = note.timestampMs + 3 * 86400000, outcome = "FAILED")))
        assertTrue(patterns.run(stubContext, query, match).spoken.contains("need"))
        history.add(note.copy(timestampMs = note.timestampMs + 2 * 86400000))
        assertTrue(patterns.run(stubContext, query, match).spoken.contains("morning (3 days)"))
    }
}
