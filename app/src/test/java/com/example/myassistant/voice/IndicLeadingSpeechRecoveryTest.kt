package com.example.myassistant.voice

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IndicLeadingSpeechRecoveryTest {
    @Test fun quiet_leading_audio_is_not_treated_as_missed_speech() {
        val quiet = FloatArray(48_000) { if (it < 16_000) 0.004f else 0.08f }
        assertFalse(IndicLeadingSpeechRecovery.hasUnrecognizedLeadingSpeech(quiet, 27))
        assertFalse(IndicLeadingSpeechRecovery.hasUnrecognizedLeadingSpeech(FloatArray(48_000), 30))
        assertFalse(IndicLeadingSpeechRecovery.hasUnrecognizedLeadingSpeech(voicedPrefix(), -1))
    }

    @Test fun missing_voiced_prefix_can_be_recovered_without_changing_the_tail() = runTest {
        val input = voicedPrefix()
        assertTrue(IndicLeadingSpeechRecovery.hasUnrecognizedLeadingSpeech(input, 31))
        var calls = 0
        val result = IndicLeadingSpeechRecovery.decode(input) { samples ->
            if (calls++ == 0) {
                assertTrue(samples === input)
                IndicDecoded("లో సముద్రం శబ్దం ఎందుకు వినిపిస్తుంది", 31)
            } else {
                assertTrue(samples.size < input.size)
                assertTrue(samples.any { it != 0f })
                IndicDecoded("సీషెల్స్లో సముద్రం శబ్దం ఎందుకు వినిపిస్తుంది", 4)
            }
        }
        assertEquals("సీషెల్స్లో సముద్రం శబ్దం ఎందుకు వినిపిస్తుంది", result)
        assertEquals(2, calls)
        assertTrue(input.any { it != 0f })
    }

    @Test fun unrelated_or_unresolved_retry_is_not_routed_as_a_final() = runTest {
        val original = "గాలి శబ్దం ఎందుకు వస్తుంది"
        var calls = 0
        assertNull(IndicLeadingSpeechRecovery.decode(voicedPrefix()) {
            if (calls++ == 0) IndicDecoded(original, 31)
            else IndicDecoded("యాప్ తెరవండి", 5)
        })
        assertEquals(2, calls)
        assertFalse(IndicLeadingSpeechRecovery.restoresMissingPrefix(original, "$original?"))
    }

    @Test fun already_aligned_decodes_are_not_repeated() = runTest {
        var calls = 0
        assertEquals("సెట్టింగ్స్ తెరవండి", IndicLeadingSpeechRecovery.decode(voicedPrefix()) {
            calls++
            IndicDecoded("సెట్టింగ్స్ తెరవండి", 17)
        })
        assertEquals(1, calls)
    }

    @Test fun mixed_turn_recovery_preserves_unseen_names_and_number_boundaries() {
        val original = "Vira Lee కోసం 7:30 meeting"
        val recovery = IndicLeadingSpeechRecovery
        assertTrue(recovery.restoresMissingPrefix(original, "రేపు $original"))
        assertFalse(recovery.restoresMissingPrefix(original, "రేపు ViraLee కోసం 7:30 meeting"))
        assertFalse(recovery.restoresMissingPrefix(original, "రేపు Vira Lee కోసం 730 meeting"))
        assertFalse(recovery.restoresMissingPrefix(original, "రేపు Nav$original"))
        assertFalse(recovery.restoresMissingPrefix(original, "రేపు Vira Lee కోసం 7.30 meeting"))
        assertFalse(recovery.restoresMissingPrefix("రేపు ౭:౩౦ meeting", "ఉదయం రేపు ౭౩౦ meeting"))
    }

    @Test fun no_second_decode_when_suffix_is_too_short_to_verify() = runTest {
        var calls = 0
        assertNull(IndicLeadingSpeechRecovery.decode(voicedPrefix()) {
            calls++
            IndicDecoded("Hi", 31)
        })
        assertEquals(1, calls)
    }

    private fun voicedPrefix() = FloatArray(48_000) { i ->
        val frame = i / 640
        if (frame in 16..23 || frame >= 31) {
            if (i % 2 == 0) 0.08f else -0.08f
        } else 0f
    }
}
