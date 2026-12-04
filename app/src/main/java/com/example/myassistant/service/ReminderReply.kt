package com.example.myassistant.service

import android.content.Context
import androidx.room.withTransaction
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.AppDatabase
import com.example.myassistant.data.ReminderEntity
import com.example.myassistant.skills.askReminderTime
import kotlinx.coroutines.CancellationException

/** Applies replies only to the exact occurrence that was announced. */
internal class ReminderReply(
    private val context: Context,
    private val database: AppDatabase,
    private val reminder: ReminderEntity,
) {
    private val dao = database.reminderDao()
    private var pending: PendingAction? = null
    var finished = false
        private set

    suspend fun answer(text: String): AssistantResponse {
        val command = Utterance(text).text.removePrefix("please ").removeSuffix(" please")
        val response = when {
            command in setOf("close", "close it", "dismiss", "dismiss it", "done") -> close()
            command in setOf("postpone", "postpone it", "snooze", "snooze it") -> askForTime()
            command.startsWith("postpone ") || command.startsWith("snooze ") -> {
                val time = command.substringAfter(' ').removePrefix("it ")
                checkNotNull(askForTime().pending).onReply(Utterance(time))
            }
            else -> pending?.onReply(Utterance(command)) ?: AssistantResponse("Say postpone or close.")
        }
        pending = response.pending
        return response
    }

    private fun askForTime(prompt: String = "What time should I remind you again?"): AssistantResponse =
        askReminderTime(prompt, schedule = ::postpone)

    private suspend fun close(): AssistantResponse {
        if (dao.close(reminder.id, reminder.triggerAt) != 0) {
            ReminderReceiver.clearAlert(context, reminder.id)
        }
        finished = true
        return AssistantResponse("Reminder closed.")
    }

    private suspend fun postpone(newTime: Long): AssistantResponse {
        val exact = try {
            database.withTransaction {
                if (dao.postpone(reminder.id, reminder.triggerAt, newTime) == 0) null
                else ReminderScheduler.schedule(context, reminder.id, reminder.text, newTime)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: RuntimeException) {
            return askForTime("I couldn’t move it. What time should I try?")
        }
        if (exact != null) ReminderReceiver.clearAlert(context, reminder.id)
        finished = true
        return AssistantResponse(when (exact) {
            true -> "Okay, I’ll remind you again."
            false -> "Okay, I’ll remind you again. Exact alarms are off, so it may be late."
            null -> "That reminder has already been closed or moved."
        })
    }
}
