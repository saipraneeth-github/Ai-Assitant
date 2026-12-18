package com.example.myassistant.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.R
import com.example.myassistant.data.ReminderEntity
import com.example.myassistant.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Computes a lightweight on-device morning digest from Room reminders and notes (zero LLM load)
 * and posts a private notification when the user has enabled Daily Digest in Settings.
 */
class DailyDigestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_DAILY_DIGEST) return
        val pending = goAsync()
        val app = context.applicationContext as MyAssistantApp
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                withTimeoutOrNull(6_000L) {
                    val enabled = try { app.container.settings.dailyDigestEnabled.first() } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
                    if (!enabled) return@withTimeoutOrNull
                    DailyDigestScheduler.schedule(app)
                    val policies = app.container.toolPolicyStore
                    suspend fun allowed(key: String) = policies.effective(key,
                        com.example.myassistant.skills.ToolPolicyCatalog.defaultFor(key)) ==
                        com.example.myassistant.skills.ToolPermission.AUTO_RUN
                    if (!allowed("briefing") || !canNotify(app)) return@withTimeoutOrNull
                    val reminders = if (allowed("reminder")) app.container.database.reminderDao().pending() else emptyList()
                    val notes = if (allowed("note")) app.container.database.noteDao().count() else 0
                    val now = System.currentTimeMillis()
                    val zone = java.time.ZoneId.systemDefault()
                    val end = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
                        .plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                    val meeting = if (app.container.settings.digestCalendar.first() &&
                        policies.effective("create_calendar_event", com.example.myassistant.skills.ToolPermission.ASK_FIRST) !=
                            com.example.myassistant.skills.ToolPermission.DISABLED
                    ) MorningAgenda.nextMeeting(app, now, end) else null
                    val body = MorningAgenda.compose(reminders, notes, meeting, now, end, zone) ?: return@withTimeoutOrNull
                    if (!app.container.settings.dailyDigestEnabled.first()) return@withTimeoutOrNull
                    postNotification(app, body)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Unavailable storage or permissions must not crash a scheduled receiver.
            } finally {
                scope.cancel()
                pending.finish()
            }
        }
    }

    private fun postNotification(context: Context, body: String) {
        if (!canNotify(context)) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Morning Daily Digest", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            context,
            8911,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Morning Briefing")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { nm.notify(NOTIFICATION_ID, notification) }
    }

    companion object {
        const val ACTION_DAILY_DIGEST = "com.example.myassistant.action.DAILY_DIGEST"
        private const val CHANNEL_ID = "daily_digest"
        private const val NOTIFICATION_ID = 8911

        internal fun canNotify(context: Context): Boolean {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return false
            return deliveryAllowed(
                permission = Build.VERSION.SDK_INT < 33 ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED,
                appEnabled = manager.areNotificationsEnabled(),
                channelImportance = manager.getNotificationChannel(CHANNEL_ID)?.importance,
            )
        }

        // A missing channel is normal before the first digest. A muted channel is not.
        internal fun deliveryAllowed(permission: Boolean, appEnabled: Boolean, channelImportance: Int?) =
            permission && appEnabled && channelImportance != NotificationManager.IMPORTANCE_NONE

        internal fun formatDigest(
            pendingReminders: List<ReminderEntity>,
            noteCount: Int,
            userName: String = "",
        ): String? {
            if (pendingReminders.isEmpty() && noteCount == 0) return null
            val greeting = userName.trim().takeIf { it.isNotEmpty() }?.let { "Good morning, $it. " } ?: "Good morning. "
            val reminderSummary = when (pendingReminders.size) {
                0 -> "No pending reminders."
                1 -> "1 reminder pending: ${pendingReminders.first().text}."
                else -> "${pendingReminders.size} reminders pending. Next: ${pendingReminders.first().text}."
            }
            val noteSummary = if (noteCount > 0) " $noteCount saved note${if (noteCount == 1) "" else "s"}." else ""
            return greeting + reminderSummary + noteSummary
        }
    }
}
