package com.example.myassistant.skills

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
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
import com.example.myassistant.nlu.WhatsAppParser
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class WhatsAppSkill(
    private val resolve: (String) -> List<ScoredContact>,
    private val internationalNumber: (SkillContext, String) -> String? = { ctx, number ->
        val context = ctx.appContext
        val telephony = context.getSystemService(TelephonyManager::class.java)
        val simCountry = runCatching { telephony?.simCountryIso }.getOrNull().orEmpty()
            .ifBlank { Locale.getDefault().country }
        PhoneNumberUtils.formatNumberToE164(number, simCountry.uppercase(Locale.ROOT))
    },
    private val open: (SkillContext, String, String) -> Boolean = { ctx, number, body ->
        openWhatsApp(ctx.appContext, number, body)
    },
) : Skill {
    override val id = "whatsapp"

    override fun match(utterance: Utterance): Match? = WhatsAppParser.parse(utterance.raw)?.let {
        Match(1f, mapOf("recipient" to it.recipient, "draft" to it.draft.toString(), "body" to it.body))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val name = match.slots.getValue("recipient")
        val draft = match.slots.getValue("draft").toBoolean()
        val body = match.slots.getValue("body")
        if (name.isBlank()) return AssistantResponse("Who should I open WhatsApp for?", pending = object : PendingAction {
            override suspend fun onReply(reply: Utterance) = if (YesNo.isNo(reply.text)) {
                AssistantResponse(Spoken.CANCELLED)
            } else choose(ctx, reply.raw.trim(), draft, body)
        })
        return choose(ctx, name, draft, body)
    }

    private suspend fun choose(ctx: SkillContext, name: String, draft: Boolean, body: String): AssistantResponse {
        if (phoneInput.matches(name)) return prepare(ctx, "that number", name, draft, body)
        val contacts = try {
            withContext(Dispatchers.IO) { resolve(name) }
        } catch (needed: PermissionNeeded) {
            return AssistantResponse(
                Spoken.needPermission("read your contacts"),
                needsPermission = needed.permission,
                afterPermissionGranted = { choose(ctx, name, draft, body) },
            )
        }
        val best = contacts.firstOrNull() ?: return AssistantResponse("I couldn't find $name in your phone contacts. Try their full name or international number.")
        val tied = contacts.takeWhile { it.score == best.score }
        if (tied.size == 1 && (best.score == 1f || contacts.size == 1)) return prepare(ctx, best.contact, draft, body)
        val names = contacts.joinToString(" or ") { it.contact.name }
        return AssistantResponse("Which WhatsApp contact did you mean, $names?", pending = object : PendingAction {
            override suspend fun onReply(reply: Utterance): AssistantResponse {
                if (YesNo.isNo(reply.text)) return AssistantResponse(Spoken.CANCELLED)
                val pick = contacts.singleOrNull { it.contact.name.equals(reply.raw.trim().trimEnd('.'), ignoreCase = true) }
                    ?: return AssistantResponse("I couldn't identify the contact. Try their full name or international number.")
                return prepare(ctx, pick.contact, draft, body)
            }
        })
    }

    private fun prepare(ctx: SkillContext, contact: Contact, draft: Boolean, body: String): AssistantResponse {
        val preferred = contact.numbers.filter { it.type == "mobile" }.ifEmpty { contact.numbers }
            .distinctBy { internationalNumber(ctx, it.number) ?: it.number }
        if (preferred.size > 1) return AssistantResponse("${contact.name} has more than one possible WhatsApp number. Try again using the international number.")
        val number = preferred.singleOrNull() ?: return AssistantResponse("${contact.name} has no phone number.")
        return prepare(ctx, contact.name, number.number, draft, body)
    }

    private fun prepare(ctx: SkillContext, name: String, rawNumber: String, draft: Boolean, body: String): AssistantResponse {
        val number = internationalNumber(ctx, rawNumber)
            ?: return AssistantResponse("I couldn't format that number for WhatsApp. Try a number starting with plus and the country code.")
        if (!draft) return launch(ctx, name, number, "")
        if (body.isNotBlank()) return review(ctx, name, number, body)
        return AssistantResponse("What should the WhatsApp message to $name say?", pending = object : PendingAction {
            override suspend fun onReply(reply: Utterance): AssistantResponse = when (reply.text) {
                "cancel", "stop", "never mind" -> AssistantResponse(Spoken.CANCELLED)
                else -> review(ctx, name, number, reply.raw.trim())
            }
        })
    }

    private fun review(ctx: SkillContext, name: String, number: String, body: String): AssistantResponse {
        if (body.isBlank() || body.length > 2000) return AssistantResponse("Try a WhatsApp message between 1 and 2,000 characters.")
        return AssistantResponse(
            spoken = "Prepare this WhatsApp message to $name? It says: $body. You'll tap Send in WhatsApp.",
            display = "WhatsApp draft to $name\n$body\nReview it and tap Send in WhatsApp.",
            pending = Confirm(onYes = { launch(ctx, name, number, body) }),
        )
    }

    private fun launch(ctx: SkillContext, name: String, number: String, body: String): AssistantResponse = when {
        !open(ctx, number, body) -> AssistantResponse("I couldn't open the chat. Check that WhatsApp is installed and the number is registered.")
        body.isEmpty() -> AssistantResponse("Opening the WhatsApp chat with $name.")
        else -> AssistantResponse("Opening the WhatsApp draft. Tap Send in WhatsApp when you're ready.")
    }

    private companion object {
        val phoneInput = Regex("""\+?[\d ()-]{7,24}""")

        fun openWhatsApp(context: Context, number: String, body: String): Boolean {
            val uri = Uri.Builder().scheme("https").authority("wa.me").appendPath(number.removePrefix("+"))
                .apply { if (body.isNotEmpty()) appendQueryParameter("text", body) }.build()
            for (packageName in whatsappPackages) {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(packageName)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    return true
                } catch (_: ActivityNotFoundException) {
                    // Try the other edition.
                } catch (_: SecurityException) {
                    // The installed app may not allow this intent.
                }
            }
            return false
        }
    }
}
