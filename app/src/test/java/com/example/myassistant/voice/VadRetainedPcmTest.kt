package com.example.myassistant.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VadRetainedPcmTest {
    @Test fun short_quiet_speech_at_start_deadline_keeps_original_onset_and_requires_full_duration() {
        val quiet = ShortArray(512) { (if (it % 2 == 0) 200 else -200).toShort() }
        quiet[64] = 500
        val silence = ShortArray(512)
        val detector = EnergyVadScorer()
        val vad = VadSegmenter(detector, speechThreshold = 0.52f, startTimeoutMs = 96, minSpeechDurationMs = 160)
        repeat(2) { assertEquals(VadSegmenter.Decision.WaitingForSpeech, vad.process(silence)) }
        repeat(4) { assertEquals(VadSegmenter.Decision.WaitingForSpeech, vad.process(quiet)) }
        val start = vad.process(quiet) as VadSegmenter.Decision.SpeechStart
        assertEquals(7, start.preRoll.size)
        assertTrue(start.preRoll.takeLast(5).all { it.contentEquals(quiet) })
        assertTrue(OfflineAsrEngine.hasSufficientSpeechEnergy(checkNotNull(vad.forceCommit())))
        repeat(2) { vad.process(silence) }
        vad.process(quiet)
        assertEquals(VadSegmenter.Decision.StartTimeout, vad.process(silence))
        assertEquals(null, vad.forceCommit())
    }

    @Test
    fun decisionsUseDetectorFramesButDecodeGetsRetainedAudio() {
        val scorer = object : VadFrameScorer {
            override val isSileroOnnx = true
            override fun score(frame512: ShortArray): Float = if (frame512[0] == 900.toShort()) .9f else .1f
            override fun reset() = Unit
        }
        val vad = VadSegmenter(scorer, minSpeechDurationMs = 64, silenceDurationMs = 64)
        val boosted = ShortArray(512) { 900 }
        val raw = ShortArray(512) { 450 }
        assertTrue(vad.process(boosted, retainedFrame = raw) is VadSegmenter.Decision.WaitingForSpeech)
        assertTrue(vad.process(boosted, retainedFrame = raw) is VadSegmenter.Decision.SpeechStart)
        val quiet = ShortArray(512)
        vad.process(quiet)
        val end = vad.process(quiet) as VadSegmenter.Decision.SpeechEnd
        assertEquals(2048, end.utterancePcm.size)
        assertTrue(end.utterancePcm.take(1024).all { it == 450.toShort() })
        assertTrue(end.utterancePcm.drop(1024).all { it == 0.toShort() })
    }
}
