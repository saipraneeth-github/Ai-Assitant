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
    private val share: (SkillContext, String) -> Boolean = { ctx, body ->
        listOf("com.whatsapp", "com.whatsapp.w4b").any { pkg ->
            val intent = Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(pkg)
                .putExtra(Intent.EXTRA_TEXT, body).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                ctx.appContext.startActivity(intent)
                true
            } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }
        }
    },
    private val openHome: (SkillContext) -> Boolean = { ctx ->
        val context = ctx.appContext
        whatsappPackages.any { pkg ->
            val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            intent != null && try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: ActivityNotFoundException) {
                false
            } catch (_: SecurityException) {
                false
            }
        }
    },
) : Skill {
    override val id = "whatsapp"

    override fun match(utterance: Utterance): Match? = WhatsAppParser.parse(utterance.raw)?.let {
        Match(1f, mapOf("recipient" to it.recipient, "draft" to it.draft.toString(), "body" to it.body, "group" to it.group.toString()))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val name = match.slots.getValue("recipient")
        val draft = match.slots.getValue("draft").toBoolean()
        val body = match.slots.getValue("body")
        if (match.slots["group"] == "true") return groupDraft(ctx, name, body)
        if (name.isBlank()) return AssistantResponse("Who should I open WhatsApp for?", pending = object : PendingAction {
            override suspend fun onReply(reply: Utterance) = if (YesNo.isNo(reply.text)) {
                AssistantResponse(Spoken.CANCELLED)
            } else choose(ctx, reply.raw.trim(), draft, body)
        })
        return choose(ctx, name, draft, body)
    }

    private fun groupDraft(ctx: SkillContext, name: String, body: String): AssistantResponse {
        if (body.isBlank()) return AssistantResponse("What should the WhatsApp message for $name say?", pending = object : PendingAction {
            override suspend fun onReply(reply: Utterance) = if (reply.text in setOf("cancel", "stop", "never mind"))
                AssistantResponse(Spoken.CANCELLED) else groupDraft(ctx, name, reply.raw.trim())
        })
        if (body.length > 2000) return AssistantResponse("Keep the WhatsApp draft under 2,001 characters.")
        return AssistantResponse("Prepare this draft for $name? $body. You select the chat in WhatsApp.",
            pending = Confirm(onYes = {
                if (share(ctx, body)) AssistantResponse("Select $name in WhatsApp, review the draft, then tap Send.")
                else AssistantResponse("I couldn't open the WhatsApp recipient picker. Check that WhatsApp is installed.")
            }))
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
        val best = contacts.firstOrNull() ?: return if (draft && body.isNotBlank()) groupDraft(ctx, name, body)
        else AssistantResponse(
            "I couldn't find $name in your phone contacts. Open WhatsApp so you can search there?",
            pending = Confirm(onYes = {
                if (openHome(ctx)) AssistantResponse("Search for $name in WhatsApp.")
                else AssistantResponse("I couldn't open WhatsApp. Check that it's installed.")
            }),
        )
        val tied = contacts.takeWhile { it.score == best.score }
        if (tied.size == 1 && (best.score == 1f || contacts.size == 1)) return prepare(ctx, best.contact, draft, body)
        val names = contacts.mapIndexed { index, entry -> "${index + 1}, ${entry.contact.name}" }.joinToString(" or ")
        return AssistantResponse("Which WhatsApp contact did you mean, $names?", pending = object : PendingAction {
            override suspend fun onReply(reply: Utterance): AssistantResponse {
                if (YesNo.isNo(reply.text)) return AssistantResponse(Spoken.CANCELLED)
                val pick = pickContact(contacts, reply.raw)
                    ?: return AssistantResponse("I couldn't identify the contact. Try their full name or say first or second.", pending = this)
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
                            ?: return AssistantResponse("I didn't catch which number. Try again or say the last four digits.", pending = this)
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
        ordinalIndex(normalizedReply.removePrefix("option "))?.let { idx -> return numbers.getOrNull(idx) }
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
                ?: localNumberToE164(raw, simCountry)
        }

        fun openWhatsApp(context: Context, number: String, body: String): Boolean {
            val digits = number.removePrefix("+")
            val text = if (body.isNotEmpty()) "&text=${Uri.encode(body)}" else ""
            // FuntouchOS / Android 12–16: the custom scheme is most reliable, then the api host, then wa.me.
            val uris = listOf(
                Uri.parse("whatsapp://send?phone=$digits$text"),
                Uri.parse("https://api.whatsapp.com/send?phone=$digits$text"),
                Uri.Builder().scheme("https").authority("wa.me").appendPath(digits)
                    .apply { if (body.isNotEmpty()) appendQueryParameter("text", body) }.build(),
            )
            for (uri in uris) {
                for (packageName in whatsappPackages) {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(packageName)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        return true
                    } catch (_: ActivityNotFoundException) {
                        // Try the next edition or launch URL.
                    } catch (_: SecurityException) {
                        // The installed app may not allow this intent.
                    }
                }
            }
            return false
        }
    }
}

/**
 * Best-effort local-number → E.164 fallback for when [PhoneNumberUtils.formatNumberToE164] returns
 * null (common on FuntouchOS for a bare 10-digit Indian number). Handles a leading `+`, the `00`
 * international prefix, a single trunk `0`, and spaces/dashes/parentheses, then prepends the SIM /
 * network / locale country calling code (e.g. `+91` for `IN`). Returns null when the country is
 * unknown or the digits are implausible, so the caller can ask for a full international number.
 */
internal fun localNumberToE164(raw: String, countryIso: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.startsWith("+")) {
        val digits = trimmed.filter(Char::isDigit)
        return if (digits.length in 8..15) "+$digits" else null
    }
    val digits = trimmed.filter(Char::isDigit)
    if (digits.isEmpty()) return null
    if (digits.startsWith("00")) {
        val international = digits.drop(2)
        return if (international.length in 8..15) "+$international" else null
    }
    val callingCode = COUNTRY_CALLING_CODES[countryIso.uppercase(Locale.ROOT)] ?: return null
    val national = digits.removePrefix("0")
    if (national.length !in 6..12) return null
    val full = callingCode + national
    return if (full.length in 8..15) "+$full" else null
}

/** Calling codes for the countries most likely to appear in a personal contact list. */
private val COUNTRY_CALLING_CODES: Map<String, String> = mapOf(
    "IN" to "91", "US" to "1", "CA" to "1", "GB" to "44", "AU" to "61", "DE" to "49",
    "FR" to "33", "IT" to "39", "ES" to "34", "NL" to "31", "BE" to "32", "CH" to "41",
    "AE" to "971", "SA" to "966", "QA" to "974", "KW" to "965", "OM" to "968", "BH" to "973",
    "SG" to "65", "MY" to "60", "PK" to "92", "BD" to "880", "LK" to "94", "NP" to "977",
    "ZA" to "27", "NG" to "234", "KE" to "254", "BR" to "55", "MX" to "52", "AR" to "54",
    "JP" to "81", "KR" to "82", "CN" to "86", "RU" to "7", "ID" to "62", "PH" to "63",
    "TH" to "66", "VN" to "84", "NZ" to "64", "IE" to "353", "SE" to "46", "NO" to "47",
)
