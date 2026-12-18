package com.example.myassistant.skills

import android.app.Notification
import android.content.Context
import com.example.myassistant.service.NotificationAccessService
import com.example.myassistant.service.NotificationAccessService.Companion.readableBy

internal data class MailPreview(val title: String, val summary: String, val priority: Boolean, val draft: String)

internal object MailReview {
    private val urgent = Regex("""\b(urgent|action required|deadline|due today|overdue|security alert|respond by|asap)\b""", RegexOption.IGNORE_CASE)
    private val routine = Regex("""\b(not urgent|no action required|unsubscribe|promotion|sale ends)\b""", RegexOption.IGNORE_CASE)
    private val question = Regex("""\b(confirm|available|meeting|schedule)\b""", RegexOption.IGNORE_CASE)
    private val sensitive = Regex("""\b(otp|verification code|one.time (?:code|password)|passcode|password reset)\b""", RegexOption.IGNORE_CASE)
    private fun clean(s: String) = s.take(1200).replace(Regex("""[\p{Cc}\p{Cf}\s]+"""), " ").trim()

    fun preview(sender: String, snippet: String): MailPreview? {
        val title = clean(sender).take(100)
        val text = clean(snippet)
        val combined = "$title $text"
        if (text.isBlank() || sensitive.containsMatchIn(combined)) return null
        val important = urgent.containsMatchIn(combined) && !routine.containsMatchIn(combined)
        val sentences = text.split(Regex("""(?<=[.!?])\s+"""))
        val summary = listOfNotNull(sentences.first(), sentences.drop(1).firstOrNull {
            urgent.containsMatchIn(it) || '?' in it
        }).joinToString(" ").let { if (it.length > 260) it.take(257) + "..." else it }
        val draft = when {
            question.containsMatchIn(combined) -> "Thanks for reaching out. I'll check my availability and get back to you."
            important -> "Thanks for flagging this. I'll review the details and follow up."
            else -> "Thank you for your message. I'll review it and get back to you."
        }
        return MailPreview(title.ifBlank { "Email" }, summary, important, draft)
    }

    // Only called after a separate, explicit review request. No transcript or model access.
    fun read(context: Context): List<MailPreview>? = try {
        if (NotificationSkill.isLocked(context) || !NotificationAccessService.isGranted(context)) null
        else NotificationAccessService.snapshot()?.asSequence()
            ?.filter { it.readableBy(context.packageName, emailOnly = true) }
            ?.sortedByDescending { it.postTime }?.take(20)?.mapNotNull {
                val extras = it.notification.extras ?: return@mapNotNull null
                preview(extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
                    (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                        ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty())
            }?.sortedByDescending { it.priority }?.toList()
            ?.takeUnless { NotificationSkill.isLocked(context) || !NotificationAccessService.isGranted(context) }
    } catch (_: RuntimeException) { null }
}
