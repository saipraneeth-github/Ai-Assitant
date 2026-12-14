package com.example.myassistant

import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the real release variant. Failure messages intentionally never print credential values. */
class ReleaseProviderCredentialsTest {
    @Test
    fun developerProviderConfigurationIsAbsent() {
        assertTrue("Expected release BuildConfig", BuildConfig.BUILD_TYPE == "release")
        for ((name, value) in listOf(
            "Gemini" to BuildConfig.GEMINI_API_KEY,
            "Google search" to BuildConfig.SEARCH_API_KEY,
            "Search engine ID" to BuildConfig.SEARCH_ENGINE_ID,
            "Brave" to BuildConfig.BRAVE_API_KEY,
        )) {
            assertTrue("Release must not contain developer configuration for $name", value.isEmpty())
        }
    }
}
