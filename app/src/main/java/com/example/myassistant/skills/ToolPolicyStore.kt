package com.example.myassistant.skills

import com.example.myassistant.data.ToolPolicyDao
import com.example.myassistant.data.ToolPolicyEntity
import kotlinx.coroutines.flow.Flow

/**
 * Persisted per-tool policies with an immutable safety floor (T-081). High-risk tools can be
 * disabled or require review, but can never be saved as AUTO_RUN.
 */
internal class ToolPolicyStore(private val dao: ToolPolicyDao) {
    suspend fun effective(toolName: String, default: ToolPermission): ToolPermission {
        val saved = dao.byName(toolName)?.policy?.let(::parse)
        return clamp(toolName, saved ?: default)
    }

    /** Missing or malformed preferences cannot enable background inference. */
    suspend fun allowsPassiveMemory(): Boolean =
        effective("memory", ToolPermission.DISABLED) == ToolPermission.AUTO_RUN

    // Skip sources that require their own approval. A search approval is not a
    // substitute for an individual tool's consent. Read preferences in one snapshot.
    suspend fun searchableSources(implicit: Boolean): Set<String> {
        val saved = dao.all().associate { it.toolName to it.policy }
        fun automatic(key: String): Boolean {
            val value = saved[key]
            val policy = if (value == null) ToolPolicyCatalog.defaultFor(key) else parse(value)
            return policy == ToolPermission.AUTO_RUN
        }
        if (implicit && !automatic("personal_search")) return emptySet()
        return buildSet {
            add("Document")
            if (automatic("note")) add("note")
            if (automatic("list")) add("List")
            if (automatic("navigate")) add("Place")
            if (!implicit) {
                if (automatic("reminder")) add("reminder")
                if (automatic("memory")) add("memory")
                add("Past chat (you)")
                add("Past chat (assistant)")
            }
        }
    }

    suspend fun set(toolName: String, policy: ToolPermission) {
        dao.upsert(ToolPolicyEntity(toolName, clamp(toolName, policy).name))
    }

    fun observeAll(): Flow<List<ToolPolicyEntity>> = dao.observeAll()

    companion object {
        val SAFETY_FLOOR: Set<String> = setOf(
            "call",
            "send_sms_draft",
            "create_calendar_event",
            "whatsapp",
            "whatsapp_reply",
            "clear_list",
            "clear_memory",
        )

        fun clamp(toolName: String, policy: ToolPermission): ToolPermission =
            if (toolName in SAFETY_FLOOR && policy == ToolPermission.AUTO_RUN) ToolPermission.ASK_FIRST else policy

        fun parse(raw: String): ToolPermission? =
            ToolPermission.entries.firstOrNull { it.name == raw }
    }
}

/** One editable policy row shown in Settings. [name] is the stable tool/skill key. */
internal data class ToolPolicyDefinition(
    val name: String,
    val label: String,
    val default: ToolPermission,
)

internal object ToolPolicyCatalog {
    val all: List<ToolPolicyDefinition> = listOf(
        ToolPolicyDefinition("timer", "Timer", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("set_timer", "Timer (model fallback)", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("alarm", "Alarm", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("reminder", "Reminder", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("note", "Notes", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("add_note", "Add note (model fallback)", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("undo", "Undo last action", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("call", "Phone call", ToolPermission.ASK_FIRST),
        ToolPolicyDefinition("send_sms_draft", "SMS drafts and confirmed sends", ToolPermission.ASK_FIRST),
        ToolPolicyDefinition("create_calendar_event", "Calendar event", ToolPermission.ASK_FIRST),
        ToolPolicyDefinition("whatsapp", "WhatsApp", ToolPermission.ASK_FIRST),
        ToolPolicyDefinition("whatsapp_reply", "WhatsApp reply", ToolPermission.ASK_FIRST),
        ToolPolicyDefinition("list", "Lists", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("clear_list", "Clear a list", ToolPermission.ASK_FIRST),
        ToolPolicyDefinition("memory", "Saved memory (Auto also learns from chat)", ToolPermission.ASK_FIRST),
        ToolPolicyDefinition("clear_memory", "Clear saved memory", ToolPermission.ASK_FIRST),
        ToolPolicyDefinition("web", "Web lookup", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("weather", "Weather", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("device", "Device controls", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("media", "Media controls", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("navigate", "Navigation", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("notifications", "Notification reading", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("briefing", "Daily briefing", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("routine", "Routines", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("unit_convert", "Unit conversion", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("calculator", "Calculator", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("calculate", "Calculator (model extraction)", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("clipboard_summarize", "Summarize clipboard", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("activity_patterns", "Local activity patterns", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("capture", "Note + reminder capture", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("personal_search", "Search my notes", ToolPermission.AUTO_RUN),
        ToolPolicyDefinition("write_assist", "Draft, rewrite, and summarize text", ToolPermission.AUTO_RUN),
    )

    fun defaultFor(name: String): ToolPermission =
        all.firstOrNull { it.name == name }?.default
            ?: if (name in ToolPolicyStore.SAFETY_FLOOR) ToolPermission.ASK_FIRST else ToolPermission.AUTO_RUN
}
