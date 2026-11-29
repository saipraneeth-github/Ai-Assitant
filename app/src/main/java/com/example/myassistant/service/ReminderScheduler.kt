package com.example.myassistant.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/**
 * Schedules reminder alarms with [AlarmManager]. Shared by ReminderSkill and BootReceiver.
 *
 * Exact-alarm policy (verified 2026-11-28): `canScheduleExactAlarms()` is API 31. On Android 14+
 * SCHEDULE_EXACT_ALARM is denied by default, so we fall back to an inexact `setAndAllowWhileIdle`
 * alarm and tell the user. We deliberately do NOT use USE_EXACT_ALARM (Play restricts it to
 * alarm/calendar apps).
 */
object ReminderScheduler {

    /** Returns true if an exact alarm was scheduled, false if it fell back to inexact. */
    fun schedule(context: Context, id: Long, text: String, triggerAt: Long): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pendingIntent(context, id, text)
        return if (am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            true
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            false
        }
    }

    fun cancel(context: Context, id: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pendingIntent(context, id, ""))
    }

    private fun pendingIntent(context: Context, id: Long, text: String): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_FIRE
            putExtra(ReminderReceiver.EXTRA_ID, id)
            putExtra(ReminderReceiver.EXTRA_TEXT, text)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, id.toInt(), intent, flags)
    }
}
