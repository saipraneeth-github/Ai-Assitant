package com.example.myassistant.skills

import android.content.ClipboardManager
import android.content.Context
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.web.PrivatePipeline

/**
 * Summarizes the clipboard only while the foreground activity has window focus (T-056). Clipboard
 * text is treated as data: a URL requires separate approval before it leaves the device.
 */
internal class ClipboardSummarizeSkill(
    private val pipeline: PrivatePipeline,
    private val isFocused: suspend () -> Boolean,
    private val offerUrlSummary: suspend (String) -> AssistantResponse,
    private val readClipboard: (Context) -> String? = ::defaultClipboardText,
) : Skill {
    override val id = "clipboard_summarize"

    override fun match(utterance: Utterance): Match? =
        if (command.matches(utterance.text)) Match(1f) else null

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        if (utterance.origin != InputOrigin.DIRECT_USER) {
            return AssistantResponse("I only summarize the clipboard when you ask directly.")
        }
        if (!isFocused()) {
            return AssistantResponse("Return to the assistant and keep it on screen to summarize the clipboard.")
        }
        val text = try {
            readClipboard(ctx.appContext)?.trim().orEmpty()
        } catch (_: SecurityException) {
            return AssistantResponse("Android blocked clipboard access. Copy the text again and try here.")
        }
        if (text.isEmpty()) return AssistantResponse("Your clipboard is empty.")
        val url = URL.find(text)?.value
        return (if (url != null) offerUrlSummary(url) else pipeline.summarizeText(text)).copy(sessionOnly = true)
    }

    private companion object {
        val command = Regex("^(?:summari[sz]e (?:the )?clipboard|summari[sz]e what i copied)$")
        val URL = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)

        fun defaultClipboardText(context: Context): String? {
            val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
            val clip = clipboard.primaryClip ?: return null
            if (clip.itemCount == 0) return null
            return clip.getItemAt(0).coerceToText(context)?.toString()
        }
    }
}
