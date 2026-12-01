package com.example.myassistant.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartHomeGateTest {
    private val token = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.long-lived-token"

    @Test fun local_https_url_with_token_is_ready() {
        val result = SmartHomeGate.validate("http://homeassistant.local:8123/", token)
        assertTrue(result is SmartHomeGate.Result.Ready)
        val ready = result as SmartHomeGate.Result.Ready
        assertEquals("http://homeassistant.local:8123", ready.baseUrl)
        assertTrue(ready.local)
    }

    @Test fun lan_ip_is_local() {
        val ready = SmartHomeGate.validate("https://192.168.1.50:8123", token) as SmartHomeGate.Result.Ready
        assertTrue(ready.local)
    }

    @Test fun public_https_is_allowed_but_flagged_non_local() {
        val ready = SmartHomeGate.validate("https://ha.example.com", token) as SmartHomeGate.Result.Ready
        assertFalse(ready.local)
    }

    @Test fun public_plain_http_is_rejected() {
        val result = SmartHomeGate.validate("http://ha.example.com", token)
        assertTrue(result is SmartHomeGate.Result.Rejected)
    }

    @Test fun missing_or_short_token_is_rejected() {
        assertTrue(SmartHomeGate.validate("http://10.0.0.5:8123", "") is SmartHomeGate.Result.Rejected)
        assertTrue(SmartHomeGate.validate("http://10.0.0.5:8123", "short") is SmartHomeGate.Result.Rejected)
    }

    @Test fun bad_scheme_or_url_is_rejected() {
        assertTrue(SmartHomeGate.validate("", token) is SmartHomeGate.Result.Rejected)
        assertTrue(SmartHomeGate.validate("ftp://10.0.0.5", token) is SmartHomeGate.Result.Rejected)
        assertTrue(SmartHomeGate.validate("not a url", token) is SmartHomeGate.Result.Rejected)
    }

    @Test fun local_host_classification() {
        listOf("localhost", "127.0.0.1", "::1", "10.1.2.3", "192.168.0.10", "172.16.5.5", "172.31.9.9", "ha.local", "box.lan").forEach {
            assertTrue("$it should be local", SmartHomeGate.isLocalHost(it))
        }
        listOf("8.8.8.8", "172.32.0.1", "example.com", "192.169.1.1").forEach {
            assertFalse("$it should not be local", SmartHomeGate.isLocalHost(it))
        }
    }
}
