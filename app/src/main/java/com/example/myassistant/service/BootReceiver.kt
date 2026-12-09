package com.example.myassistant.service

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.myassistant.data.AppDatabase
import com.example.myassistant.MyAssistantApp
import kotlinx.coroutines.flow.first
import com.example.myassistant.nlu.ReminderParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Re-arms persisted reminders after reboot, package replacement, or an exact-alarm grant.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(
                Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
            )
        ) return
        val pending = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                withTimeoutOrNull(7_500L) {
                    val dao = AppDatabase.get(context).reminderDao()
                    val now = System.currentTimeMillis()
                    for (reminder in dao.pending()) {
                        if (ReminderParser.missingTask(reminder.text)) continue
                        ReminderScheduler.scheduleDelivery(
                            context,
                            reminder.id,
                            reminder.triggerAt,
                            maxOf(reminder.triggerAt, now + 2_000),
                        )
                    }
                    val app = context.applicationContext as? MyAssistantApp
                    val digestEnabled = try { app?.container?.settings?.dailyDigestEnabled?.first() == true } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
                    if (digestEnabled) {
                        DailyDigestScheduler.schedule(context)
                    }
                }
            } finally {
                scope.cancel()
                pending.finish()
            }
        }
    }
}
