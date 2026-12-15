package com.example.myassistant.ui

import android.Manifest
import com.example.myassistant.service.DailyDigestReceiver
import org.junit.Assert.*
import org.junit.Test

class RuntimeSettingsTest {
    @Test fun digestDetectsDenialAppBlockAndMutedChannelAndCanRecover() {
        assertFalse(DailyDigestReceiver.deliveryAllowed(false, true, null))
        assertFalse(DailyDigestReceiver.deliveryAllowed(true, false, 3))
        assertFalse(DailyDigestReceiver.deliveryAllowed(true, true, 0))
        assertTrue(DailyDigestReceiver.deliveryAllowed(true, true, null))
        assertTrue(DailyDigestReceiver.deliveryAllowed(true, true, 3))
    }

    @Test fun permissionRationalesUseTheCurrentVariant() {
        for (name in listOf("Jarvis Preview", "MyAssistant")) {
            for (permission in listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA,
                Manifest.permission.WRITE_CALENDAR, Manifest.permission.READ_CALENDAR,
                Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE,
                Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.BLUETOOTH_CONNECT)) {
                val message = rationaleFor(permission, name)
                assertTrue(message.contains(name))
                assertFalse(message.contains("Nova"))
            }
        }
    }
}
