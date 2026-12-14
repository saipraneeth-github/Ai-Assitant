package com.example.myassistant.core

import com.example.myassistant.nlu.MediaParser
import com.example.myassistant.skills.LocalToolRegistry
import com.example.myassistant.skills.phoneSkillDelegation
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackConsentRoutingTest {
    @Test fun handset_misrecognition_skips_both_model_passes_and_does_not_offer_play() = runTest {
        // Exact saved synthetic handset transcript, not the intended speaker prompt.
        val transcript = "the soft center man by knee has simonial open to and prototype but do not play it. You can play it."
        val speaker = FakeTts()
        val actions = mutableListOf<String>()
        val router = SkillRouter(
            listOf(RecordingMedia(actions)),
            localFallback = { _, _ -> actions += "tool model"; null },
            offlineAnswer = { _, _ -> actions += "chat model"; AssistantResponse("I can play the misheard song.") },
        )
        val assistant = Orchestrator(FakeStt(ArrayDeque(listOf(SttResult.Text(transcript)))), speaker, router, stubContext, this)
        assistant.onTalk()
        advanceUntilIdle()
        assertTrue(speaker.spoken.single().contains("nothing played", ignoreCase = true))
        assertTrue(speaker.spoken.single().contains("say", ignoreCase = true))
        assertEquals(emptyList<String>(), actions)
        assertNull(assistant.approval.value)
        assertEquals(transcript, assistant.transcriptCorrection.value?.text)
    }

    @Test fun mixed_instructions_cancel_pending_playback_instead_of_becoming_confirmation() = runTest {
        val actions = mutableListOf<String>()
        val router = SkillRouter(listOf(RecordingMedia(actions)))
        val pending = object : PendingAction {
            override suspend fun onReply(reply: Utterance): AssistantResponse {
                actions += "pending received"
                return AssistantResponse("Action offered again", pending = this)
            }
        }
        val result = router.handle(stubContext, Utterance("Don't start playback, actually go ahead and play it."), pending)
        assertNull(result.pending)
        assertTrue(result.display.contains("nothing played", ignoreCase = true))
        assertTrue(actions.isEmpty())
        assertFalse(router.handle(stubContext, Utterance("yes")).display.contains("Action offered"))
    }

    @Test fun no_playback_is_sticky_and_normal_media_controls_are_preserved() = runTest {
        val actions = mutableListOf<String>()
        val router = SkillRouter(listOf(RecordingMedia(actions)), offlineAnswer = { _, _ ->
            actions += "chat"; AssistantResponse("Chat")
        })
        router.handle(stubContext, Utterance("Find the track Blue Moon in OpenTune, but don't play it."))
        router.handle(stubContext, Utterance("Play the song Blue Moon in OpenTune."))
        router.handle(stubContext, Utterance("Pause the music."))
        router.handle(stubContext, Utterance("Play the song \"Don't Play\" on Spotify."))
        router.handle(stubContext, Utterance("What does the phrase \"do not play it\" mean?"))
        assertEquals(listOf("SEARCH:true", "SEARCH:false", "PAUSE:false", "SEARCH:false", "chat"), actions)
    }

    @Test fun the_tool_model_cannot_invent_playback_or_rewrite_search_only_as_play() = runTest {
        val tool = phoneSkillDelegation(listOf(RecordingMedia(mutableListOf())))
        val registry = LocalToolRegistry(tool)
        val proposal = JSONObject().put("intent", "phone_skill").put("skill", "media")
            .put("command", "Play Blue Moon in OpenTune")
        for (request in listOf("The moon looks blue.", "Find the song Blue Moon in OpenTune without playing.",
            "Can you find the song Blue Moon in OpenTune?", "Play a different song in OpenTune")) {
            assertNull(request, registry.prepare(proposal, stubContext, Utterance(request), request, setOf(tool.name)))
        }
    }

    @Test fun contradictory_or_unresolved_denials_never_discover_an_action() = runTest {
        val actions = mutableListOf<String>()
        val router = SkillRouter(
            listOf(RecordingMedia(actions)),
            localFallback = { _, _ -> actions += "tool model"; null },
            offlineAnswer = { _, _ -> actions += "chat model"; AssistantResponse("Chat") },
        )
        for (request in listOf(
            "Never resume playback. Go ahead and resume it.",
            "Find this song without playing, then start playback.",
            "Don’t play it you may play it now",
            "Search for the track, no autoplay. Actually play it.",
            "Do not play that song",
        )) {
            val reply = router.handle(stubContext, Utterance(request))
            assertTrue(request, reply.display.contains("nothing played", ignoreCase = true))
            assertNull(request, reply.pending)
        }
        assertTrue(actions.isEmpty())
        router.handle(stubContext, Utterance("Find the chess tournament scores, results only."))
        assertEquals(listOf("tool model", "chat model"), actions)
    }

    private class RecordingMedia(private val actions: MutableList<String>) : Skill {
        override val id = "media"
        override fun match(utterance: Utterance): Match? = MediaParser.parse(utterance.raw)?.let {
            Match(1f, mapOf("action" to it.action.name, "query" to it.query,
                "app" to it.appName, "searchOnly" to it.searchOnly.toString(), "noPlayback" to it.noPlayback.toString()))
        }
        override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
            actions += match.slots.getValue("action") + ":" + match.slots.getValue("noPlayback")
            return AssistantResponse("Media test result")
        }
    }
}
