package com.example.myassistant.skills

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Match
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.PermissionNeeded
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.YesNo
import com.example.myassistant.nlu.SmsParser
import com.example.myassistant.nlu.WhatsAppParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Opens text drafts and sends carrier SMS after explicit confirmation of the recipient and body.
 */
class SmsSkill(private val resolver: ContactResolver) : Skill {
    override val id = "sms"

    override fun match(utterance: Utterance): Match? {
        if (!SmsParser.isSmsPhrase(utterance.raw) || WhatsAppParser.parse(utterance.raw) != null) return null
        val cmd = SmsParser.parse(utterance.raw)
        return Match(1.0f, mapOf(
            "name" to cmd?.name.orEmpty(),
            "body" to cmd?.body.orEmpty(),
            "send" to (cmd?.send == true).toString(),
        ))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val name = match.slots.getValue("name")
        val body = match.slots.getValue("body").takeIf { it.isNotEmpty() }
        val send = match.slots["send"] == "true" && SmsParser.parse(utterance.raw)?.send == true
        if (name.isEmpty()) {
            return AssistantResponse("Who should I text?", pending = NamePrompt(ctx, body, send))
        }
        return resolveRecipient(ctx, name, body, send)
    }

    private suspend fun resolveRecipient(ctx: SkillContext, name: String, body: String?, send: Boolean): AssistantResponse {
        val ranked = try {
            withContext(Dispatchers.IO) { resolver.resolve(name) }
        } catch (needed: PermissionNeeded) {
            return AssistantResponse(
                spoken = "Allow Contacts to choose who to text.",
                needsPermission = needed.permission,
                afterPermissionGranted = { resolveRecipient(ctx, name, body, send) },
            )
        }
        if (ranked.isEmpty()) return AssistantResponse("I couldn't find a contact named $name.")
        val top = ranked.first()
        val choices = if (top.score == 1f) ranked.takeWhile { it.score == top.score } else ranked
        if (choices.size > 1) {
            val options = choices.mapIndexed { index, entry ->
                val ending = ContactMatcher.preferredNumber(entry.contact)?.number.orEmpty().filter(Char::isDigit).takeLast(4)
                "${index + 1}, ${entry.contact.name}" + if (ending.isEmpty()) "" else " ending in $ending"
            }.joinToString(" or ")
            return AssistantResponse("Which contact? $options.", pending = ChoicePrompt(ctx, choices, body, send))
        }
        return prepare(ctx, top.contact, body, send)
    }

    private fun prepare(ctx: SkillContext, contact: Contact, body: String?, send: Boolean): AssistantResponse {
        val number = ContactMatcher.preferredNumber(contact)
            ?: return AssistantResponse("${contact.name} has no phone number.")
        return if (body != null) {
            if (send) confirmSend(ctx, contact.name, number.number, body)
            else openDraft(ctx, contact.name, number.number, body)
        } else {
            AssistantResponse("What should I say?", pending = DictationPrompt(ctx, contact.name, number.number, send))
        }
    }

    private fun confirmSend(ctx: SkillContext, name: String, number: String, body: String): AssistantResponse {
        if (body.isBlank() || body.length > 1_000) return AssistantResponse("Try a text between 1 and 1,000 characters.")
        val ending = number.filter(Char::isDigit).takeLast(4)
        return AssistantResponse(
            spoken = "Send this SMS to $name, number ending in $ending? It says: $body",
            display = "Send SMS to $name (ending in $ending)?\n$body",
            pending = Confirm(onYes = {
                if (hasSendPermission(ctx)) sendSms(ctx, number, body)
                else AssistantResponse(
                    spoken = "Allow SMS permission to send this text.",
                    needsPermission = Manifest.permission.SEND_SMS,
                    afterPermissionGranted = { sendSms(ctx, number, body) },
                )
            }),
        )
    }

    private fun hasSendPermission(ctx: SkillContext): Boolean =
        ContextCompat.checkSelfPermission(ctx.appContext, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun sendSms(ctx: SkillContext, number: String, body: String): AssistantResponse {
        if (!hasSendPermission(ctx)) return AssistantResponse("SMS permission is needed. The text was cancelled.")
        return try {
            val subscriptionId = SubscriptionManager.getDefaultSmsSubscriptionId()
            if (!SubscriptionManager.isValidSubscriptionId(subscriptionId)) {
                return AssistantResponse("Choose a default SMS SIM in Android settings, then try again.")
            }
            val manager = ctx.appContext.getSystemService(SmsManager::class.java)?.createForSubscriptionId(subscriptionId)
                ?: return AssistantResponse("Carrier SMS is unavailable on this device.")
            val parts = manager.divideMessage(body)
            if (parts.size == 1) manager.sendTextMessage(number, null, body, null, null)
            else manager.sendMultipartTextMessage(number, null, parts, null, null)
            AssistantResponse("I handed the SMS to Android. You can check its status in Messages.")
        } catch (_: SecurityException) {
            AssistantResponse("Android blocked SMS sending. Check MyAssistant's SMS permission.")
        } catch (_: RuntimeException) {
            AssistantResponse("I couldn't submit the SMS. Check the SIM and mobile service.")
        }
    }

    private fun openDraft(ctx: SkillContext, name: String, number: String, body: String): AssistantResponse {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(number)}"))
            .putExtra("sms_body", body)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.appContext.startActivity(intent)
            AssistantResponse("Opening a draft to $name. Tap Send in Messages when you're ready.")
        } catch (_: ActivityNotFoundException) {
            AssistantResponse(Spoken.failed("open your messaging app"))
        } catch (_: SecurityException) {
            AssistantResponse(Spoken.failed("open your messaging app"))
        }
    }

    private inner class NamePrompt(val ctx: SkillContext, val body: String?, val send: Boolean) : PendingAction {
        override suspend fun onReply(reply: Utterance): AssistantResponse =
            if (YesNo.isNo(reply.text)) AssistantResponse(Spoken.CANCELLED)
            else resolveRecipient(ctx, reply.raw.trim(), body, send)
    }

    private inner class ChoicePrompt(
        val ctx: SkillContext,
        val ranked: List<ScoredContact>,
        val body: String?,
        val send: Boolean,
    ) : PendingAction {
        override suspend fun onReply(reply: Utterance): AssistantResponse {
            val pick = ContactMatcher.chooseCallContact(reply.text, ranked)
                ?: return AssistantResponse("I didn't catch which contact. Cancelling.")
            return prepare(ctx, pick.contact, body, send)
        }
    }

    private inner class DictationPrompt(
        val ctx: SkillContext,
        val name: String,
        val number: String,
        val send: Boolean,
    ) : PendingAction {
        override suspend fun onReply(reply: Utterance): AssistantResponse = when (reply.text) {
            "cancel", "stop", "never mind" -> AssistantResponse(Spoken.CANCELLED)
            else -> {
                val body = reply.raw.trim()
                if (send) confirmSend(ctx, name, number, body)
                else AssistantResponse(
                    spoken = "Open this draft to $name? It says: $body",
                    pending = Confirm(onYes = { openDraft(ctx, name, number, body) }),
                )
            }
        }
    }
}
