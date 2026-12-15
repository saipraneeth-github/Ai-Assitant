package com.example.myassistant.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.time.ZonedDateTime

/**
 * Schedules or cancels the opt-in 8:00 AM local Daily Digest notification using
 * [AlarmManager.set] with a new local target after each delivery (low battery impact, no extra permissions).
 */
internal object DailyDigestScheduler {
    private const val REQUEST_CODE = 8910

    internal fun nextLocal(now: ZonedDateTime, hour: Int = 8, minute: Int = 0): ZonedDateTime {
        val today = now.toLocalDate().atTime(hour, minute)
        val candidate = today.atZone(now.zone)
        return if (candidate.isAfter(now)) candidate else today.plusDays(1).atZone(now.zone)
    }

    fun schedule(context: Context, hourOfDay: Int = 8, minute: Int = 0) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val next = nextLocal(ZonedDateTime.now(), hourOfDay, minute)
        runCatching {
            am.set(
                AlarmManager.RTC_WAKEUP,
                next.toInstant().toEpochMilli(),
                pendingIntent(context),
            )
        }
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching { am.cancel(pendingIntent(context)) }
    }

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, DailyDigestReceiver::class.java).apply {
            action = DailyDigestReceiver.ACTION_DAILY_DIGEST
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
