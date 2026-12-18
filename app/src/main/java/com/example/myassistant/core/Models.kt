package com.example.myassistant.core

import android.content.Context

/** Normalized user speech. `text` is lowercase, trimmed, with most punctuation removed. */
data class Utterance(val raw: String, val origin: InputOrigin = InputOrigin.DIRECT_USER) {
    val text: String = raw.lowercase()
        .replace(Regex("[,!?]|\\.(?!\\d)"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
}

enum class InputOrigin { DIRECT_USER, EXTERNAL_CONTENT }

/** How well a Skill matches an utterance. See docs/ARCHITECTURE.md §7 for score meanings. */
data class Match(val score: Float, val slots: Map<String, String> = emptyMap())

data class Source(val title: String, val url: String)

enum class AnswerOrigin { LOCAL, GEMMA, WEB }

enum class ResponsePanel { REMINDERS, ROUTINE, WEATHER, MEDIA }

data class AssistantResponse(
    val spoken: String,
    val display: String = spoken,
    val keyPoints: List<String> = emptyList(),
    val sources: List<Source> = emptyList(),
    /** If set, the Orchestrator listens again and passes the next utterance here. */
    val pending: PendingAction? = null,
    /** If set, the UI should request this Android permission. */
    val needsPermission: String? = null,
    /** One-time action already approved by the user. Run only after this permission is granted. */
    val afterPermissionGranted: (suspend () -> AssistantResponse)? = null,
    /** An optional query suggested with a local answer. Selecting it still requires approval. */
    val lookupSuggestion: String? = null,
    val origin: AnswerOrigin = AnswerOrigin.LOCAL,
    val panel: ResponsePanel? = null,
    /** Only attached to this live response after a successful action-log insert. Never persisted in chat. */
    val undoActionId: Long? = null,
    val sessionOnly: Boolean = false,
)

interface PendingAction {
    suspend fun onReply(reply: Utterance): AssistantResponse
}

/** Thrown by skills when a runtime permission is missing. */
class PermissionNeeded(val permission: String) : Exception("Permission needed: $permission")

/** Gives skills access to Android services. Tests provide a stub. */
interface SkillContext {
    val appContext: Context
}
