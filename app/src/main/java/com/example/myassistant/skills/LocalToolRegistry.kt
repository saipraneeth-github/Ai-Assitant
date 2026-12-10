package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.IntentProposalParser
import org.json.JSONArray
import org.json.JSONObject

internal enum class ToolPermission { AUTO_RUN, ASK_FIRST, DISABLED }

internal class LocalTool<Args : Any>(
    val name: String,
    val description: String,
    private val slots: Map<String, Boolean>, // true allows null to request a follow-up
    private val decode: (JSONObject) -> Args?,
    val permission: ToolPermission = ToolPermission.AUTO_RUN,
    val keywords: Set<String> = emptySet(),
    val example: String = "",
    private val preview: ((Args) -> String)? = null,
    private val verify: (Utterance, Args) -> Boolean = { _, _ -> true },
    private val handler: suspend (SkillContext, Utterance, String, Args) -> AssistantResponse?,
) {
    private val keys = slots.keys + "intent"

    val promptKeys: String = slots.keys.joinToString(", ")

    val schema: JSONObject
        get() {
            val properties = JSONObject().put("intent", JSONObject().put("const", name))
            slots.forEach { (key, nullable) ->
                val type = if (nullable) JSONArray(listOf("string", "null")) else "string"
                properties.put(key, JSONObject().put("type", type))
            }
            return JSONObject().put("type", "object").put("properties", properties)
                .put("required", JSONArray(keys.toList())).put("additionalProperties", false)
        }

    fun prepare(
        ctx: SkillContext, utterance: Utterance, request: String, json: JSONObject,
        effectivePermission: ToolPermission = permission,
    ): (suspend () -> AssistantResponse?)? {
        if (effectivePermission == ToolPermission.DISABLED) return null
        if (json.keys().asSequence().toSet() != keys) return null
        if (slots.any { (key, nullable) -> json.opt(key) !is String && !(nullable && json.isNull(key)) }) {
            return null
        }
        val arguments = decode(json) ?: return null
        if (!verify(utterance, arguments)) return null
        return {
            if (effectivePermission == ToolPermission.ASK_FIRST) {
                AssistantResponse(
                    preview?.invoke(arguments) ?: "Run $name for this request?",
                    pending = Confirm(onYes = {
                        handler(ctx, utterance, request, arguments)
                            ?: AssistantResponse("I couldn't validate the requested details.")
                    }),
                )
            } else handler(ctx, utterance, request, arguments)
        }
    }

    init { require(permission != ToolPermission.ASK_FIRST || preview != null) }
}

internal class LocalToolRegistry(
    vararg tools: LocalTool<*>,
    private val policies: ToolPolicyStore? = null,
) {
    private val byName = tools.associateBy { it.name }

    init {
        require(byName.size == tools.size) { "Tool names must be unique" }
    }

    suspend fun hasKeywordMatch(request: String): Boolean {
        val words = request.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.toSet()
        if (words.isEmpty()) return false
        return byName.values.any { tool ->
            effective(tool) != ToolPermission.DISABLED && tool.keywords.any(words::contains)
        }
    }

    suspend fun select(request: String): List<LocalTool<*>> {
        val words = request.split(Regex("[^\\p{L}\\p{N}]+")).toSet()
        val enabled = byName.values.filter { effective(it) != ToolPermission.DISABLED }
        val ranked = enabled.sortedByDescending { tool -> tool.keywords.count(words::contains) }.take(6).toMutableList()
        // Always keep phone_skill in the prompt so Gemma can route natural speech to any skill
        // even when the user's phrasing doesn't contain a hardcoded keyword.
        val delegation = enabled.firstOrNull { it.name == "phone_skill" }
        if (delegation != null && ranked.none { it.name == "phone_skill" }) {
            if (ranked.size >= 6) ranked[ranked.lastIndex] = delegation else ranked.add(delegation)
        }
        return ranked
    }

    suspend fun dispatch(
        output: String, ctx: SkillContext, utterance: Utterance, request: String,
    ): AssistantResponse? = prepare(output, ctx, utterance, request, byName.keys)?.invoke()

    suspend fun prepare(
        output: String, ctx: SkillContext, utterance: Utterance, request: String, allowed: Set<String>,
    ): (suspend () -> AssistantResponse?)? =
        IntentProposalParser.parse(output)?.let { prepare(it, ctx, utterance, request, allowed) }

    suspend fun prepare(
        proposal: JSONObject, ctx: SkillContext, utterance: Utterance, request: String, allowed: Set<String>,
    ): (suspend () -> AssistantResponse?)? {
        val name = proposal.opt("intent") as? String ?: return null
        // E2B sometimes echoes the intent name as the skill field. Accept only that exact
        // alternate shape. The normal schema, allowlist, parser and policy checks still apply.
        if (name == "phone_skill" && proposal.keys().asSequence().toSet() == setOf("intent", "phone_skill", "command")) {
            proposal.put("skill", proposal.remove("phone_skill"))
        }
        if (name == "none" && proposal.length() == 1) return { null }
        if (name !in allowed) return null
        val tool = byName[name] ?: return null
        val permission = effective(tool)
        if (permission == ToolPermission.DISABLED) return null
        return tool.prepare(ctx, utterance, request, proposal, permission)
    }

    private suspend fun effective(tool: LocalTool<*>): ToolPermission =
        policies?.effective(tool.name, tool.permission) ?: ToolPolicyStore.clamp(tool.name, tool.permission)
}
