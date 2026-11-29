package com.example.myassistant.llm

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-logic tests for T-051 (checksum, resume, keep-alive, space, integrity). */
class ModelManagerLogicTest {

    // --- SHA-256 -------------------------------------------------------------
    @Test fun sha256_abc() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            ModelManagerLogic.sha256Hex("abc".toByteArray()),
        )
    }

    @Test fun sha256_empty() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            ModelManagerLogic.sha256Hex(ByteArray(0)),
        )
    }

    @Test fun sha256_file_matches_bytes() {
        val tmp = File.createTempFile("model", ".bin")
        try {
            tmp.writeText("abc")
            assertEquals(ModelManagerLogic.sha256Hex("abc".toByteArray()), ModelManagerLogic.sha256Hex(tmp))
        } finally {
            tmp.delete()
        }
    }

    @Test fun sha256_missing_file_is_null() {
        assertNull(ModelManagerLogic.sha256Hex(File("/no/such/model/file.litertlm")))
    }

    // --- Resume --------------------------------------------------------------
    @Test fun resume_fresh_is_null() = assertNull(ModelManagerLogic.resumeRangeHeader(0))
    @Test fun resume_partial() = assertEquals("bytes=100-", ModelManagerLogic.resumeRangeHeader(100))

    // --- Keep-alive ----------------------------------------------------------
    @Test fun idle_not_expired_before_window() =
        assertFalse(ModelManagerLogic.isIdleExpired(lastUsedMs = 0, nowMs = 60_000, keepAliveMinutes = 2))

    @Test fun idle_expired_at_window() =
        assertTrue(ModelManagerLogic.isIdleExpired(lastUsedMs = 0, nowMs = 120_000, keepAliveMinutes = 2))

    @Test fun idle_expired_after_window() =
        assertTrue(ModelManagerLogic.isIdleExpired(lastUsedMs = 0, nowMs = 300_000, keepAliveMinutes = 2))

    @Test fun idle_negative_never_expires() =
        assertFalse(ModelManagerLogic.isIdleExpired(lastUsedMs = 0, nowMs = 999_999_999, keepAliveMinutes = -1))

    @Test fun idle_zero_expires_immediately() =
        assertTrue(ModelManagerLogic.isIdleExpired(lastUsedMs = 0, nowMs = 0, keepAliveMinutes = 0))

    // --- Free space ----------------------------------------------------------
    @Test fun space_enough_with_headroom() =
        assertTrue(ModelManagerLogic.hasSpace(freeBytes = 1_000_000_000, neededBytes = 500_000_000))

    @Test fun space_not_enough() =
        assertFalse(ModelManagerLogic.hasSpace(freeBytes = 400_000_000, neededBytes = 500_000_000))

    @Test fun space_headroom_is_respected() =
        assertFalse(ModelManagerLogic.hasSpace(freeBytes = 600_000_000, neededBytes = 500_000_000))

    // --- Integrity / corruption ---------------------------------------------
    @Test fun integrity_size_mismatch_fails() =
        assertFalse(ModelManagerLogic.verifyIntegrity(null, null, expectedSize = 10, actualSize = 9))

    @Test fun integrity_no_hash_size_ok_passes() =
        assertTrue(ModelManagerLogic.verifyIntegrity(null, null, expectedSize = 10, actualSize = 10))

    @Test fun integrity_hash_match_passes() =
        assertTrue(ModelManagerLogic.verifyIntegrity("AbC123", "abc123", expectedSize = 10, actualSize = 10))

    @Test fun integrity_hash_mismatch_fails() =
        assertFalse(ModelManagerLogic.verifyIntegrity("abc123", "def456", expectedSize = 10, actualSize = 10))

    @Test fun integrity_expected_hash_but_none_computed_fails() =
        assertFalse(ModelManagerLogic.verifyIntegrity("abc123", null, expectedSize = 10, actualSize = 10))
}
