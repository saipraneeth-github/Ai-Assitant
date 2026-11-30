package com.example.myassistant.skills

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.PermissionNeeded
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.ReminderDao
import com.example.myassistant.data.ReminderEntity
import com.example.myassistant.nlu.ReminderParser
import com.example.myassistant.nlu.ReminderClock
import com.example.myassistant.service.ReminderScheduler
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Sets a local reminder (T-025): stored in Room, scheduled with AlarmManager, fired as a
 * notification by ReminderReceiver, and re-scheduled on boot by BootReceiver.
 */
class ReminderSkill(private val reminderDao: ReminderDao) : Skill {
    override val id = "reminder"

    // Routing is stable for a given phrase; the trigger time is computed at match time (≈ run time).
    override fun match(utterance: Utterance): Match? {
        ReminderClock.ambiguousRequest(utterance.text)?.let {
            return Match(1.0f, mapOf("clarify" to "true"))
        }
        val cmd = ReminderParser.parse(utterance.text, System.currentTimeMillis()) ?: return null
        return Match(1.0f, mapOf("text" to cmd.text, "triggerAt" to cmd.triggerAtEpochMs.toString()))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        if (match.slots["clarify"] == "true") {
            val (text, clock) = ReminderClock.ambiguousRequest(utterance.text)
                ?: return AssistantResponse(Spoken.DIDNT_CATCH)
            return clarifyReminderPeriod(clock, System::currentTimeMillis) { trigger ->
                run(ctx, utterance, Match(1f, mapOf("text" to text, "triggerAt" to trigger.toString())))
            }
        }
        // Notifications need POST_NOTIFICATIONS on Android 13+; ask via the UI if missing.
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx.appContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw PermissionNeeded(Manifest.permission.POST_NOTIFICATIONS)
        }

        val text = match.slots.getValue("text")
        val triggerAt = match.slots.getValue("triggerAt").toLong()
        val id = reminderDao.insert(ReminderEntity(text = text, triggerAt = triggerAt))
        val exact = ReminderScheduler.schedule(ctx.appContext, id, text, triggerAt)

        val diffMin = (triggerAt - System.currentTimeMillis()) / 60000
        val timeStr = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(triggerAt))
        val whenPhrase = if (diffMin in 1..59) "in $diffMin minutes" else "at $timeStr"
        return if (exact) {
            AssistantResponse("Okay, I'll remind you $whenPhrase.")
        } else {
            AssistantResponse("Okay, I'll remind you around $whenPhrase (exact alarms are off).")
        }
    }

}

internal fun clarifyReminderPeriod(
    clock: ReminderClock,
    nowMillis: () -> Long,
    schedule: suspend (Long) -> AssistantResponse,
): AssistantResponse = AssistantResponse(
    "A.M. or P.M.?",
    pending = object : PendingAction {
        override suspend fun onReply(reply: Utterance): AssistantResponse {
            val period = ReminderClock.normalizePeriod(reply.text)
            if (period != "am" && period != "pm") return AssistantResponse(Spoken.CANCELLED)
            val trigger = clock.copy(period = period).triggerAt(nowMillis())
                ?: return AssistantResponse("That time has already passed.")
            return schedule(trigger)
        }
    },
)
