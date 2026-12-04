package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.nlu.IntentProposalParser
import org.json.JSONObject

/** On-device adaptation of the task-level probe in Google Research's Harness². */
internal class IntentRefinement(private val llm: LlmEngine) {
    suspend fun prepare(
        prompt: String,
        probe: suspend (JSONObject) -> (suspend () -> AssistantResponse?)?,
    ): (suspend () -> AssistantResponse?)? {
        val initial = IntentProposalParser.parse(llm.generate(prompt, maxTokens = 128))
        if (initial != null) probe(initial)?.let { return it }

        val feedback = if (initial == null) {
            "Format retry. Return exactly one flat JSON object with the required keys and no surrounding text."
        } else {
            "Validation retry. The proposal failed a tool, command, or argument check. " +
                "Use an allowed intent and copy necessary details from the current request. " +
                "If the request is unsupported, return {\"intent\":\"none\"}."
        }
        val revision = IntentProposalParser.parse(llm.generate("$prompt\n$feedback", maxTokens = 128))
            ?: return null
        return probe(revision)
    }
}
