package com.example.myassistant.nlu

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.CommandCorrections
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SemanticIntentBridgeTest {
    @Test
    fun human_paraphrases_resolve_to_canonical_on_device_commands() {
        val bridge = SemanticIntentBridge()

        val battery = bridge.resolve("My phone is dying")
        assertNotNull(battery)
        assertEquals("battery level", battery?.canonicalCommand)

        val dim = bridge.resolve("Screen is hurting my eyes")
        assertNotNull(dim)
        assertEquals("dim the screen", dim?.canonicalCommand)

        val dnd = bridge.resolve("I am in a meeting")
        assertNotNull(dnd)
        assertEquals("turn on do not disturb", dnd?.canonicalCommand)

        val milk = bridge.resolve("We ran out of milk")
        assertNotNull(milk)
        assertEquals("add milk to my shopping list", milk?.canonicalCommand)

        val parking = bridge.resolve("Where is my car?")
        assertNotNull(parking)
        assertEquals("where did i park", parking?.canonicalCommand)
    }

    @Test
    fun working_memory_resolves_elliptical_repeat_and_toggle_followups() {
        val memory = WorkingMemory()
        val bridge = SemanticIntentBridge(workingMemory = memory)

        bridge.recordExecuted("device", "battery level")
        assertEquals("how much storage is free", bridge.resolve("and storage?")?.canonicalCommand)

        bridge.recordExecuted("device", "volume down")
        assertEquals("volume down", bridge.resolve("a bit more")?.canonicalCommand)

        bridge.recordExecuted("device", "turn on flashlight")
        assertEquals("turn off flashlight", bridge.resolve("turn it back off")?.canonicalCommand)
    }

    @Test
    fun open_ended_questions_bypass_stage_1_5_and_reach_stage_2_ai() {
        val bridge = SemanticIntentBridge()
        assertNull(bridge.resolve("Explain quantum entanglement"))
        assertNull(bridge.resolve("What are the most purchased items in 2025?"))
        assertNull(bridge.resolve("Who is the prime minister of India?"))
    }

    @Test
    fun confirmed_stage_1_5_intent_executes_and_auto_learns_correction() = runTest {
        val learned = mutableMapOf<String, String>()
        val corrections = CommandCorrections(
            load = { learned.toMap() },
            update = { k, v ->
                if (v == null) learned.remove(k) else learned[k] = v
                true
            },
        )
        val navSkill = object : Skill {
            override val id = "navigate"
            override fun match(utterance: Utterance): Match? =
                NavigationParser.parse(utterance.text)?.let { Match(1f, mapOf("dest" to it)) }
            override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse =
                AssistantResponse("Navigating to ${match.slots["dest"]}.")
        }
        val bridge = SemanticIntentBridge()
        val router = SkillRouter(
            skills = listOf(navSkill),
            corrections = corrections,
            semanticBridge = bridge,
            offlineAnswer = { _, _ -> error("Stage 2 AI should not be invoked for Stage 1.5 match") },
        )

        val confirm = router.handle(stubContext, Utterance("low on petrol"))
        assertTrue(confirm.spoken.contains("nearest petrol bunk"))
        val executed = router.handle(stubContext, Utterance("yes"), checkNotNull(confirm.pending))
        assertEquals("Navigating to petrol bunk.", executed.spoken)
        assertEquals("nearest petrol bunk", learned["low on petrol"])

        // Replaying with wake prefix hits learned CommandCorrections directly
        val replay = router.handle(stubContext, Utterance("Hey Jarvis, low on petrol"))
        assertTrue(replay.spoken.contains("nearest petrol bunk"))
    }

    @Test
    fun phase_2_wordpiece_tokenizer_splits_subwords_and_adds_special_tokens() {
        val vocab = mapOf(
            "[PAD]" to 0L,
            "[UNK]" to 100L,
            "[CLS]" to 101L,
            "[SEP]" to 102L,
            "play" to 200L,
            "##ing" to 201L,
            "music" to 202L,
        )
        val tok = WordPieceTokenizer(vocab, maxLength = 16)
        val enc = tok.encode("Playing music!")
        assertEquals(101L, enc.inputIds.first())
        assertEquals(102L, enc.inputIds.last())
        assertTrue(enc.inputIds.contains(200L))
        assertTrue(enc.inputIds.contains(201L))
        assertTrue(enc.inputIds.contains(202L))
        assertEquals(enc.inputIds.size, enc.attentionMask.size)
    }

    @Test
    fun phase_2_neural_engine_embeds_exemplars_once_and_resolves_zero_overlap_synonyms() {
        var queryEmbedCalls = 0
        val fakeEngine = object : SemanticEmbeddingEngine {
            override val isAvailable = true
            override val name = "FakeONNX"
            override fun embed(text: String): FloatArray {
                val lower = text.lowercase()
                if (lower == "my device is about to shut down") queryEmbedCalls++
                return when {
                    "battery" in lower || "dying" in lower || "shut down" in lower -> floatArrayOf(1f, 0f, 0f)
                    "bright" in lower || "dim" in lower -> floatArrayOf(0f, 1f, 0f)
                    else -> floatArrayOf(0f, 0f, 1f)
                }
            }
        }
        val bridge = SemanticIntentBridge(embeddingEngine = fakeEngine)
        assertEquals("FakeONNX + TF-IDF", bridge.activeBackend)

        val res = bridge.resolve("my device is about to shut down")
        assertNotNull(res)
        assertEquals("battery level", res?.canonicalCommand)
        assertEquals(1, queryEmbedCalls)
    }
}
