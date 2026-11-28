package com.example.myassistant.skills

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.SmsParser

/**
 * Drafts a text message by voice (T-032). v1 never sends silently: the final step opens an
 * ACTION_SENDTO smsto: draft in the messaging app for the user to review and send.
 * Supports "text NAME saying MSG" and a multi-turn dictation flow with read-back.
 */
class SmsSkill(private val resolver: ContactResolver) : Skill {
    override val id = "sms"

    override fun match(utterance: Utterance): Match? {
        if (!SmsParser.isSmsPhrase(utterance.text)) return null
        val cmd = SmsParser.parse(utterance.text)
        return Match(1.0f, mapOf("name" to (cmd?.name ?: ""), "body" to (cmd?.body ?: "")))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val name = match.slots.getValue("name")
        val body = match.slots.getValue("body").takeIf { it.isNotEmpty() }
        if (name.isEmpty()) {
            return AssistantResponse("Who should I text?", pending = NamePrompt(ctx, body))
        }
        return resolveAndDraft(ctx, name, body)
    }

    private suspend fun resolveAndDraft(ctx: SkillContext, name: String, body: String?): AssistantResponse {
        val ranked = resolver.resolve(name)   // throws PermissionNeeded if READ_CONTACTS missing
        if (ranked.isEmpty()) return AssistantResponse("I couldn't find a contact named $name.")
        val top = ranked.first()
        if (top.score < 1.0f && ranked.size > 1) {
            val options = ranked.joinToString(" or ") { it.contact.name }
            return AssistantResponse("Did you mean $options?", pending = ChoicePrompt(ctx, ranked, body))
        }
        return draftFor(ctx, top.contact, body)
    }

    private fun draftFor(ctx: SkillContext, contact: Contact, body: String?): AssistantResponse {
        val number = ContactMatcher.preferredNumber(contact)
            ?: return AssistantResponse("${contact.name} has no phone number.")
        return if (body != null) {
            openDraft(ctx, contact.name, number.number, body)
        } else {
            AssistantResponse("What should I say?", pending = DictationPrompt(ctx, contact.name, number.number))
        }
    }

    private fun openDraft(ctx: SkillContext, name: String, number: String, body: String): AssistantResponse {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(number)}"))
            .putExtra("sms_body", body)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.appContext.startActivity(intent)
            AssistantResponse("Opening a message to $name.")
        } catch (e: ActivityNotFoundException) {
            AssistantResponse(Spoken.failed("open your messaging app"))
        }
    }

    private inner class NamePrompt(val ctx: SkillContext, val body: String?) : PendingAction {
        override suspend fun onReply(reply: Utterance): AssistantResponse =
            resolveAndDraft(ctx, reply.text, body)
    }

    private inner class ChoicePrompt(val ctx: SkillContext, val ranked: List<ScoredContact>, val body: String?) : PendingAction {
        override suspend fun onReply(reply: Utterance): AssistantResponse {
            val query = ContactMatcher.normalize(reply.text)
            val pick = ranked.firstOrNull { ContactMatcher.normalize(it.contact.name).contains(query) }
                ?: return AssistantResponse("I didn't catch which contact. Cancelling.")
            return draftFor(ctx, pick.contact, body)
        }
    }

    private inner class DictationPrompt(val ctx: SkillContext, val name: String, val number: String) : PendingAction {
        override suspend fun onReply(reply: Utterance): AssistantResponse {
            val body = reply.text
            return AssistantResponse(
                spoken = "You said: $body. Send it or edit?",
                pending = SendOrEdit(ctx, name, number, body),
            )
        }
    }

    private inner class SendOrEdit(val ctx: SkillContext, val name: String, val number: String, val body: String) : PendingAction {
        override suspend fun onReply(reply: Utterance): AssistantResponse = when {
            reply.text.contains("send") -> openDraft(ctx, name, number, body)
            reply.text.contains("edit") ->
                AssistantResponse("What should I say?", pending = DictationPrompt(ctx, name, number))
            else -> AssistantResponse(Spoken.CANCELLED)
        }
    }
}
