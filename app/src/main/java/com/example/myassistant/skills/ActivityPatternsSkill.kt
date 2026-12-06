package com.example.myassistant.skills

import com.example.myassistant.core.*
import com.example.myassistant.data.ActionLogEntity
import java.time.Instant
import java.time.ZoneId

internal data class PatternSuggestion(
    val summary: String,
    val actionPrompt: String,
)

/** Summarizes local activity on distinct days. Only counts successful, still-active writes. */
internal class ActivityPatternsSkill(
    private val history: suspend () -> List<ActionLogEntity>,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : Skill {
    override val id = "activity_patterns"
    override fun match(utterance: Utterance) = Match(1f).takeIf {
        utterance.text in setOf("show my activity patterns", "what are my activity patterns")
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val frequent = detectFrequent(history(), zone)
        return AssistantResponse(
            if (frequent.isEmpty()) {
                "I need similar note or reminder activity on three different days to identify a pattern."
            } else {
                frequent.joinToString(" ") { "You often ${it.first} (${it.second} days)." }
            },
        )
    }

    companion object {
        fun detectSuggestions(
            logs: List<ActionLogEntity>,
            zone: ZoneId = ZoneId.systemDefault(),
        ): List<PatternSuggestion> = detectFrequent(logs, zone).map { (label, days) ->
            val prompt = when {
                label.startsWith("create reminders") -> "show my reminders"
                else -> "show my notes"
            }
            PatternSuggestion(
                summary = "Pattern: you often $label ($days days)",
                actionPrompt = prompt,
            )
        }

        private fun detectFrequent(
            logs: List<ActionLogEntity>,
            zone: ZoneId,
        ): List<Pair<String, Int>> {
            val dates = logs.filter { !it.undone && it.outcome == ActionLogEntity.OUTCOME_SUCCESS }.mapNotNull {
                val action = when (it.opType) {
                    ActionLogEntity.OP_CREATE_NOTE -> "save notes"
                    ActionLogEntity.OP_CREATE_REMINDER -> "create reminders"
                    else -> return@mapNotNull null
                }
                val time = Instant.ofEpochMilli(it.timestampMs).atZone(zone)
                val period = when (time.hour) {
                    in 5..11 -> "in the morning"
                    in 12..16 -> "in the afternoon"
                    in 17..21 -> "in the evening"
                    else -> "at night"
                }
                ("$action $period") to time.toLocalDate()
            }.distinct()
            return dates.groupingBy { it.first }.eachCount()
                .filterValues { it >= 3 }
                .entries
                .sortedByDescending { it.value }
                .map { it.key to it.value }
        }
    }
}
