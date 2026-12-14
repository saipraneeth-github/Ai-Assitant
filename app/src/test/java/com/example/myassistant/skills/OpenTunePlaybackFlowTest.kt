package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.MediaParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenTunePlaybackFlowTest {
    @Test fun searchAndSelectionCannotPlayUntilExactTrackIsConfirmed() = runBlocking {
        val first = OpenTuneTrack("provider-id-one", "A synthetic song", "Artist One")
        val second = OpenTuneTrack("provider-id-two", "A synthetic song", "Artist Two")
        val played = mutableListOf<OpenTuneTrack>()
        val flow = OpenTunePlaybackFlow({ played += it; AssistantResponse("Request sent") }) { 0L }
        val choices = flow.offer(listOf(first, second))
        assertTrue(played.isEmpty())
        val stillChoosing = choices.pending!!.onReply(Utterance("yes"))
        assertTrue(played.isEmpty())
        val selected = stillChoosing.pending!!.onReply(Utterance("option two"))
        assertTrue(selected.spoken.contains("Artist Two"))
        assertTrue(played.isEmpty())
        val pending = selected.pending!!
        pending.onReply(Utterance("yes"))
        pending.onReply(Utterance("yes"))
        assertEquals(listOf(second), played)
    }

    @Test fun searchOnlyListsProviderMetadataWithoutPlaybackApproval() = runBlocking {
        var plays = 0
        val flow = OpenTunePlaybackFlow({ plays++; AssistantResponse("unexpected play") }, "OpenTune Prototype") { 0L }
        val first = OpenTuneTrack("one", "Synthetic track", "Artist One")
        val second = OpenTuneTrack("two", "Another track", "Artist Two")
        for (tracks in listOf(listOf(first), listOf(first, second))) {
            val response = flow.offer(tracks, searchOnly = true)
            assertNull(response.pending)
            assertEquals(tracks.map { it.label }, response.keyPoints)
            assertTrue(response.spoken.startsWith("OpenTune Prototype found"))
            assertTrue(response.spoken.endsWith("Nothing played."))
        }
        val empty = flow.offer(emptyList(), searchOnly = true)
        assertNull(empty.pending)
        assertTrue(empty.spoken.contains("OpenTune Prototype"))
        assertEquals(0, plays)
    }

    @Test fun ordinaryFindOffersApprovalButExplicitNoPlayNeverOffersIt() {
        val track = OpenTuneTrack("id", "Synthetic Track")
        val flow = OpenTunePlaybackFlow({ error("No user approved playback") }, "OpenTune Prototype")
        val ordinary = checkNotNull(MediaParser.parse("Find Synthetic Track in OpenTune Prototype"))
        val noPlay = checkNotNull(MediaParser.parse("Find Synthetic Track in OpenTune Prototype without playing"))
        assertNotNull(flow.offer(listOf(track), searchOnly = ordinary.noPlayback).pending)
        assertNull(flow.offer(listOf(track), searchOnly = noPlay.noPlayback).pending)
    }

    @Test fun stockAndPrototypeAreExactDistinctTargets() {
        assertEquals(OpenTuneTarget.REGULAR, OpenTuneTarget.fromRequestedName("Open Tune"))
        assertEquals(OpenTuneTarget.PROTOTYPE, OpenTuneTarget.fromRequestedName("OpenTune Prototype"))
        assertEquals(OpenTuneTarget.PROTOTYPE, OpenTuneTarget.fromRequestedName(OpenTuneTarget.PROTOTYPE.packageName))
        assertTrue(OpenTuneTarget.REGULAR.packageName != OpenTuneTarget.PROTOTYPE.packageName)
        assertNull(OpenTuneTarget.fromRequestedName("OpenTune Proto"))
        assertTrue(OpenTuneTarget.isUnclearRequestedName("OpenTune Proto"))
        assertTrue(OpenTuneTarget.isUnclearRequestedName("Tune"))
    }

    @Test fun cancelledExpiredMissingAndUnclearResultsNeverPlay() = runBlocking {
        var now = 0L
        var count = 0
        val flow = OpenTunePlaybackFlow({ count++; AssistantResponse("Request sent") }) { now }
        val track = OpenTuneTrack("opaque", "Synthetic track")
        assertNull(flow.offer(emptyList()).pending)
        assertNull(flow.offer(listOf(track.copy(id = ""))).pending)
        val cancelled = flow.offer(listOf(track)).pending!!.onReply(Utterance("no"))
        assertNull(cancelled.pending)
        val unclear = flow.offer(listOf(track)).pending!!.onReply(Utterance("perhaps"))
        assertNotNull(unclear.pending)
        assertNull(unclear.pending!!.onReply(Utterance("maybe")).pending)
        val expired = flow.offer(listOf(track)).pending!!
        now = 45_000L
        assertTrue(expired.onReply(Utterance("yes")).spoken.contains("no longer active"))
        assertEquals(0, count)
    }
}

