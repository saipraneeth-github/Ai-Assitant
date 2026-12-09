package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance

/**
 * Applies persisted tool policies to deterministic skills (T-081). The safety floor is enforced by
 * [ToolPolicyStore]; this wrapper only reads the effective policy. Skills that already present a
 * precise confirmation for the matched operation are delegated directly to avoid double prompts.
 */
internal class PolicyEnforcedSkill(
    private val delegate: Skill,
    private val policies: ToolPolicyStore,
) : Skill {
    override val id: String get() = delegate.id

    override fun match(utterance: Utterance): Match? = delegate.match(utterance)

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val key = policyKey(delegate.id, match)
        return when (policies.effective(key, ToolPolicyCatalog.defaultFor(key))) {
            ToolPermission.DISABLED -> AssistantResponse("That tool is turned off in Settings.")
            ToolPermission.AUTO_RUN -> delegate.run(ctx, utterance, match)
            ToolPermission.ASK_FIRST -> {
                if (selfConfirming(delegate.id, match)) delegate.run(ctx, utterance, match)
                else AssistantResponse(
                    spoken = "Allow ${label(key)} for this request?",
                    display = "Allow ${label(key)} for this request?\n${utterance.raw}",
                    pending = Confirm(onYes = { delegate.run(ctx, utterance, match) }),
                )
            }
        }
    }

    private fun label(key: String): String =
        ToolPolicyCatalog.all.firstOrNull { it.name == key }?.label ?: key

    private companion object {
        fun policyKey(id: String, match: Match): String = when {
            id == "sms" -> "send_sms_draft"
            id == "list" && match.slots["op"] == "clear" -> "clear_list"
            id == "memory" && match.slots["op"] == "clear" -> "clear_memory"
            else -> id
        }

        fun selfConfirming(id: String, match: Match): Boolean = when (id) {
            "call", "whatsapp_reply", "weather" -> true
            "create_calendar_event" -> !match.slots.containsKey("agenda")
            "sms" -> match.slots["send"] == "true"
            "whatsapp" -> match.slots["draft"] == "true"
            "list", "memory" -> match.slots["op"] == "clear"
            else -> false
        }
    }
}
