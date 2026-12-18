package com.example.myassistant.service

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.myassistant.data.AppDatabase
import com.example.myassistant.data.ReminderEntity
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
                Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED,
                AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
            )
        ) return
        val pending = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                withTimeoutOrNull(7_500L) {
                    val app = context.applicationContext as? MyAssistantApp
                    val digestEnabled = try { app?.container?.settings?.dailyDigestEnabled?.first() == true } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
                    if (digestEnabled) DailyDigestScheduler.schedule(context)
                    if (intent.action == Intent.ACTION_TIMEZONE_CHANGED || intent.action == Intent.ACTION_TIME_CHANGED) return@withTimeoutOrNull
                    val dao = AppDatabase.get(context).reminderDao()
                    val now = System.currentTimeMillis()
                    val failures = restoreReminderAlarms(dao.pending()) { reminder ->
                        ReminderScheduler.scheduleDelivery(
                            context,
                            reminder.id,
                            reminder.triggerAt,
                            maxOf(reminder.triggerAt, now + 2_000),
                        )
                    }
                    if (failures > 0) android.util.Log.w("ReminderRestore", "Some alarms could not be scheduled")
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                android.util.Log.w("ReminderRestore", "Reminder restore unavailable")
            } finally {
                scope.cancel()
                pending.finish()
            }
        }
    }
}

/** A single rejected alarm must not abort the other pending reminders. */
internal suspend fun restoreReminderAlarms(
    reminders: List<ReminderEntity>,
    schedule: (ReminderEntity) -> Unit,
): Int {
    var failed = 0
    for (reminder in reminders) {
        currentCoroutineContext().ensureActive()
        if (ReminderParser.missingTask(reminder.text)) continue
        try {
            schedule(reminder)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: RuntimeException) {
            failed++
        }
    }
    return failed
}
