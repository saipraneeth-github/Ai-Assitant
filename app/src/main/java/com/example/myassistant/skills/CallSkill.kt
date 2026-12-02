package com.example.myassistant.skills

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.ContextCompat
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Match
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.CallParser

/**
 * Places a call by voice (T-031): resolve the contact, confirm, then ACTION_CALL.
 * If several contacts match, ask which one. Request CALL_PHONE after voice approval if needed.
 * No number is ever logged.
 */
class CallSkill(private val resolver: ContactResolver) : Skill {
    override val id = "call"

    override fun match(utterance: Utterance): Match? {
        if (!CallParser.isCallPhrase(utterance.text)) return null
        return Match(1.0f, mapOf("name" to (CallParser.parse(utterance.text) ?: "")))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val name = match.slots.getValue("name")
        if (name.isEmpty()) {
            return AssistantResponse("Who should I call?", pending = NamePrompt(ctx))
        }
        return resolveAndConfirm(ctx, name)
    }

    private suspend fun resolveAndConfirm(ctx: SkillContext, name: String): AssistantResponse {
        val ranked = resolver.resolve(name)   // throws PermissionNeeded if READ_CONTACTS missing
        if (ranked.isEmpty()) return AssistantResponse("I couldn't find a contact named $name.")
        val top = ranked.first()
        val choices = if (top.score == 1f) ranked.takeWhile { it.score == 1f } else ranked
        if (choices.size > 1) {
            val options = choices.mapIndexed { index, candidate ->
                val name = candidate.contact.name
                val duplicate = choices.count { ContactMatcher.normalize(it.contact.name) == ContactMatcher.normalize(name) } > 1
                val ending = ContactMatcher.preferredNumber(candidate.contact)?.number.orEmpty().filter(Char::isDigit).takeLast(4)
                val label = if (duplicate && ending.isNotEmpty()) "$name ending in $ending" else name
                "${index + 1}, $label"
            }.joinToString(". ")
            return AssistantResponse("Which contact? $options. Say the name or option number.", pending = ChoicePrompt(ctx, choices))
        }
        return confirmCall(ctx, top.contact)
    }

    internal fun confirmCall(ctx: SkillContext, contact: Contact, includeEnding: Boolean = false): AssistantResponse {
        val number = ContactMatcher.preferredNumber(contact)
            ?: return AssistantResponse("${contact.name} has no phone number.")
        val ending = if (includeEnding) " ending in ${number.number.filter(Char::isDigit).takeLast(4)}" else ""
        return AssistantResponse(
            spoken = "Call ${contact.name} on ${number.type}$ending?",
            pending = Confirm(onYes = {
                if (hasCallPermission(ctx)) {
                    placeCall(ctx, contact.name, number.number)
                } else {
                    AssistantResponse(
                        spoken = "Allow Phone permission to place the call.",
                        needsPermission = Manifest.permission.CALL_PHONE,
                        afterPermissionGranted = { placeCall(ctx, contact.name, number.number) },
                    )
                }
            }),
        )
    }

    private fun hasCallPermission(ctx: SkillContext) =
        ContextCompat.checkSelfPermission(ctx.appContext, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED

    private fun placeCall(ctx: SkillContext, name: String, number: String): AssistantResponse {
        if (!hasCallPermission(ctx)) {
            return AssistantResponse("Phone permission is required. The call was cancelled.")
        }
        val intent = Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.appContext.startActivity(intent)
            AssistantResponse("Calling $name.")
        } catch (e: ActivityNotFoundException) {
            AssistantResponse(Spoken.failed("place the call"))
        } catch (e: SecurityException) {
            AssistantResponse("Android blocked the call. Check MyAssistant's Phone permission.")
        }
    }

    private inner class NamePrompt(val ctx: SkillContext) : PendingAction {
        override suspend fun onReply(reply: Utterance): AssistantResponse =
            resolveAndConfirm(ctx, reply.text)
    }

    private inner class ChoicePrompt(val ctx: SkillContext, val ranked: List<ScoredContact>) : PendingAction {
        override suspend fun onReply(reply: Utterance): AssistantResponse {
            val pick = ContactMatcher.chooseCallContact(reply.text, ranked)
                ?: return AssistantResponse("I didn't catch which contact. Cancelling.")
            return confirmCall(ctx, pick.contact, includeEnding = true)
        }
    }
}
