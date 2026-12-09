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
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance

/**
 * Answers live device-capability, permission-status, and contact search/lookup questions directly
 * from Android's runtime APIs—and automatically retries after permission grant instead of dropping
 * or auto-cancelling the user's request.
 */
class CapabilitySkill(private val contactResolver: ContactResolver) : Skill {
    override val id = "capability"

    override fun match(utterance: Utterance): Match? {
        val t = utterance.text
        return when {
            contactsAccessQuery.containsMatchIn(t) -> Match(1.0f, mapOf("kind" to "contacts_access"))
            permissionsQuery.containsMatchIn(t) -> Match(1.0f, mapOf("kind" to "permissions"))
            bluetoothQuery.containsMatchIn(t) -> Match(0.95f, mapOf("kind" to "bluetooth"))
            listContactsQuery.containsMatchIn(t) -> Match(0.98f, mapOf("kind" to "list_contacts"))
            else -> extractContactQuery(t)?.let {
                Match(0.98f, mapOf("kind" to "find_contact", "name" to it))
            }
        }
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val context = ctx.appContext
        return when (match.slots.getValue("kind")) {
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
            "find_contact" -> {
                val name = match.slots.getValue("name")
                if (!hasPermission(context, Manifest.permission.READ_CONTACTS)) {
                    return AssistantResponse(
                        spoken = "Allow Contacts permission so I can search for $name.",
                        needsPermission = Manifest.permission.READ_CONTACTS,
                        afterPermissionGranted = { lookupContact(name) },
                        origin = AnswerOrigin.LOCAL,
                    )
                }
                lookupContact(name)
            }
            "permissions" -> {
                val checks = buildList {
                    add("Microphone" to hasPermission(context, Manifest.permission.RECORD_AUDIO))
                    add("Contacts" to hasPermission(context, Manifest.permission.READ_CONTACTS))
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

    private suspend fun lookupContact(name: String): AssistantResponse {
        val matches = try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { contactResolver.resolve(name) }
        } catch (e: com.example.myassistant.core.PermissionNeeded) {
            return AssistantResponse("I need permission to read your contacts first.", needsPermission = e.permission)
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

    private fun extractContactQuery(t: String): String? {
        for (regex in contactLookupPatterns) {
            val hit = regex.find(t)?.groupValues?.getOrNull(1)?.trim()
                ?.removePrefix("for ")?.removePrefix("named ")?.trim()
            if (!hit.isNullOrEmpty() && hit !in setOf("me", "my", "contact", "contacts")) {
                return hit
            }
        }
        return null
    }

    private fun hasPermission(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        val contactsAccessQuery = Regex(
            """\b(?:do you have|can you|have you got|do u have)\s+(?:access(?:\s+to)?\s+|read\s+|see\s+|view\s+|use\s+)?(?:my\s+)?contacts?\b|\bcontacts?\s+permission\b""",
            RegexOption.IGNORE_CASE,
        )
        val permissionsQuery = Regex(
            """\b(?:what|which|check|show|list)\s+(?:my\s+|your\s+)?permissions?\b|\bdo you have permission\b""",
            RegexOption.IGNORE_CASE,
        )
        val bluetoothQuery = Regex(
            """\b(?:check|is|status of)\s+(?:my\s+)?bluetooth\b|\bbluetooth\s+(?:status|permission|headset)\b""",
            RegexOption.IGNORE_CASE,
        )
        val listContactsQuery = Regex(
            """\b(?:how many|list|show|check)\s+(?:my\s+)?contacts\b$""",
            RegexOption.IGNORE_CASE,
        )
        val contactLookupPatterns = listOf(
            // "search my contacts for Mom", "search contacts for Rahul"
            Regex("""(?:search|check|look in)\s+(?:my\s+)?contacts?\s+(?:for\s+)?(.+)$""", RegexOption.IGNORE_CASE),
            // "find Mom in my contacts", "look up Rahul in contacts"
            Regex("""(?:find|look up|get)\s+(.+?)\s+(?:in|from)\s+(?:my\s+)?contacts?\b""", RegexOption.IGNORE_CASE),
            // "find contact Mom", "what is the phone number for Rahul"
            Regex("""(?:find|search|look up|check|get|what is|what's)\s+(?:the\s+)?(?:contact|phone number|mobile number|number)\s+(?:for|of|named)?\s*(.+)$""", RegexOption.IGNORE_CASE),
            // "Mom's phone number", "Rahul's number"
            Regex("""^(?:what is |what's |get |find |give me )?(.+?)['’]s\s+(?:phone |mobile )?number\b""", RegexOption.IGNORE_CASE),
        )
    }
}
