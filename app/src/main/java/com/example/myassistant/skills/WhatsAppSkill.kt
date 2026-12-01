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
    private val internationalNumber: (SkillContext, String) -> String? = ::formatWhatsAppE164,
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
        val names = contacts.mapIndexed { index, entry -> "${index + 1}, ${entry.contact.name}" }.joinToString(" or ")
        return AssistantResponse("Which WhatsApp contact did you mean, $names?", pending = object : PendingAction {
            override suspend fun onReply(reply: Utterance): AssistantResponse {
                if (YesNo.isNo(reply.text)) return AssistantResponse(Spoken.CANCELLED)
                val pick = pickContact(contacts, reply.raw)
                    ?: return AssistantResponse("I couldn't identify the contact. Try their full name or say first or second.")
                return prepare(ctx, pick.contact, draft, body)
            }
        })
    }

    private fun prepare(ctx: SkillContext, contact: Contact, draft: Boolean, body: String): AssistantResponse {
        val preferred = contact.numbers.sortedBy { it.type != "mobile" }
            .distinctBy { internationalNumber(ctx, it.number) ?: it.number }
        if (preferred.isEmpty()) return AssistantResponse("${contact.name} has no phone number.")
        if (preferred.size > 1) {
            if (preferred.size > 3) return AssistantResponse("${contact.name} has more than three numbers. Give me the full international number.")
            val options = preferred
            val prompt = options.mapIndexed { idx, num ->
                val last4 = num.number.filter(Char::isDigit).takeLast(4)
                "${idx + 1}: ${num.type} ending in $last4"
            }.joinToString(", or ")
            return AssistantResponse(
                spoken = "${contact.name} has multiple numbers: $prompt. Which one should I use?",
                pending = object : PendingAction {
                    override suspend fun onReply(reply: Utterance): AssistantResponse {
                        if (YesNo.isNo(reply.text)) return AssistantResponse(Spoken.CANCELLED)
                        val picked = pickNumber(options, reply.text)
                            ?: return AssistantResponse("I didn't catch which number. Try again or say the last four digits.")
                        val ending = picked.number.filter(Char::isDigit).takeLast(4)
                        return prepare(ctx, "${contact.name}, number ending in $ending", picked.number, draft, body)
                    }
                },
            )
        }
        return prepare(ctx, contact.name, preferred.single().number, draft, body)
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

    private fun pickContact(contacts: List<ScoredContact>, rawReply: String): ScoredContact? {
        val cleaned = ContactMatcher.normalize(rawReply)
        if (cleaned.isEmpty()) return null
        ordinalIndex(cleaned)?.let { idx -> return contacts.getOrNull(idx) }
        return contacts.singleOrNull { ContactMatcher.normalize(it.contact.name) == cleaned }
    }

    private fun pickNumber(numbers: List<ContactNumber>, normalizedReply: String): ContactNumber? {
        ordinalIndex(normalizedReply)?.let { idx -> return numbers.getOrNull(idx) }
        val digits = numberEnding.matchEntire(normalizedReply)?.groupValues?.get(1) ?: return null
        return numbers.singleOrNull { it.number.filter(Char::isDigit).endsWith(digits) }
    }

    private fun ordinalIndex(text: String): Int? = when {
        text in setOf("1", "one", "first", "the first", "first one") -> 0
        text in setOf("2", "two", "second", "the second", "second one") -> 1
        text in setOf("3", "three", "third", "the third", "third one") -> 2
        else -> null
    }

    private companion object {
        val phoneInput = Regex("""\+?[\d ()-]{7,24}""")
        val numberEnding = Regex("""(?:ending in )?([0-9]{4})""")

        fun formatWhatsAppE164(ctx: SkillContext, raw: String): String? {
            val context = ctx.appContext
            val telephony = context.getSystemService(TelephonyManager::class.java)
            val simCountry = runCatching { telephony?.simCountryIso }.getOrNull().orEmpty()
                .ifBlank { runCatching { telephony?.networkCountryIso }.getOrNull().orEmpty() }
                .ifBlank { Locale.getDefault().country }
                .uppercase(Locale.ROOT)
            return PhoneNumberUtils.formatNumberToE164(raw, simCountry)
        }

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
