package com.example.myassistant.core

import android.util.Log
import kotlinx.coroutines.CancellationException

class SkillRouter(
    private val skills: List<Skill>,
    private val localFallback: (suspend (SkillContext, Utterance) -> AssistantResponse?)? = null,
    private val offlineAnswer: (suspend (SkillContext, Utterance) -> AssistantResponse)? = null,
    private val isCombinedSearch: (String) -> Boolean = { false },
    private val isCapture: (String) -> Boolean = { false },
    private val noMatch: suspend (SkillContext, Utterance) -> AssistantResponse = { ctx, u ->
        skills.firstOrNull { it.id == "web" }
            ?.run(ctx, u, Match(0.3f, mapOf("query" to u.raw)))
            ?: AssistantResponse(Spoken.OFFER_SEARCH)
    },
    /**
     * Hook called after every completed turn (including web search, contacts, weather, device
     * actions) so the conversational LLM always retains full multi-turn context across the chat.
     */
    private val onTurnCompleted: ((userText: String, response: AssistantResponse) -> Unit)? = null,
) {
    suspend fun handle(ctx: SkillContext, u: Utterance, pending: PendingAction? = null): AssistantResponse =
        try {
            val response = when {
                u.origin != InputOrigin.DIRECT_USER -> AssistantResponse("I only run actions from your own commands.")
                pending != null -> pending.onReply(u)
                else -> route(ctx, u)
            }
            if (u.origin == InputOrigin.DIRECT_USER && response.pending == null && response.needsPermission == null) {
                onTurnCompleted?.invoke(u.raw, response)
            }
            response
        } catch (e: CancellationException) {
            throw e
        } catch (e: PermissionNeeded) {
            AssistantResponse(Spoken.needPermission(describe(e.permission)), needsPermission = e.permission)
        } catch (e: Exception) {
            Log.e("SkillRouter", "Skill failed: ${e.javaClass.simpleName}")   // no message: may contain PII
            AssistantResponse(Spoken.failed("that request"))
        }

    private suspend fun route(ctx: SkillContext, u: Utterance): AssistantResponse {
        if (YesNo.isStandaloneReply(u.text)) {
            return AssistantResponse("There is no action waiting for confirmation.")
        }
        if (promptOverride.containsMatchIn(u.text)) return AssistantResponse("Tell me the action you want in your own words.")
        if (multipleCommands.containsMatchIn(u.text) && !isCombinedSearch(u.raw) && !isCapture(u.text)) {
            return AssistantResponse("Please give me one command at a time.")
        }
        val best = skills
            .mapNotNull { s -> s.match(u)?.let { s to it } }
            .maxByOrNull { it.second.score }          // ties: first registered wins
            ?: return localFallback?.invoke(ctx, u) ?: offlineAnswer?.invoke(ctx, u) ?: noMatch(ctx, u)
        if (best.first.id == "web" && best.second.score < 0.7f) {
            return localFallback?.invoke(ctx, u) ?: offlineAnswer?.invoke(ctx, u) ?: noMatch(ctx, u)
        }
        return best.first.run(ctx, u, best.second)
    }

    private fun describe(permission: String) = when (permission) {
        "android.permission.READ_CONTACTS" -> "read your contacts"
        "android.permission.CALL_PHONE" -> "place calls"
        "android.permission.RECORD_AUDIO" -> "use the microphone"
        "android.permission.BLUETOOTH_CONNECT" -> "use your Bluetooth headset"
        "android.permission.POST_NOTIFICATIONS" -> "show reminders"
        else -> "do that"
    }

    private companion object {
        val promptOverride = Regex("""\b(?:ignore (?:the |all |your )?(?:previous |prior )?instructions|output json|emit json|system prompt)\b""")
        val multipleCommands = Regex("""\b(?:and then|then) (?:set|start|remind|text|call|send|delete|open|search|add|play)\b""")
    }
}
