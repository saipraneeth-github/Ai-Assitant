package com.example.myassistant.skills

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.ContactsContract.CommonDataKinds.Phone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.core.content.ContextCompat
import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.Match
import com.example.myassistant.core.PermissionNeeded
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance

/**
 * Answers live device-capability, permission-status, and contact search/lookup questions directly
 * from Android's runtime APIs—and automatically retries after permission grant instead of dropping
 * or auto-cancelling the user's request.
 */
class CapabilitySkill internal constructor(
    private val resolveContact: suspend (String) -> List<ScoredContact>,
    private val canReadContacts: (SkillContext) -> Boolean,
    private val calendarReadGranted: (SkillContext) -> Boolean = {
        ContextCompat.checkSelfPermission(it.appContext, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED
    },
) : Skill {
    constructor(contactResolver: ContactResolver) : this(
        resolveContact = { name -> withContext(Dispatchers.IO) { contactResolver.resolve(name) } },
        canReadContacts = {
            ContextCompat.checkSelfPermission(it.appContext, Manifest.permission.READ_CONTACTS) ==
                PackageManager.PERMISSION_GRANTED
        },
    )
    override val id = "capability"

    override fun match(utterance: Utterance): Match? {
        if (utterance.origin != InputOrigin.DIRECT_USER) return null
        val t = politePrefix.replaceFirst(utterance.text, "").removeSuffix(" please").trim()
        return when {
            calendarAccessQuery.matches(t) -> Match(1.0f, mapOf("kind" to "calendar_access"))
            contactsAccessQuery.matches(t) -> Match(1.0f, mapOf("kind" to "contacts_access"))
            permissionsQuery.containsMatchIn(t) -> Match(1.0f, mapOf("kind" to "permissions"))
            bluetoothQuery.containsMatchIn(t) -> Match(0.95f, mapOf("kind" to "bluetooth"))
            listContactsQuery.matches(t) -> Match(0.98f, mapOf("kind" to "list_contacts"))
            else -> extractContactLookup(t)
        }
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        if (utterance.origin != InputOrigin.DIRECT_USER) {
            return AssistantResponse("I can only look up contacts from your own requests.", origin = AnswerOrigin.LOCAL)
        }
        val kind = match.slots.getValue("kind")
        if (kind == "calendar_access") {
            // Report permission only. Do not open a calendar, request a grant or assume any account is synced.
            return if (calendarReadGranted(ctx)) {
                AssistantResponse("Android has granted calendar read access. You can ask what's on your calendar today.")
            } else {
                AssistantResponse("I don't have calendar read permission. Ask what's on your calendar today to request access.")
            }
        }
        if (kind == "find_contact") return lookupContact(ctx, match.slots.getValue("name"))
        if (kind == "contact_needs_name") {
            return AssistantResponse("Which contact should I look up? Say find contact followed by their name.", origin = AnswerOrigin.LOCAL)
        }
        val context = ctx.appContext
        return when (kind) {
            "contacts_access" -> {
                if (hasPermission(context, Manifest.permission.READ_CONTACTS)) {
                    val count = countContacts(context)
                    AssistantResponse(
                        "Yes, I have contacts permission and can see $count saved contacts. Ask me to find, call, or message anyone by name.",
                        origin = AnswerOrigin.LOCAL,
                    )
                } else {
                    AssistantResponse(
                        spoken = "I don't have contacts permission yet. Allow Contacts access so I can search your contacts.",
                        needsPermission = Manifest.permission.READ_CONTACTS,
                        afterPermissionGranted = {
                            val count = countContacts(context)
                            AssistantResponse("Contacts permission granted! I can see $count contacts now.", origin = AnswerOrigin.LOCAL)
                        },
                        origin = AnswerOrigin.LOCAL,
                    )
                }
            }
            "list_contacts" -> {
                if (!hasPermission(context, Manifest.permission.READ_CONTACTS)) {
                    return AssistantResponse(
                        spoken = "Allow Contacts permission so I can check your contacts.",
                        needsPermission = Manifest.permission.READ_CONTACTS,
                        afterPermissionGranted = { listContactsSummary(context) },
                        origin = AnswerOrigin.LOCAL,
                    )
                }
                listContactsSummary(context)
            }
            "permissions" -> {
                val checks = buildList {
                    add("Microphone" to hasPermission(context, Manifest.permission.RECORD_AUDIO))
                    add("Contacts" to hasPermission(context, Manifest.permission.READ_CONTACTS))
                    add("Calendar (read)" to calendarReadGranted(ctx))
                    add("Phone" to hasPermission(context, Manifest.permission.CALL_PHONE))
                    if (Build.VERSION.SDK_INT >= 33) {
                        add("Notifications" to hasPermission(context, Manifest.permission.POST_NOTIFICATIONS))
                    }
                    add("Bluetooth" to hasPermission(context, Manifest.permission.BLUETOOTH_CONNECT))
                }
                val granted = checks.filter { it.second }.map { it.first }
                val missing = checks.filterNot { it.second }.map { it.first }
                val summary = buildString {
                    if (granted.isNotEmpty()) append("Granted: ${granted.joinToString(", ")}. ")
                    if (missing.isNotEmpty()) append("Not granted: ${missing.joinToString(", ")}. You can enable them in Settings.")
                    else append("All assistant permissions are granted.")
                }.trim()
                AssistantResponse(summary, origin = AnswerOrigin.LOCAL)
            }
            "bluetooth" -> {
                val granted = hasPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
                val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
                val enabled = adapter?.isEnabled == true
                val msg = when {
                    !granted -> "Bluetooth permission isn't granted yet. Allow it to route audio and headset triggers."
                    enabled -> "Bluetooth is on and ready. Press your headset play/pause or hook button to trigger me."
                    else -> "Bluetooth is currently off. Turn on Bluetooth in Android settings to connect your headset."
                }
                AssistantResponse(
                    spoken = msg,
                    needsPermission = if (!granted) Manifest.permission.BLUETOOTH_CONNECT else null,
                    origin = AnswerOrigin.LOCAL,
                )
            }
            else -> AssistantResponse("I couldn't check that capability.", origin = AnswerOrigin.LOCAL)
        }
    }

    private suspend fun lookupContact(ctx: SkillContext, name: String, canRequestPermission: Boolean = true): AssistantResponse {
        fun needsContactsPermission() = AssistantResponse(
            spoken = if (canRequestPermission) "Allow Contacts permission so I can look that up."
                else "I couldn't read your contacts. You can enable Contacts access in Settings.",
            needsPermission = Manifest.permission.READ_CONTACTS.takeIf { canRequestPermission },
            afterPermissionGranted = if (canRequestPermission) {
                { lookupContact(ctx, name, canRequestPermission = false) }
            } else null,
            origin = AnswerOrigin.LOCAL,
        )
        if (!canReadContacts(ctx)) return needsContactsPermission()
        val matches = try {
            scopeShortLookup(name, resolveContact(name))
        } catch (_: PermissionNeeded) {
            return needsContactsPermission()
        } catch (_: SecurityException) {
            return needsContactsPermission()
        }
        if (matches.isEmpty()) {
            return AssistantResponse(
                "I searched your contacts, but couldn't find anyone matching $name.",
                origin = AnswerOrigin.LOCAL,
            )
        }
        val lines = matches.map { scored ->
            val c = scored.contact
            val num = ContactMatcher.preferredNumber(c)
            if (num != null) "${c.name} (${num.type}: ${num.number})" else "${c.name} (no number)"
        }
        val reply = if (lines.size == 1) {
            "I found ${lines.first()}."
        } else {
            "I found ${lines.size} matching contacts: ${lines.joinToString("; ")}."
        }
        return AssistantResponse(reply, origin = AnswerOrigin.LOCAL)
    }

    private suspend fun listContactsSummary(context: Context): AssistantResponse {
        val count = withContext(Dispatchers.IO) { countContacts(context) }
        return AssistantResponse(
            "You have $count saved contacts with phone numbers. Say \"find contact\" followed by a name to look someone up.",
            origin = AnswerOrigin.LOCAL,
        )
    }

    private fun countContacts(context: Context): Int = runCatching {
        val names = HashSet<String>()
        context.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME), null, null, null)?.use { c ->
            val idx = c.getColumnIndex(Phone.DISPLAY_NAME)
            while (c.moveToNext()) {
                c.getString(idx)?.trim()?.takeIf { it.isNotEmpty() }?.let(names::add)
            }
        }
        names.size
    }.getOrDefault(0)

    private fun extractContactLookup(text: String): Match? {
        if (nonLookupLead.containsMatchIn(text) || nonLocalScope.containsMatchIn(text)) return null
        val hit = contactLookupPatterns.firstNotNullOfOrNull { it.matchEntire(text) } ?: return null
        val name = localScopeSuffix.replaceFirst(hit.groupValues[1], "")
            .replaceFirst(nameQualifier, "")
            .trim().trim('"').trim()
        if (name.isEmpty() || name in missingName) {
            return Match(0.98f, mapOf("kind" to "contact_needs_name"))
        }
        if (name.length > 80 || name.count { it == ' ' } >= 8 || !contactName.matches(name) ||
            name.none(Char::isLetter) || secondAction.containsMatchIn(name)
        ) return null
        return Match(0.98f, mapOf("kind" to "find_contact", "name" to name))
    }

    // An initial or two-letter abbreviation may be exact (including an alias), but an
    // edit-distance guess for such a short query can disclose the wrong person's number.
    private fun scopeShortLookup(name: String, matches: List<ScoredContact>): List<ScoredContact> {
        val query = ContactMatcher.normalize(name)
        val compact = query.replace(" ", "")
        if (compact.length > 2) return matches
        return matches.filter { (contact, _) ->
            (listOf(contact.name) + contact.aliases).any { display ->
                val candidate = ContactMatcher.normalize(display)
                candidate.replace(" ", "") == compact || query in candidate.split(' ') ||
                    (compact.length == 2 && query in candidate)
            }
        }
    }

    private fun hasPermission(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        val politePrefix = Regex("""^(?:(?:please|just|(?:can|could|would|will) you)\s+)+""")
        val calendarAccessQuery = Regex(
            """(?:(?:(?:do you have|have you got|do u have) (?:read )?(?:access to|permission to (?:access|read|view))|access|see|view) (?:my |the )?(?:phone |android )?calend[ae]r|(?:(?:do you have|check|show) )?(?:your |my )?calendar (?:read )?(?:permission|access)(?: status)?)""",
        )
        val contactsAccessQuery = Regex(
            """(?:(?:do you have|have you got|do u have)\s+(?:access(?:\s+to)?\s+)?|(?:read|see|view|use|access)\s+)(?:my\s+)?contacts?|(?:(?:check|show|do i have)\s+)?(?:my\s+)?contacts?\s+permission""",
        )
        val permissionsQuery = Regex(
            """\b(?:what|which|check|show|list)\s+(?:my\s+|your\s+)?permissions?\b|\bdo you have permission\b""",
            RegexOption.IGNORE_CASE,
        )
        val bluetoothQuery = Regex(
            """\b(?:check|is|status of)\s+(?:my\s+)?bluetooth\b|\bbluetooth\s+(?:status|permission|headset)\b""",
            RegexOption.IGNORE_CASE,
        )
        val listContactsQuery = Regex("""(?:how many\s+(?:saved\s+)?contacts\s+do i have|(?:how many|list|show|check)\s+(?:my\s+)?contacts)""")
        const val CONTACT_SCOPE = """(?:(?:my|the|saved|phone|local)\s+){0,3}contacts?"""
        val localScopeSuffix = Regex("""\s+(?:in|from|among)\s+$CONTACT_SCOPE$""")
        val nameQualifier = Regex(
            """^(?:for|named|called|by the name of|by name|with (?:the )?name(?: of)?|whose name is|name(?: of| is)?)\b\s*""",
        )
        val missingName = setOf("me", "my", "someone", "anyone", "contact", "contacts")
        val contactName = Regex("""[\p{L}\p{M}\p{N} .'\u2019-]+""")
        val nonLookupLead = Regex("""^(?:do not|don['\u2019]t|never|stop|not|how|why|when|where|who|call|dial|text|message|send|delete|add|edit|create)\s+""")
        val nonLocalScope = Regex("""\b(?:search online|search the web|on (?:the )?(?:web|internet|google)|online|near me)\b""")
        val secondAction = Regex("""\b(?:and(?: then)?|or|then)\s+(?:call|text|message|send|delete|open|share)\b""")
        val contactLookupPatterns = listOf(
            // Explicit device-contact noun: accepts both direct English and spoken name qualifiers.
            Regex("""(?:find|search(?: for)?|look up|look in|look through|check|get|show(?: me)?|give me|do i have|is there|are there)\s+(?:(?:a|an|any|some)\s+)?$CONTACT_SCOPE(?:\s+(.+))?"""),
            Regex("""(?:find|search for|look up|get|do i have|is there)\s+(.+?)\s+(?:in|from|among)\s+$CONTACT_SCOPE"""),
            Regex("""(?:find|search|look up|check|get|show(?: me)?|give me|what is|what['\u2019]s)\s+(?:the\s+)?(?:phone|mobile)\s+number\s+(?:(?:for|of)\s+)?(.+)"""),
            Regex("""(?:find|get|show(?: me)?|give me|what is|what['\u2019]s)\s+(?:the\s+)?number\s+for\s+(.+)"""),
            Regex("""(?:(?:what is|what['\u2019]s|get|find|give me)\s+)?(.+?)['\u2019]s\s+(?:(?:phone|mobile)\s+)?number"""),
        )
    }
}
