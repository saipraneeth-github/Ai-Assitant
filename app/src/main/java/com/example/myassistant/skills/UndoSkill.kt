package com.example.myassistant.skills

import android.content.Context
import androidx.room.withTransaction
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.ActionLogEntity
import com.example.myassistant.data.AppDatabase
import com.example.myassistant.service.ReminderReceiver
import com.example.myassistant.service.ReminderScheduler

/**
 * Undo the latest assistant-owned note or reminder (T-081). The target row is deleted and its action
 * log entry is marked undone in one Room transaction; reminder alarms are cancelled by stable id.
 */
internal class UndoSkill(
    private val database: AppDatabase,
    private val cancelReminder: (Context, Long) -> Unit = ReminderScheduler::cancel,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : Skill {
    override val id = "undo"

    override fun match(utterance: Utterance): Match? =
        if (command.matches(utterance.text)) Match(1f) else null

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val result = try {
            database.withTransaction {
                val log = database.actionLogDao().latestUndoable() ?: return@withTransaction null
                // Check the banner target inside the same transaction as the delete, even after confirmation.
                val expected = match.slots["undoActionId"]
                if (expected != null && expected.toLongOrNull() != log.id) return@withTransaction null
                val rowId = log.targetRowId ?: return@withTransaction null
                val deleted = when (log.targetTable) {
                    ActionLogEntity.TABLE_NOTES -> database.noteDao().deleteById(rowId)
                    ActionLogEntity.TABLE_REMINDERS -> database.reminderDao().delete(rowId)
                    else -> 0
                }
                if (deleted > 0 && log.targetTable == ActionLogEntity.TABLE_REMINDERS) {
                    cancelReminder(ctx.appContext, rowId)
                    ReminderReceiver.clearAlert(ctx.appContext, rowId)
                }
                database.actionLogDao().markUndone(log.id)
                database.actionLogDao().insert(
                    ActionLogEntity(
                        opType = ActionLogEntity.OP_UNDO,
                        timestampMs = nowMillis(),
                        outcome = if (deleted > 0) ActionLogEntity.OUTCOME_SUCCESS else ActionLogEntity.OUTCOME_MISSING,
                        targetTable = log.targetTable,
                        targetRowId = rowId,
                        undone = true,
                    ),
                )
                log to deleted
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            return AssistantResponse("I couldn't undo that action. Try again.")
        } ?: return if ("undoActionId" in match.slots) AssistantResponse("That action is no longer available to undo.")
        else AssistantResponse("There's nothing to undo.")

        val (log, deleted) = result
        return when {
            deleted == 0 -> AssistantResponse("That item is already gone.")
            log.targetTable == ActionLogEntity.TABLE_REMINDERS -> AssistantResponse("Undone. I cancelled that reminder.")
            else -> AssistantResponse("Undone. I removed that note.")
        }
    }

    private companion object {
        val command = Regex("^(?:undo(?: my)? last action|undo that|undo last action|undo)$")
    }
}
