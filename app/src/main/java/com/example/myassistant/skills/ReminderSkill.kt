package com.example.myassistant.skills

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.room.withTransaction
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.ActionLogEntity
import com.example.myassistant.data.AppDatabase
import com.example.myassistant.data.ReminderEntity
import com.example.myassistant.nlu.ReminderParser
import com.example.myassistant.nlu.ReminderClock
import com.example.myassistant.service.ReminderScheduler
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException

/**
 * Sets a local reminder: stored in Room, scheduled with AlarmManager, fired as a notification by
 * ReminderReceiver, and re-scheduled on boot by BootReceiver. Creation is logged transactionally so
 * UndoSkill can remove it and cancel its alarm (T-081).
 */
class ReminderSkill(
    private val database: AppDatabase,
    private val schedule: (Context, Long, String, Long) -> Boolean = ReminderScheduler::schedule,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : Skill {
    override val id = "reminder"

    private val reminderDao = database.reminderDao()

    // Routing is stable for a given phrase; the trigger time is computed at match time (≈ run time).
    override fun match(utterance: Utterance): Match? {
        val request = ReminderParser.normalizeRequest(utterance.text) ?: return null
        ReminderParser.timeOnly(request.removePrefix("remind me "))?.let {
            return Match(1f, mapOf("timeOnly" to it))
        }
        ReminderClock.ambiguousRequest(request)?.let {
            return Match(1.0f, mapOf("clarify" to "true"))
        }
        val cmd = ReminderParser.parse(utterance.text, nowMillis()) ?: return Match(
            1f, mapOf("task" to request.removePrefix("remind me ").removePrefix("to ")),
        )
        return Match(1.0f, mapOf("text" to cmd.text, "triggerAt" to cmd.triggerAtEpochMs.toString()))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        match.slots["timeOnly"]?.let { time ->
            return AssistantResponse("What should I remind you about?", pending = object : PendingAction {
                override suspend fun onReply(reply: Utterance): AssistantResponse {
                    if (reply.text in setOf("cancel", "stop", "no")) return AssistantResponse(Spoken.CANCELLED)
                    if (ReminderParser.missingTask(reply.text)) {
                        return AssistantResponse("I still need the task. What should I remind you about?", pending = this)
                    }
                    val timeReply = checkNotNull(askTime(ctx, reply.raw.trim()).pending)
                    return timeReply.onReply(Utterance(time))
                }
            })
        }
        if (match.slots["clarify"] == "true") {
            val (text, clock) = ReminderParser.normalizeRequest(utterance.text)?.let(ReminderClock::ambiguousRequest)
                ?: return AssistantResponse(Spoken.DIDNT_CATCH)
            return clarifyReminderPeriod(clock, nowMillis) { trigger ->
                run(ctx, utterance, Match(1f, mapOf("text" to text, "triggerAt" to trigger.toString())))
            }
        }
        if ("task" in match.slots) {
            val task = match.slots.getValue("task")
            if (task.isBlank()) return AssistantResponse("What should I remind you about?", pending = object : PendingAction {
                override suspend fun onReply(reply: Utterance): AssistantResponse =
                    if (reply.text in setOf("cancel", "stop", "no")) AssistantResponse(Spoken.CANCELLED)
                    else askTime(ctx, reply.raw.trim())
            })
            return askTime(ctx, task)
        }
        // Notifications need POST_NOTIFICATIONS on Android 13+; ask via the UI if missing.
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx.appContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return AssistantResponse(
                "Allow notifications so I can alert you when this reminder is due.",
                needsPermission = Manifest.permission.POST_NOTIFICATIONS,
                afterPermissionGranted = { run(ctx, utterance, match) },
            )
        }

        val text = match.slots.getValue("text")
        val triggerAt = match.slots.getValue("triggerAt").toLong()
        if (triggerAt <= nowMillis()) return askTime(ctx, text)
        var reminderId = 0L
        var logId = 0L
        database.withTransaction {
            reminderId = reminderDao.insert(ReminderEntity(text = text, triggerAt = triggerAt))
            logId = database.actionLogDao().insert(
                ActionLogEntity(
                    opType = ActionLogEntity.OP_CREATE_REMINDER,
                    timestampMs = nowMillis(),
                    outcome = ActionLogEntity.OUTCOME_SUCCESS,
                    targetTable = ActionLogEntity.TABLE_REMINDERS,
                    targetRowId = reminderId,
                ),
            )
        }
        val exact = try {
            schedule(ctx.appContext, reminderId, text, triggerAt)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            database.withTransaction {
                reminderDao.delete(reminderId)
                database.actionLogDao().setOutcome(logId, ActionLogEntity.OUTCOME_FAILED)
            }
            return AssistantResponse("I couldn't schedule that reminder. Try again.")
        }

        val diffMin = (triggerAt - nowMillis()) / 60000
        val timeStr = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(triggerAt))
        val whenPhrase = if (diffMin in 1..59) "in $diffMin minutes" else "at $timeStr"
        val result = if (exact) {
            AssistantResponse("Okay, I'll remind you $whenPhrase.")
        } else {
            AssistantResponse("Okay, I'll remind you around $whenPhrase (exact alarms are off).")
        }
        return result.copy(panel = com.example.myassistant.core.ResponsePanel.REMINDERS)
    }

    private fun askTime(ctx: SkillContext, task: String): AssistantResponse =
        askReminderTime("When should I remind you?", nowMillis) { trigger ->
            run(ctx, Utterance(task), Match(1f, mapOf("text" to task, "triggerAt" to trigger.toString())))
        }
}

internal fun askReminderTime(
    prompt: String,
    nowMillis: () -> Long = System::currentTimeMillis,
    schedule: suspend (Long) -> AssistantResponse,
): AssistantResponse = AssistantResponse(prompt, pending = object : PendingAction {
    override suspend fun onReply(reply: Utterance): AssistantResponse {
        if (reply.text in setOf("cancel", "stop", "close", "never mind")) return AssistantResponse(Spoken.CANCELLED)
        ReminderParser.relativeSeconds(reply.text)?.let { return schedule(nowMillis() + it * 1000L) }
        val clock = ReminderClock.parse(reply.text)
            ?: return askReminderTime("Say a time, like in ten minutes or at 6 P.M.", nowMillis, schedule)
        if (clock.needsPeriod) return clarifyReminderPeriod(clock, nowMillis, schedule)
        return clock.triggerAt(nowMillis())?.let { schedule(it) }
            ?: askReminderTime("That time has passed. What time should I use?", nowMillis, schedule)
    }
})

internal fun clarifyReminderPeriod(
    clock: ReminderClock,
    nowMillis: () -> Long,
    schedule: suspend (Long) -> AssistantResponse,
): AssistantResponse = AssistantResponse(
    "A.M. or P.M.?",
    pending = object : PendingAction {
        override suspend fun onReply(reply: Utterance): AssistantResponse {
            if (reply.text in setOf("cancel", "stop", "no", "never mind", "abort")) {
                return AssistantResponse(Spoken.CANCELLED)
            }
            val parsedReply = ReminderClock.parse(reply.text)
            val resolvedClock = if (parsedReply != null && !parsedReply.needsPeriod) {
                parsedReply
            } else {
                val period = ReminderClock.extractPeriod(reply.text)
                    ?: return AssistantResponse(
                        "Say A.M. or morning, or P.M. or evening.",
                        pending = this,
                    )
                clock.copy(period = period)
            }
            val trigger = resolvedClock.triggerAt(nowMillis())
                ?: return AssistantResponse("That time has already passed.")
            return schedule(trigger)
        }
    },
)
