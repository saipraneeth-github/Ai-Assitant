package com.example.myassistant.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.myassistant.data.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Re-schedules pending reminders after the phone reboots (alarms are cleared on reboot).
 * Reminders whose time passed while the phone was off are marked fired (v1 behavior).
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val dao = AppDatabase.get(context).reminderDao()
                val now = System.currentTimeMillis()
                for (reminder in dao.pending()) {
                    if (reminder.triggerAt > now) {
                        ReminderScheduler.schedule(context, reminder.id, reminder.text, reminder.triggerAt)
                    } else {
                        dao.markFired(reminder.id)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
