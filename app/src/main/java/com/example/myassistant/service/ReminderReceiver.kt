package com.example.myassistant.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.R
import com.example.myassistant.data.ReminderEntity
import com.example.myassistant.nlu.ReminderParser
import com.example.myassistant.ui.ReminderReplyActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Claims the expected Room row before posting the alert or speaking its task. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(ACTION_FIRE, ACTION_CLOSE)) return
        val id = intent.getLongExtra(EXTRA_ID, -1)
        if (id < 1) return
        val expectedTime = intent.getLongExtra(EXTRA_TRIGGER_AT, -1)
        val result = goAsync()
        val app = context.applicationContext as MyAssistantApp
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                withTimeoutOrNull(7_500L) {
                    val dao = app.container.database.reminderDao()
                    if (intent.action == ACTION_CLOSE) {
                        if (dao.close(id, expectedTime) != 0) clearAlert(app, id)
                        return@withTimeoutOrNull
                    }
                    val reminder = dao.byId(id) ?: return@withTimeoutOrNull
                    if (expectedTime >= 0 && reminder.triggerAt != expectedTime) return@withTimeoutOrNull
                    if (reminder.triggerAt > System.currentTimeMillis()) return@withTimeoutOrNull
                    if (ReminderParser.missingTask(reminder.text)) return@withTimeoutOrNull
                    val attempt = System.currentTimeMillis()
                    if (dao.claimDelivery(id, reminder.triggerAt, attempt) == 0) return@withTimeoutOrNull
                    val requested = try {
                        showAlert(app, reminder)
                    } catch (_: RuntimeException) {
                        false
                    }
                    dao.recordNotification(id, attempt, requested)
                    val opened = withContext(Dispatchers.Main.immediate) {
                        app.container.openDueReminder?.invoke(reminder) == true
                    }
                    if (!opened) {
                        val service = Intent(app, ReminderAnnouncementService::class.java).apply {
                            putExtra(EXTRA_ID, id)
                            putExtra(EXTRA_TRIGGER_AT, reminder.triggerAt)
                        }
                        try {
                            ContextCompat.startForegroundService(app, service)
                        } catch (_: IllegalStateException) {
                            // An inexact alarm may be unable to start a foreground service.
                            val userName = try { app.container.settings.userDisplayName.first() } catch (e: CancellationException) { throw e } catch (_: Exception) { "" }
                            withTimeoutOrNull(4_500L) {
                                app.container.voicePlayback.speakReminder(announcement(reminder, userName))
                            }
                        } catch (_: SecurityException) {
                            val userName = try { app.container.settings.userDisplayName.first() } catch (e: CancellationException) { throw e } catch (_: Exception) { "" }
                            withTimeoutOrNull(4_500L) {
                                app.container.voicePlayback.speakReminder(announcement(reminder, userName))
                            }
                        }
                    }
                }
            } catch (e: RuntimeException) {
                Log.w("ReminderReceiver", "Delivery failed (${e.javaClass.simpleName})")
            } finally {
                scope.cancel()
                result.finish()
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "com.example.myassistant.action.FIRE_REMINDER"
        private const val ACTION_CLOSE = "com.example.myassistant.action.CLOSE_REMINDER"
        const val EXTRA_ID = "reminder_id"
        const val EXTRA_TRIGGER_AT = "reminder_trigger_at"
        const val CHANNEL_ID = "reminders"
        private const val PLAYBACK_CHANNEL = "reminder_playback"

        internal fun announcement(reminder: ReminderEntity, userName: String = ""): String {
            val prefix = userName.trim().takeIf { it.isNotEmpty() }?.let { "Hey $it, y" } ?: "Y"
            return "${prefix}ou asked me to remind you about ${reminder.text}. Say postpone or close."
        }

        internal fun clearAlert(context: Context, id: Long) {
            context.getSystemService(NotificationManager::class.java)?.cancel("reminder", id.toInt())
        }

        private fun showAlert(context: Context, reminder: ReminderEntity): Boolean {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) return false
            val nm = context.getSystemService(NotificationManager::class.java) ?: return false
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Reminders", NotificationManager.IMPORTANCE_HIGH))
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val reply = PendingIntent.getActivity(
                context, reminder.id.toInt(), ReminderReplyActivity.intent(context, reminder, announce = false), flags,
            )
            val close = PendingIntent.getBroadcast(context, reminder.id.toInt(), Intent(context, ReminderReceiver::class.java).apply {
                action = ACTION_CLOSE
                putExtra(EXTRA_ID, reminder.id)
                putExtra(EXTRA_TRIGGER_AT, reminder.triggerAt)
            }, flags)
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("Reminder")
                .setContentText(reminder.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(reminder.text))
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setContentIntent(reply)
                .addAction(0, "Speak reply", reply)
                .addAction(0, "Close", close)
                .build()
            nm.notify("reminder", reminder.id.toInt(), notification)
            return true
        }

        internal fun playbackNotification(context: Context): Notification {
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(PLAYBACK_CHANNEL, "Spoken reminder playback", NotificationManager.IMPORTANCE_LOW),
            )
            return NotificationCompat.Builder(context, PLAYBACK_CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("Reading a reminder")
                .setSilent(true)
                .build()
        }
    }
}
