package com.example.myassistant.skills

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.service.NotificationAccessService

internal val whatsappPackages = listOf("com.whatsapp", "com.whatsapp.w4b")

internal data class WhatsAppReplyTarget(
    val title: String,
    val packageName: String,
    val key: String,
    val postedAt: Long,
    val submit: (String) -> Boolean,
)

/** Uses WhatsApp's Android notification reply action for an explicitly named active conversation. */
internal class WhatsAppReplySkill(
    private val targets: (SkillContext) -> List<WhatsAppReplyTarget>? = ::activeWhatsAppReplies,
) : Skill {
    override val id = "whatsapp_reply"

    override fun match(utterance: Utterance): Match? = command.matchEntire(utterance.raw.trim())?.let {
        Match(1f, mapOf("title" to it.groupValues[1].trim(), "body" to it.groupValues[2].trim()))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val title = match.slots.getValue("title")
        val body = match.slots.getValue("body")
        if (body.isBlank() || body.length > 2000) return AssistantResponse("Try a WhatsApp reply between 1 and 2,000 characters.")
        val available = targets(ctx) ?: return AssistantResponse(
            "I need notification access for WhatsApp replies. Say show notifications to open the setup, then try again.",
        )
        val target = available.singleOrNull { it.title.equals(title, ignoreCase = true) }
            ?: return AssistantResponse("I couldn't identify one active WhatsApp notification with a Reply button for $title. You can ask me to open a draft instead.")
        val app = if (target.packageName == "com.whatsapp.w4b") "WhatsApp Business" else "WhatsApp"
        return AssistantResponse(
            spoken = "Should I send this $app reply to ${target.title}? $body",
            display = "$app reply to ${target.title}\n$body",
            pending = Confirm(onYes = {
                val current = targets(ctx)?.singleOrNull { it.title.equals(title, ignoreCase = true) }
                when {
                    current == null || current.key != target.key || current.packageName != target.packageName ||
                        current.postedAt != target.postedAt ->
                        AssistantResponse("The WhatsApp notification changed. Ask me to reply again.")
                    current.submit(body) -> AssistantResponse("Reply handed to $app.")
                    else -> AssistantResponse("I couldn't hand that reply to $app. Open the chat to try again.")
                }
            }),
        )
    }

    private companion object {
        val command = Regex("""^reply\s+to\s+(.+?)\s+(?:on|in|via)\s+whats\s*app\s+(?:saying|with)\s+(.+)$""", RegexOption.IGNORE_CASE)
    }
}

private fun activeWhatsAppReplies(ctx: SkillContext): List<WhatsAppReplyTarget>? {
    val context = ctx.appContext
    if (!NotificationAccessService.isGranted(context)) return null
    val snapshot = try {
        NotificationAccessService.snapshot()
    } catch (_: SecurityException) {
        null
    } ?: return emptyList()
    return snapshot.mapNotNull { entry ->
        val notification = entry.notification
        val extras = notification.extras ?: return@mapNotNull null
        if (entry.packageName !in whatsappPackages || notification.visibility == Notification.VISIBILITY_SECRET ||
            notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 ||
            extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)) return@mapNotNull null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
            ?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val action = notification.actions.orEmpty().singleOrNull {
            val intent = it.actionIntent
            it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY &&
                intent != null && !intent.isImmutable && intent.creatorPackage == entry.packageName &&
                it.remoteInputs.orEmpty().count(RemoteInput::getAllowFreeFormInput) == 1
        } ?: return@mapNotNull null
        val input = action.remoteInputs.single(RemoteInput::getAllowFreeFormInput)
        WhatsAppReplyTarget(title, entry.packageName, entry.key, entry.postTime) { body ->
            val intent = Intent()
            RemoteInput.addResultsToIntent(arrayOf(input), intent, Bundle().apply { putCharSequence(input.resultKey, body) })
            try {
                action.actionIntent.send(context, 0, intent)
                true
            } catch (_: PendingIntent.CanceledException) {
                false
            } catch (_: SecurityException) {
                false
            }
        }
    }
}
