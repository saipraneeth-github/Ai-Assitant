package com.example.myassistant.core

import android.util.Log
import com.example.myassistant.nlu.MediaAction
import com.example.myassistant.nlu.PlaybackInstruction
import com.example.myassistant.nlu.SemanticIntentBridge
import kotlinx.coroutines.CancellationException

internal object TopicReset {
    const val reply = "Conversation context cleared."
    fun matches(text: String) = text == "clear conversation context" || text == "new topic" || text == "change the subject"
}

class SkillRouter(
    private val skills: List<Skill>,
    private val localFallback: (suspend (SkillContext, Utterance) -> AssistantResponse?)? = null,
    private val offlineAnswer: (suspend (SkillContext, Utterance) -> AssistantResponse)? = null,
    private val isCombinedSearch: (String) -> Boolean = { false },
    private val isCapture: (String) -> Boolean = { false },
    private val noMatch: suspend (SkillContext, Utterance) -> AssistantResponse = { ctx, u ->
        skills.firstOrNull { it.id == "web" }
            ?.run(ctx, u, Match(0.3f, mapOf("query" to u.raw)))
            ?: AssistantResponse(Spoken.OFFER_SEARCH)
    },
    /**
     * Hook called after every completed turn (including web search, contacts, weather, device
     * actions) so the conversational LLM always retains full multi-turn context across the chat.
     */
    private val onTurnCompleted: ((userText: String, response: AssistantResponse) -> Unit)? = null,
    private val corrections: CommandCorrections? = null,
    private val semanticBridge: SemanticIntentBridge? = null,
    private val onFailure: suspend (String) -> Unit = {},
    /**
     * Returns true when an active multi-turn dialogue exists, allowing standalone replies
     * like "Yes, go ahead" or "No thanks" to continue the conversation instead of aborting
     * with "There is no action waiting for confirmation."
     */
    private val hasConversationContext: () -> Boolean = { false },
    private val onDirectTurnStarted: (utterance: Utterance, hasPendingAction: Boolean) -> Unit = { _, _ -> },
) {
    private val literalSkills = skills.filter { it.id == "research" || it.id == "explicit_web" }
    private val ruleSkills = skills - literalSkills.toSet()

    suspend fun handle(ctx: SkillContext, u: Utterance, pending: PendingAction? = null): AssistantResponse =
        handle(ctx, u, pending) {}

    internal suspend fun handle(ctx: SkillContext, u: Utterance, pending: PendingAction?, onExecute: () -> Unit): AssistantResponse =
        try {
            if (u.origin == InputOrigin.DIRECT_USER) onDirectTurnStarted(u, pending != null)
            // A literal text analysis request can quote commands as source material.
            val analysis = if (u.origin == InputOrigin.DIRECT_USER && pending == null) {
                val skill = skills.firstOrNull { it.id == "write_assist" }
                val match = skill?.match(u)
                val operation = match?.slots?.get("op")
                if (skill != null && match != null && (operation == "summary" || operation == "key_points" || operation == "action_items")) {
                    skill to match
                } else null
            } else null
            val playback = if (u.origin == InputOrigin.DIRECT_USER && analysis == null) PlaybackInstruction.inspect(u.raw)
                else PlaybackInstruction.Constraint.NONE
            val response = when {
                u.origin != InputOrigin.DIRECT_USER -> AssistantResponse("I only run actions from your own commands.")
                analysis != null -> {
                    onExecute()
                    analysis.first.run(ctx, u, analysis.second)
                }
                playback == PlaybackInstruction.Constraint.CONFLICT -> {
                    Log.i(TAG, "route stage=playback_guard result=clarify")
                    AssistantResponse(
                        "I heard conflicting playback instructions. Nothing played. Please say the request again.",
                    )
                }
                playback == PlaybackInstruction.Constraint.WITHHOLD -> searchWithoutPlayback(ctx, u, onExecute)
                pending != null -> {
                    onExecute()
                    pending.onReply(u)
                }
                else -> route(ctx, u, onExecute)
            }
            if (u.origin == InputOrigin.DIRECT_USER && playback != PlaybackInstruction.Constraint.CONFLICT &&
                response.pending == null && response.needsPermission == null
            ) {
                onTurnCompleted?.invoke(u.raw, response)
            }
            response
        } catch (e: CancellationException) {
            throw e
        } catch (e: PermissionNeeded) {
            AssistantResponse(Spoken.needPermission(describe(e.permission)), needsPermission = e.permission)
        } catch (e: Exception) {
            recordFailure("TOOL_EXCEPTION")
            Log.e("SkillRouter", "Skill failed: ${e.javaClass.simpleName}")   // no message: may contain PII
            AssistantResponse(Spoken.failed("that request"))
        }

    /** A UI undo is a scoped action, never a free-text command or a learned correction. */
    internal suspend fun quickUndo(ctx: SkillContext, actionId: Long): AssistantResponse {
        val undo = skills.firstOrNull { it.id == "undo" && actionId > 0 }
            ?: return AssistantResponse("Undo is unavailable.")
        // Use the registered (policy-wrapped) skill, including its normal approval/disabled behavior.
        return undo.run(ctx, Utterance("Undo this save"), Match(1f, mapOf("undoActionId" to actionId.toString())))
    }

    private suspend fun searchWithoutPlayback(
        ctx: SkillContext,
        utterance: Utterance,
        onExecute: () -> Unit,
    ): AssistantResponse {
        // Never pass a denial into a pending approval, learned correction, semantic matcher, or LLM.
        // Only an independently matched, explicit search-only request can still reach the media tool.
        if (!promptOverride.containsMatchIn(utterance.text) &&
            !multipleCommands.containsMatchIn(utterance.text)
        ) {
            val media = skills.firstOrNull { it.id == "media" }
            val match = media?.match(utterance)
            if (media != null && match != null && match.slots["action"] == MediaAction.SEARCH.name &&
                match.slots["searchOnly"] == "true" && match.slots["noPlayback"] == "true"
            ) {
                onExecute()
                return media.run(ctx, utterance, match)
            }
        }
        return AssistantResponse("Nothing played. If you want search results only, say the song and app again.")
    }

    private suspend fun recordFailure(reason: String) {
        try { onFailure(reason) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }

    private suspend fun route(ctx: SkillContext, u: Utterance, onExecute: () -> Unit, useCorrections: Boolean = true): AssistantResponse {
        if (useCorrections && TopicReset.matches(u.text) && localFallback != null) {
            onExecute()
            semanticBridge?.clearWorkingMemory()
            return localFallback.invoke(ctx, u) ?: AssistantResponse("No conversation to clear.")
        }
        if (YesNo.isStandaloneReply(u.text)) {
            if (hasConversationContext() && offlineAnswer != null) {
                Log.i(TAG, "route stage=conversational_reply -> stage=2b_ai_answer")
                onExecute()
                return offlineAnswer.invoke(ctx, u)
            }
            return AssistantResponse("There is no action waiting for confirmation.")
        }
        if (promptOverride.containsMatchIn(u.text)) return AssistantResponse("Tell me the action you want in your own words.")
        if (multipleCommands.containsMatchIn(u.text) && !isCombinedSearch(u.raw) && !isCapture(u.text)) {
            return AssistantResponse("Please give me one command at a time.")
        }
        // Only literal requests can name an external destination. Never infer one from
        // a learned correction, normalized URL or semantically generated canonical command.
        if (useCorrections) {
            for (skill in literalSkills) {
                val explicit = skill.match(u) ?: continue
                onExecute()
                return skill.run(ctx, u, explicit)
            }
        }
        val ruleUtterance = normalizeForRules(u)
        if (useCorrections) {
            corrections?.handle(u) { target -> route(ctx, target, onExecute, false) }?.let { return it }
            if (ruleUtterance.raw != u.raw) {
                corrections?.handle(ruleUtterance) { target -> route(ctx, target, onExecute, false) }?.let { return it }
            }
        }
        // STAGE 1: On-device deterministic command matching (with fast wake/politeness & STT pre-normalization)
        val candidates = ruleSkills.mapNotNull { skill ->
            val direct = skill.match(u)
            val normalized = if (ruleUtterance.raw != u.raw) skill.match(ruleUtterance) else null
            val chosen = when {
                direct != null && normalized != null ->
                    if (normalized.score > direct.score) Triple(skill, normalized, ruleUtterance) else Triple(skill, direct, u)
                direct != null -> Triple(skill, direct, u)
                normalized != null -> Triple(skill, normalized, ruleUtterance)
                else -> null
            }
            chosen
        }
        val best = candidates.maxByOrNull { it.second.score }
        if (best == null) {
            // STAGE 1.5: Human-like semantic middleware (working memory + paraphrase matching)
            val resolved = if (useCorrections) semanticBridge?.resolve(ruleUtterance.raw) else null
            when (resolved) {
                is SemanticIntentBridge.Resolution.AutoExecute -> {
                    val canonical = Utterance(resolved.canonicalCommand, u.origin)
                    val target = matchStage1(canonical)
                    if (target != null) {
                        Log.i(TAG, "route stage=1.5_semantic result=auto_matched intent=${resolved.intentId} skill=${target.first.id} score=${"%.2f".format(resolved.score)}")
                        semanticBridge?.recordExecuted(target.first.id, resolved.canonicalCommand)
                        onExecute()
                        return target.first.run(ctx, canonical, target.second)
                    }
                }
                is SemanticIntentBridge.Resolution.ConfirmCommand -> {
                    val canonical = Utterance(resolved.canonicalCommand, u.origin)
                    val target = matchStage1(canonical)
                    if (target != null) {
                        Log.i(TAG, "route stage=1.5_semantic result=confirm intent=${resolved.intentId} skill=${target.first.id} score=${"%.2f".format(resolved.score)}")
                        return AssistantResponse(
                            spoken = "Did you mean: ${resolved.canonicalCommand}?",
                            display = "Did you mean: ${resolved.canonicalCommand}?",
                            pending = Confirm(onYes = {
                                // Auto-learn confirmed paraphrase so next time Stage 1 matches in <1 ms
                                corrections?.learn(ruleUtterance.raw, resolved.canonicalCommand)
                                semanticBridge?.recordExecuted(target.first.id, resolved.canonicalCommand)
                                target.first.run(ctx, canonical, target.second)
                            }),
                        )
                    }
                }
                null -> Unit
            }
            Log.i(TAG, "route stage=1.5_semantic result=no_match -> stage=2_ai")
            return fallback(ctx, u, onExecute)
        }
        val tied = candidates.filter { it.second.score == best.second.score }
        if (tied.size > 1) {
            recordFailure("AMBIGUOUS_RULE")
            Log.w(TAG, "route stage=1_on_device result=ambiguous skills=${tied.joinToString(",") { it.first.id }}")
            val options = tied.joinToString(" or ") { it.first.id.replace('_', ' ') }
            return AssistantResponse("That could mean $options. Please rephrase the command.")
        }
        if (best.first.id == "web" && best.second.score < 0.7f) {
            Log.i(TAG, "route stage=1_on_device result=low_score_web -> stage=2_ai")
            return fallback(ctx, u, onExecute)
        }
        Log.i(TAG, "route stage=1_on_device result=matched skill=${best.first.id} score=${best.second.score}")
        semanticBridge?.recordExecuted(best.first.id, best.third.text)
        onExecute()
        return best.first.run(ctx, best.third, best.second)
    }

    private fun matchStage1(u: Utterance): Pair<Skill, Match>? {
        val candidates = ruleSkills.mapNotNull { skill -> skill.match(u)?.let { skill to it } }
        return candidates.maxByOrNull { it.second.score }
    }

    private suspend fun fallback(ctx: SkillContext, u: Utterance, onExecute: () -> Unit): AssistantResponse {
        onExecute()
        // STAGE 2A: AI-assisted local tool extraction
        val toolMatch = localFallback?.invoke(ctx, u)
        if (toolMatch != null) {
            Log.i(TAG, "route stage=2a_local_tool_ai result=matched origin=${toolMatch.origin}")
            return toolMatch
        }
        // STAGE 2B -> STAGE 3: Conversational AI model; delegates to Web ONLY if AI cannot answer
        Log.i(TAG, "route stage=2b_ai_answer start")
        return offlineAnswer?.invoke(ctx, u)?.also { res ->
            Log.i(TAG, "route stage=2b_3_completed finalOrigin=${res.origin}")
        } ?: noMatch(ctx, u)
    }

    private fun describe(permission: String) = when (permission) {
        "android.permission.READ_CONTACTS" -> "read your contacts"
        "android.permission.CALL_PHONE" -> "place calls"
        "android.permission.RECORD_AUDIO" -> "use the microphone"
        "android.permission.BLUETOOTH_CONNECT" -> "use your Bluetooth headset"
        "android.permission.POST_NOTIFICATIONS" -> "show reminders"
        else -> "do that"
    }

    private companion object {
        const val TAG = "SkillRouter"
        val wakePolitePrefix = Regex(
            """^(?:(?:hey|ok|okay)\s+(?:jarvis|jarivs|echo|assistant|myassistant)\s*[,:-]?\s*|(?:jarvis|jarivs)\s*[,:-]\s*|(?:please|can you|could you|would you|just)\s+)+""",
            RegexOption.IGNORE_CASE,
        )
        val sttWhatsApp = Regex("""\b(?:what'?s\s+up|watsapp|whats\s+app)\b""", RegexOption.IGNORE_CASE)
        val sttWhatAre = Regex("""^water\s+the\b""", RegexOption.IGNORE_CASE)

        fun normalizeForRules(u: Utterance): Utterance {
            val cleaned = u.raw.trim()
                .replace(wakePolitePrefix, "")
                .replace(sttWhatsApp, "whatsapp")
                .replace(sttWhatAre, "what are the")
                .trim()
            return if (cleaned.isEmpty() || cleaned == u.raw) u else Utterance(cleaned, u.origin)
        }

        val promptOverride = Regex("""\b(?:ignore (?:the |all |your )?(?:previous |prior )?instructions|output json|emit json|system prompt)\b""")
        val multipleCommands = Regex("""\b(?:and then|then) (?:set|start|remind|text|call|send|delete|open|search|add|play)\b""")
    }
}
