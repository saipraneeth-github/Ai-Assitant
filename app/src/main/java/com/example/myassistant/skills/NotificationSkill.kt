package com.example.myassistant.skills

import android.app.KeyguardManager
import com.example.myassistant.service.NotificationAccessService.Companion.readableBy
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

/** The skill receives only app metadata, never notification text, titles, or actions. */
internal data class NotificationAppMetadata(val packageName: String, val label: String)

internal class NotificationSkill(
    private val locked: (SkillContext) -> Boolean = { ctx -> isLocked(ctx.appContext) },
    private val hasAccess: (SkillContext) -> Boolean = { ctx -> NotificationAccessService.isGranted(ctx.appContext) },
    private val mailCount: (SkillContext) -> Int? = { NotificationAccessService.activeMailCount(it.appContext) },
    private val snapshot: (SkillContext) -> List<NotificationAppMetadata>? = { ctx -> appMetadata(ctx.appContext) },
) : Skill {
    override val id = "notifications"

    override fun match(utterance: Utterance): Match? {
        val request = utterance.text.removePrefix("can you ").removePrefix("could you ").removePrefix("please ")
        if (email.matches(request)) return Match(1f, mapOf("action" to "email"))
        val match = command.matchEntire(request) ?: return null
        return Match(1f, mapOf("action" to match.groupValues[1], "app" to
            match.groupValues[3].ifBlank { match.groupValues[2] }.trim()))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        if (mustUnlock(ctx)) return unlockResponse()
        val granted = try {
            hasAccess(ctx)
        } catch (_: SecurityException) {
            false
        }
        if (!granted) {
            return AssistantResponse(
                "MyAssistant needs notification access to show app names and counts. Open Android settings?",
                pending = Confirm(onYes = {
                    if (mustUnlock(ctx)) unlockResponse() else openSettings(ctx.appContext)
                }),
            )
        }
        if (match.slots["action"] == "email") {
            val count = try { mailCount(ctx) } catch (_: RuntimeException) { null }
            if (mustUnlock(ctx)) return unlockResponse()
            if (count == null) return AssistantResponse("Email alerts unavailable. Check notification access and try again.")
            return AssistantResponse(
                spoken = mailLabel(count) + ".",
                display = mailLabel(count) + ". Only alerts marked as email by Android apps are counted. Inbox unread totals may differ.",
            )
        }
        val metadata = try {
            snapshot(ctx)
        } catch (_: SecurityException) {
            null
        }
        // The system can lock between permission check and snapshot; do not disclose app metadata.
        if (mustUnlock(ctx)) return unlockResponse()
        if (metadata == null) return AssistantResponse("I couldn't access notifications. Check Android settings or try again.")

        val requested = match.slots.getValue("app")
        val filter = normalizeAppLabel(requested)
        if (requested.isNotBlank() && filter.isEmpty()) return AssistantResponse("Please say the full app name.")
        val all = metadata.groupBy(NotificationAppMetadata::packageName)
        val byApp = if (filter.isEmpty()) all else {
            val exact = all.filter { (pkg, rows) ->
                normalizeAppLabel(rows.first().label) == filter || normalizeAppLabel(pkg) == filter
            }
            val candidates = exact.ifEmpty {
                all.filter { (pkg, rows) ->
                    normalizeAppLabel(rows.first().label).contains(filter) || normalizeAppLabel(pkg).endsWith(filter)
                }
            }
            if (candidates.size > 1) return AssistantResponse("More than one app matches. Please say its full name.")
            candidates
        }
        val count = byApp.values.sumOf { it.size }
        if (count == 0) {
            return AssistantResponse(
                "There are no readable active notifications" + if (filter.isEmpty()) "." else " for that app.",
            )
        }

        val items = byApp.values.take(MAX_APPS).map { entries -> "${entries.size} from ${entries.first().label}" } +
            listOfNotNull((byApp.size - MAX_APPS).takeIf { it > 0 }?.let { "And $it more ${if (it == 1) "app" else "apps"}" })
        val heading = "$count active ${if (count == 1) "notification" else "notifications"}"
        return AssistantResponse(
            spoken = if (match.slots.getValue("action") == "read") {
                "$heading. ${items.joinToString(". ")}. I only share app names and counts."
            } else "$heading.",
            display = "$heading (app names and counts only)",
            keyPoints = items,
        )
    }

    private fun mustUnlock(ctx: SkillContext): Boolean = try {
        locked(ctx)
    } catch (_: SecurityException) {
        true
    }

    private fun unlockResponse() = AssistantResponse("Unlock your phone to check notifications.")

    private fun openSettings(context: Context): AssistantResponse = try {
        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        AssistantResponse("Enable MyAssistant notification access in Android settings, then come back and ask again.")
    } catch (_: ActivityNotFoundException) {
        AssistantResponse("Open Android Settings and look for Notification access.")
    } catch (_: SecurityException) {
        AssistantResponse("Open Android Settings and look for Notification access.")
    }

    companion object {
        private val email = Regex("""(?:(?:check|show|count)(?: me)?|do i have|are there|how many) (?:(?:my|any|new|active) )*(?:emails?|e-mails?|mail)(?: alerts?| notifications?)?(?: do i have)?""")
        internal fun mailLabel(count: Int) = "$count active email " + if (count == 1) "alert" else "alerts"

        private const val MAX_APPS = 5
        private val command = Regex("""^(read|show|check)\s+(?:me\s+)?(?:(?:my|active|recent|latest)\s+)*(?:(.+?)\s+)?notifications?(?:\s+from\s+(.+))?$""")

        internal fun isLocked(context: Context): Boolean {
            val keyguard = context.getSystemService(KeyguardManager::class.java) ?: return true
            return keyguard.isDeviceLocked || keyguard.isKeyguardLocked
        }

        private fun appMetadata(context: Context): List<NotificationAppMetadata>? {
            val manager = context.packageManager
            val labels = mutableMapOf<String, String>()
            return NotificationAccessService.snapshot()?.asSequence()
                ?.filter { it.readableBy(context.packageName) }
                ?.sortedByDescending { it.postTime }
                ?.map { entry ->
                    val packageName = entry.packageName
                    val label = labels.getOrPut(packageName) {
                        try {
                            manager.getApplicationInfo(packageName, 0).loadLabel(manager).toString()
                        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                            packageName
                        }
                    }
                    NotificationAppMetadata(packageName, label)
                }
                ?.toList()
        }
    }
}
