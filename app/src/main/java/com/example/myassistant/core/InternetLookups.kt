package com.example.myassistant.core

enum class InternetLookups {
    ASK_FIRST,
    SEARCH_ONLY,
    OFF;

    val enabled: Boolean get() = this != OFF

    companion object {
        internal fun restore(saved: String?, legacyMode: String?): InternetLookups = when {
            saved != null -> entries.firstOrNull { it.name == saved } ?: OFF
            legacyMode == AssistantMode.PRIVATE.name -> SEARCH_ONLY
            legacyMode == null || legacyMode == AssistantMode.ONLINE.name -> ASK_FIRST
            else -> OFF
        }
    }
}
