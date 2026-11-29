package com.example.myassistant.core

import android.util.Log
import kotlinx.coroutines.CancellationException

class SkillRouter(
    private val skills: List<Skill>,
    /** Called when nothing matches. Default offers a web search via the skill with id "web", if registered. */
    private val noMatch: suspend (SkillContext, Utterance) -> AssistantResponse = { ctx, u ->
        val web = skills.firstOrNull { it.id == "web" }
        AssistantResponse(
            spoken = Spoken.OFFER_SEARCH,
            pending = if (web == null) null else Confirm(onYes = {
                web.run(ctx, u, Match(0.3f, mapOf("query" to u.text)))
            }),
        )
    },
) {
    suspend fun handle(ctx: SkillContext, u: Utterance, pending: PendingAction? = null): AssistantResponse =
        try {
            if (pending != null) pending.onReply(u) else route(ctx, u)
        } catch (e: CancellationException) {
            throw e
        } catch (e: PermissionNeeded) {
            AssistantResponse(Spoken.needPermission(describe(e.permission)), needsPermission = e.permission)
        } catch (e: Exception) {
            Log.e("SkillRouter", "Skill failed: ${e.javaClass.simpleName}")   // no message: may contain PII
            AssistantResponse(Spoken.failed("that request"))
        }

    private suspend fun route(ctx: SkillContext, u: Utterance): AssistantResponse {
        val best = skills
            .mapNotNull { s -> s.match(u)?.let { s to it } }
            .maxByOrNull { it.second.score }          // ties: first registered wins
            ?: return noMatch(ctx, u)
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
}
