package com.example.myassistant.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class MicReadySignalTest {
    @Test fun ignores_empty_and_gated_frames_until_first_real_frame() {
        var cues = 0
        val signal = MicReadySignal { cues++ }
        signal.onPcmFrame(0, gated = false)
        signal.onPcmFrame(512, gated = true)
        assertEquals(0, cues)
        // Capture readiness is independent of speech detection or loudness.
        signal.onPcmFrame(512, gated = false)
        signal.onPcmFrame(512, gated = false)
        assertEquals(1, cues)
    }

    @Test fun fallback_does_not_repeat_the_cue_after_pcm() {
        var cues = 0
        val signal = MicReadySignal { cues++ }
        signal.onPcmFrame(512, gated = false)
        signal.onPlatformReady()
        signal.onPlatformReady()
        assertEquals(1, cues)
    }

    @Test fun platform_can_satisfy_readiness_without_pcm() {
        var cues = 0
        val signal = MicReadySignal { cues++ }
        signal.onPlatformReady()
        signal.onPcmFrame(512, gated = false)
        assertEquals(1, cues)
    }

    @Test fun a_new_turn_can_signal_independently() {
        var cues = 0
        MicReadySignal { cues++ }.onPlatformReady()
        MicReadySignal { cues++ }.onPcmFrame(512, gated = false)
        assertEquals(2, cues)
    }
}
