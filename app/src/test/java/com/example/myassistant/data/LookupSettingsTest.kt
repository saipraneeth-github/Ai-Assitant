package com.example.myassistant.data

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.example.myassistant.core.AssistantMode
import com.example.myassistant.core.InternetLookups
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LookupSettingsTest {
    @Test fun readFailureDisablesWebAndGeminiInsteadOfUsingFreshInstallDefaults() = runBlocking {
        val failed = flow<Preferences> { throw IOException("synthetic read failure") }
        assertEquals(InternetLookups.OFF, failed.readPrivacySetting(InternetLookups.OFF) {
            error("A read failure must not decode empty preferences")
        }.first())
        assertFalse(failed.readPrivacySetting(false) { true }.first())
        assertTrue(flowOf(emptyPreferences()).readPrivacySetting(false) { true }.first())
    }

    @Test fun validModesAndLegacyMigrationArePreservedButInvalidStoredValueIsOff() {
        for (mode in InternetLookups.entries) {
            assertEquals(mode, InternetLookups.restore(mode.name, AssistantMode.ONLINE.name))
        }
        assertEquals(InternetLookups.OFF, InternetLookups.restore("unknown", AssistantMode.ONLINE.name))
        assertEquals(InternetLookups.SEARCH_ONLY, InternetLookups.restore(null, AssistantMode.PRIVATE.name))
        assertEquals(InternetLookups.OFF, InternetLookups.restore(null, AssistantMode.OFFLINE.name))
        assertEquals(InternetLookups.AUTO, InternetLookups.restore(null, null))
    }
}
