package com.example.myassistant.skills

import android.app.Notification
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.service.NotificationAccessService

internal class NotificationSkill : Skill {
    override val id = "notifications"

    override fun match(utterance: Utterance): Match? {
        val request = utterance.text.removePrefix("can you ").removePrefix("could you ").removePrefix("please ")
        val match = command.matchEntire(request) ?: return null
        return Match(1f, mapOf("action" to match.groupValues[1], "app" to
            match.groupValues[3].ifBlank { match.groupValues[2] }.trim()))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val context = ctx.appContext
        if (!NotificationAccessService.isGranted(context)) {
            return AssistantResponse(
                "MyAssistant needs your permission to read active notifications. Open Android settings?",
                display = "Enable MyAssistant notification reading in Android settings. Requested previews appear in this chat on your phone.",
                pending = Confirm(onYes = { openSettings(context) }),
            )
        }
        val notifications = try {
            NotificationAccessService.snapshot()
        } catch (_: SecurityException) {
            null
        } ?: return AssistantResponse("Android is connecting notification access. Try again in a moment.")
        val filter = normalizeAppLabel(match.slots.getValue("app"))
        val pm = context.packageManager
        val items = notifications.asSequence()
            .filter { it.packageName != context.packageName }
            .filter { it.notification.visibility != Notification.VISIBILITY_SECRET }
            .filter { it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
            .sortedByDescending { it.postTime }
            .mapNotNull { entry ->
                val label = try {
                    pm.getApplicationInfo(entry.packageName, 0).loadLabel(pm).toString()
                } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                    entry.packageName
                }
                if (filter.isNotEmpty() && !normalizeAppLabel(label).contains(filter) &&
                    !normalizeAppLabel(entry.packageName).endsWith(filter)) return@mapNotNull null
                val extras = entry.notification.extras ?: return@mapNotNull null
                val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))
                    ?.toString().orEmpty()
                val preview = listOf(title, text).map { it.trim() }.filter(String::isNotBlank).distinct().joinToString(". ")
                when {
                    preview.isBlank() -> null
                    sensitive.containsMatchIn(preview) -> "$label. Verification code hidden."
                    else -> "$label. ${preview.take(240)}"
                }
            }.distinct().take(5).toList()
        if (items.isEmpty()) return AssistantResponse("There are no readable active notifications${if (filter.isEmpty()) "" else " for that app"}.")
        val heading = "${items.size} recent ${if (items.size == 1) "notification" else "notifications"}"
        return AssistantResponse(
            spoken = if (match.slots.getValue("action") == "read") items.joinToString(". ") else "$heading.",
            display = heading,
            keyPoints = items,
        )
    }

    private fun openSettings(context: Context): AssistantResponse = try {
        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        AssistantResponse("Enable MyAssistant notification reading, then come back and ask again.")
    } catch (_: ActivityNotFoundException) {
        AssistantResponse("Open Android Settings and look for Notification access.")
    }

    companion object {
        private val command = Regex("""^(read|show|check)\s+(?:me\s+)?(?:(?:my|active|recent|latest)\s+)*(?:(.+?)\s+)?notifications?(?:\s+from\s+(.+))?$""")
        private val sensitive = Regex("""\b(?:otp|passcode|verification code|security code|one[ -]time (?:code|password))\b""", RegexOption.IGNORE_CASE)
    }
}
