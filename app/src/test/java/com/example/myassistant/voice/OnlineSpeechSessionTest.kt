package com.example.myassistant.voice

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineSpeechSessionTest {
    @Test
    fun only_an_exact_cloud_grant_on_a_post_wake_command_opens_transport() = runTest {
        val rig = Rig()
        val denied = listOf(
            OnlineSpeechTurn(1, OnlineSpeechMode.OFFLINE, OnlineSpeechPhase.COMMAND, OnlineSpeechGrant(1)),
            OnlineSpeechTurn(2, OnlineSpeechMode.WEB_ONLY, OnlineSpeechPhase.COMMAND, OnlineSpeechGrant(2)),
            OnlineSpeechTurn(3, OnlineSpeechMode.CLOUD, OnlineSpeechPhase.COMMAND),
            OnlineSpeechTurn(4, OnlineSpeechMode.CLOUD, OnlineSpeechPhase.COMMAND, OnlineSpeechGrant(3)),
            OnlineSpeechTurn(5, OnlineSpeechMode.CLOUD, OnlineSpeechPhase.CONFIRMATION, OnlineSpeechGrant(5)),
        )
        denied.forEach { request ->
            val pcm = shortArrayOf(7)
            assertEquals(local(request.turnId), rig.session.decode(request, pcm))
            assertWiped(pcm)
        }

        val preWake = shortArrayOf(8)
        assertEquals(OnlineSpeechOutcome.Discarded, rig.session.decode(
            cloud(6).copy(phase = OnlineSpeechPhase.PRE_WAKE), preWake,
        ))
        assertWiped(preWake)
        assertEquals(emptyList<Long>(), rig.opened)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), rig.local)
        assertEquals(cloudFinal(7), rig.session.decode(cloud(7), shortArrayOf(9)))
        assertEquals(listOf(7L), rig.opened)
    }

    @Test
    fun accepts_only_bounded_pcm_and_emits_one_final_without_replay() = runTest {
        val rig = Rig(partialText = "same partial")
        val huge = ShortArray(OnlineSpeechSession.MAX_SAMPLES + 1) { 3 }
        assertEquals(OnlineSpeechOutcome.Discarded, rig.session.decode(cloud(1), huge))
        assertWiped(huge)
        assertEquals(OnlineSpeechOutcome.Discarded, rig.session.decode(cloud(2), shortArrayOf()))
        assertTrue(rig.opened.isEmpty())

        val pcm = ShortArray(OnlineSpeechSession.FRAME_SAMPLES * 2 + 3) { (it + 1).toShort() }
        val original = pcm.copyOf()
        val partials = mutableListOf<String>()
        val executionIds = mutableListOf<Long>()
        suspend fun submit(samples: ShortArray) {
            val result = rig.session.decode(cloud(3), samples) { partials += it }
            if (result is OnlineSpeechOutcome.Final) executionIds += result.turnId
        }
        submit(pcm)
        submit(shortArrayOf(11))
        assertEquals(listOf(320, 320, 3), rig.frames.map { it.size })
        assertArrayEquals(original, rig.frames.flatMap { it.toList() }.toShortArray())
        rig.frameReferences.forEach(::assertWiped)
        assertWiped(pcm)
        assertEquals(listOf("same partial"), partials)
        assertEquals(listOf(3L), executionIds)
        assertEquals(listOf(3L), rig.opened)
        assertEquals(1, rig.closeCount)
        assertTrue(rig.local.isEmpty())
    }

    @Test
    fun disconnect_falls_back_once_to_the_same_original_transient_pcm_without_cloud_retry() = runTest {
        val rig = Rig(disconnectOnFrame = 2)
        val pcm = ShortArray(400) { (it + 1).toShort() }
        val original = pcm.copyOf()

        assertEquals(OnlineSpeechOutcome.Final(12, "local final", SpeechResultSource.LOCAL_FALLBACK),
            rig.session.decode(cloud(12), pcm))
        assertEquals(listOf(12L), rig.opened)
        assertEquals(listOf(12L), rig.local)
        assertTrue(rig.localReferences.single() === pcm)
        assertArrayEquals(original, rig.localCopies.single())
        assertWiped(pcm)
        rig.frameReferences.forEach(::assertWiped)
        assertEquals(1, rig.closeCount)
        assertEquals(OnlineSpeechOutcome.Discarded, rig.session.decode(cloud(12), shortArrayOf(5)))
        assertEquals(listOf(12L), rig.local)
    }

    @Test
    fun timeout_closes_connection_and_local_fallback_has_its_own_deadline() = runTest {
        val rig = Rig(
            deadlineMs = 100,
            pauseOnFrame = { awaitCancellation() },
            pauseLocal = { awaitCancellation() },
        )
        val pcm = shortArrayOf(1, 2, 3)
        assertEquals(OnlineSpeechOutcome.Unavailable, rig.session.decode(cloud(2), pcm))
        assertEquals(listOf(2L), rig.opened)
        assertEquals(listOf(2L), rig.local)
        assertEquals(1, rig.closeCount)
        assertWiped(pcm)
        assertWiped(rig.frameReferences.single())
    }

    @Test
    fun stop_cancels_active_transport_without_a_partial_final_fallback_or_more_frames() = runTest {
        val frameStarted = CompletableDeferred<Unit>()
        val rig = Rig(partialText = "late partial", pauseOnFrame = { frameStarted.complete(Unit); awaitCancellation() })
        val pcm = ShortArray(400) { 1 }
        val partials = mutableListOf<String>()
        val decoding = async { rig.session.decode(cloud(1), pcm) { partials += it } }
        frameStarted.await()
        rig.session.stop(99) // A stale control cannot stop the active request.
        assertTrue(decoding.isActive)
        rig.session.stop(1)
        assertEquals(OnlineSpeechOutcome.Discarded, decoding.await())
        assertEquals(1, rig.closeCount)
        assertEquals(1, rig.frames.size)
        assertTrue(rig.local.isEmpty())
        assertTrue(partials.isEmpty())
        assertWiped(pcm)
        assertWiped(rig.frameReferences.single())
    }

    @Test
    fun caller_cancellation_propagates_and_wipes_without_fallback() = runTest {
        val frameStarted = CompletableDeferred<Unit>()
        val rig = Rig(pauseOnFrame = { frameStarted.complete(Unit); awaitCancellation() })
        val pcm = shortArrayOf(1, 2, 3)
        val decoding = launch {
            rig.session.decode(cloud(1), pcm)
            error("Parent cancellation was swallowed")
        }
        frameStarted.await()
        decoding.cancelAndJoin()
        assertTrue(decoding.isCancelled)
        assertEquals(1, rig.closeCount)
        assertWiped(pcm)
        assertTrue(rig.local.isEmpty())
    }

    @Test
    fun busy_session_never_dispatches_a_second_turn_in_parallel() = runTest {
        val finishing = CompletableDeferred<Unit>()
        val allowFinish = CompletableDeferred<Unit>()
        val rig = Rig(onFinish = { finishing.complete(Unit); allowFinish.await() })
        val first = async { rig.session.decode(cloud(1), shortArrayOf(1)) }
        finishing.await()
        val overlappingPcm = shortArrayOf(2)
        assertEquals(OnlineSpeechOutcome.Discarded, rig.session.decode(cloud(2), overlappingPcm))
        assertWiped(overlappingPcm)
        assertEquals(listOf(1L), rig.opened)
        allowFinish.complete(Unit)
        assertEquals(cloudFinal(1), first.await())
    }

    private fun cloud(id: Long) = OnlineSpeechTurn(id, OnlineSpeechMode.CLOUD, OnlineSpeechPhase.COMMAND, OnlineSpeechGrant(id))
    private fun local(id: Long) = OnlineSpeechOutcome.Final(id, "local final", SpeechResultSource.LOCAL)
    private fun cloudFinal(id: Long) = OnlineSpeechOutcome.Final(id, "cloud final", SpeechResultSource.CLOUD)
    private fun assertWiped(pcm: ShortArray) = assertTrue(pcm.all { it == 0.toShort() })

    private class Rig(
        deadlineMs: Long = 12_000L,
        disconnectOnFrame: Int? = null,
        partialText: String? = null,
        pauseOnFrame: suspend () -> Unit = {},
        pauseLocal: suspend () -> Unit = {},
        onFinish: suspend () -> Unit = {},
    ) {
        val opened = mutableListOf<Long>()
        val frames = mutableListOf<ShortArray>()
        val frameReferences = mutableListOf<ShortArray>()
        val local = mutableListOf<Long>()
        val localReferences = mutableListOf<ShortArray>()
        val localCopies = mutableListOf<ShortArray>()
        var closeCount = 0
        val session = OnlineSpeechSession(
            transport = OnlineSpeechTransport { id ->
                opened += id
                object : OnlineSpeechTransport.Connection {
                    override suspend fun sendFrame(samples: ShortArray): String? {
                        frames += samples.copyOf()
                        frameReferences += samples
                        if (frames.size == disconnectOnFrame) throw OnlineSpeechDisconnected()
                        pauseOnFrame()
                        return partialText
                    }

                    override suspend fun finish(): String {
                        onFinish()
                        return "cloud final"
                    }

                    override fun close() { closeCount++ }
                }
            },
            localDecode = { request, pcm ->
                local += request.turnId
                localReferences += pcm
                localCopies += pcm.copyOf()
                pauseLocal()
                "local final"
            },
            deadlineMs = deadlineMs,
        )
    }
}
