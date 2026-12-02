package com.example.myassistant.core

enum class InternetLookups {
    /** AI and router automatically stay offline for local/personal tasks and use web only when needed. */
    AUTO,
    ASK_FIRST,
    SEARCH_ONLY,
    OFF;

    val enabled: Boolean get() = this != OFF

    companion object {
        internal fun restore(saved: String?, legacyMode: String?): InternetLookups = when {
            saved != null -> entries.firstOrNull { it.name == saved } ?: AUTO
            legacyMode == AssistantMode.PRIVATE.name -> SEARCH_ONLY
            legacyMode == AssistantMode.OFFLINE.name -> OFF
            else -> AUTO
        }
    }
}
