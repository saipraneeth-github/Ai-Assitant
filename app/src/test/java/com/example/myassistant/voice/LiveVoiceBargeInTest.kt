package com.example.myassistant.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveVoiceBargeInTest {

    @Test
    fun `echo cancelled profile catches an early short interruption`() {
        val detector = BargeInDetector()
        repeat(3) { assertFalse(detector.feed(0.12f, 0.02f)) }
        assertTrue((1..5).any { detector.feed(0.95f, 0.4f) })
    }

    @Test
    fun `forwards both early speech and its tail in one recording`() {
        val capture = BargeInCaptureBuffer(BargeInDetector(warmupFrames = 0, consecutiveFramesRequired = 2))
        assertEquals(BargeInCaptureBuffer.Event.Continue, capture.feed(shortArrayOf(10), 0.1f, 0.02f))
        assertEquals(BargeInCaptureBuffer.Event.Continue, capture.feed(shortArrayOf(20), 0.95f, 0.4f))
        assertEquals(BargeInCaptureBuffer.Event.Interrupted, capture.feed(shortArrayOf(30), 0.95f, 0.4f))
        assertEquals(BargeInCaptureBuffer.Event.Continue, capture.feed(shortArrayOf(40), 0.95f, 0.4f))
        var final: BargeInCaptureBuffer.Event = BargeInCaptureBuffer.Event.Continue
        repeat(32) { assertEquals(BargeInCaptureBuffer.Event.Continue, capture.feed(shortArrayOf(0), 0.1f, 0.02f)) }
        repeat(33) { final = capture.feed(shortArrayOf(0), 0.1f, 0.02f) }
        assertArrayEquals(
            shortArrayOf(10, 20, 30, 40, 0, 0, 0, 0, 0, 0, 0),
            (final as BargeInCaptureBuffer.Event.Complete).pcm,
        )
    }

    @Test fun pause_then_location_is_one_interruption() {
        val capture = BargeInCaptureBuffer(BargeInDetector(warmupFrames = 0, consecutiveFramesRequired = 1))
        capture.feed(shortArrayOf(10), .98f, .4f)
        repeat(36) { assertEquals(BargeInCaptureBuffer.Event.Continue, capture.feed(shortArrayOf(0), .1f, .01f)) }
        assertEquals(BargeInCaptureBuffer.Event.Continue, capture.feed(shortArrayOf(20), .98f, .4f))
        repeat(64) { assertEquals(BargeInCaptureBuffer.Event.Continue, capture.feed(shortArrayOf(0), .1f, .01f)) }
        val done = capture.feed(shortArrayOf(0), .1f, .01f) as BargeInCaptureBuffer.Event.Complete
        assertEquals(10, done.pcm.first().toInt())
        assertEquals(20, done.pcm[37].toInt())
    }

    @Test
    fun `ignores speech frames during warmup window`() {
        val detector = BargeInDetector(
            speechProbThreshold = 0.72f,
            minRms = 0.14f,
            consecutiveFramesRequired = 3,
            warmupFrames = 5,
        )
        repeat(5) {
            assertFalse("Warmup frame $it should never trigger barge-in", detector.feed(0.99f, 0.8f))
        }
        assertFalse(detector.feed(0.95f, 0.5f))
        assertFalse(detector.feed(0.95f, 0.5f))
        assertTrue("Third sustained speech frame after warmup should trigger barge-in", detector.feed(0.95f, 0.5f))
    }

    @Test
    fun `resets consecutive counter on transient echo or noise spike`() {
        val detector = BargeInDetector(
            speechProbThreshold = 0.72f,
            minRms = 0.14f,
            consecutiveFramesRequired = 4,
            warmupFrames = 2,
        )
        repeat(2) { assertFalse(detector.feed(0.1f, 0.01f)) }
        // 3 speech frames, then 1 low-energy frame resets the streak
        repeat(3) { assertFalse(detector.feed(0.9f, 0.3f)) }
        assertFalse(detector.feed(0.2f, 0.05f))
        // Must see 4 full consecutive frames again
        repeat(3) { assertFalse(detector.feed(0.9f, 0.3f)) }
        assertTrue(detector.feed(0.9f, 0.3f))
    }

    @Test
    fun `non-AEC profile enforces stricter thresholds to avoid speaker bleed`() {
        val detector = BargeInDetector.withoutAec()
        // Warmup 14 frames
        repeat(14) { assertFalse(detector.feed(0.9f, 0.3f)) }
        // Moderate speech probability/RMS that would pass AEC mode must NOT trigger without AEC
        repeat(10) {
            assertFalse(detector.feed(0.76f, 0.18f))
        }
        // Strong near-field human speech triggers after 7 frames
        repeat(6) { assertFalse(detector.feed(0.92f, 0.35f)) }
        assertTrue(detector.feed(0.92f, 0.35f))
    }
}
