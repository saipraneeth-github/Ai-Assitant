package com.example.myassistant.nlu

import org.json.JSONObject

internal sealed interface IntentProposal {
    data class Timer(val duration: String?) : IntentProposal
    data class Reminder(val text: String, val time: String?) : IntentProposal
}

/** The fallback accepts a single flat JSON object with strings or null values. */
internal object IntentProposalParser {
    private const val JSON_STRING = """"(?:[^"\\\x00-\x1f]|\\(?:["\\/bfnrt]|u[0-9a-fA-F]{4}))*""""
    private const val FIELD = """"([a-z][a-z_]{0,31})"\s*:\s*(null|$JSON_STRING)"""
    private val objectPattern = Regex("""\{\s*$FIELD(?:\s*,\s*$FIELD)*\s*\}""")
    private val fieldPattern = Regex(FIELD)

    fun parse(output: String): JSONObject? {
        if (output.length > 1100) return null
        val trimmed = output.trim().removePrefix("\uFEFF").trimStart()
        // Repair transport wrappers only. Never reconstruct arguments or extract JSON from prose.
        val input = if (trimmed.startsWith("```json\n") || trimmed.startsWith("```\n") ||
            trimmed.startsWith("```json\r\n") || trimmed.startsWith("```\r\n")) {
            if (!trimmed.endsWith("\n```")) return null
            trimmed.substringAfter('\n').dropLast(3).trim()
        } else trimmed
        if (input.length > 1024 || !objectPattern.matches(input)) return null
        val keys = fieldPattern.findAll(input).map { it.groupValues[1] }.toList()
        if (keys.distinct().size != keys.size) return null
        return JSONObject(input)
    }
}
