package com.example.myassistant.skills

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Nickname
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.example.myassistant.core.PermissionNeeded
import java.util.Locale

/** One phone number on a contact, with a spoken-friendly type label. */
data class ContactNumber(val number: String, val type: String, val canonical: String = "")

/** A contact with one or more numbers and optional nicknames/aliases. */
data class Contact(
    val name: String,
    val numbers: List<ContactNumber>,
    val aliases: List<String> = emptyList(),
)

/** A contact paired with its match score (1.0 exact … 0.4 fuzzy). */
data class ScoredContact(val contact: Contact, val score: Float)

/**
 * Pure contact matching (no Android types) so it can be unit-tested on the JVM (T-030).
 * Supports exact matches, full-name/alias contains, per-token exact/prefix matches, and
 * per-token fuzzy Levenshtein matching so multi-word contacts (e.g. "Ramesh Reddy", "Amma Jio")
 * and minor STT typos still resolve reliably.
 */
object ContactMatcher {

    fun normalize(s: String): String =
        s.lowercase()
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    fun rank(query: String, contacts: List<Contact>): List<ScoredContact> {
        val q = normalize(query)
        if (q.isEmpty()) return emptyList()
        return contacts.mapNotNull { c ->
            val candidates = listOf(c.name) + c.aliases
            val best = candidates.maxOfOrNull { score(q, normalize(it)) } ?: 0f
            if (best > 0f) ScoredContact(c, best) else null
        }.sortedWith(
            compareByDescending<ScoredContact> { it.score }.thenBy { it.contact.name },
        ).distinctBy { entry ->
            normalize(entry.contact.name) to entry.contact.numbers.map(::numberKey).toSet()
        }.take(3)
    }

    internal fun numberKey(number: ContactNumber): String =
        number.canonical.ifBlank { number.number.filter { it.isDigit() || it in "+*#,;" } }

    internal fun callChoices(ranked: List<ScoredContact>): List<ScoredContact> =
        ranked.flatMap { entry ->
            entry.contact.numbers.sortedBy { it.type != "mobile" }.distinctBy(::numberKey)
                .mapIndexed { index, number ->
                    index to entry.copy(contact = entry.contact.copy(numbers = listOf(number)))
                }
        }.sortedBy { it.first }.map { it.second }.distinctBy { entry ->
            normalize(entry.contact.name) to numberKey(entry.contact.numbers.single())
        }.take(3)

    internal fun chooseCallContact(reply: String, choices: List<ScoredContact>): ScoredContact? {
        val query = normalize(reply).removePrefix("option ")
        if (query.isBlank()) return null
        when (query) {
            "1", "one", "first" -> return choices.getOrNull(0)
            "2", "two", "second" -> return choices.getOrNull(1)
            "3", "three", "third" -> return choices.getOrNull(2)
        }
        val ending = Regex("""(?:ending in )?(\d{4})""").matchEntire(query)?.groupValues?.get(1)
        if (ending != null) {
            return choices.singleOrNull {
                preferredNumber(it.contact)?.number?.filter(Char::isDigit)?.endsWith(ending) == true
            }
        }
        val exact = choices.filter { normalize(it.contact.name) == query }
        if (exact.isNotEmpty()) return exact.singleOrNull()
        return choices.singleOrNull { query in normalize(it.contact.name).split(' ') }
    }

    private fun score(q: String, name: String): Float {
        if (name.isEmpty()) return 0f
        if (name == q) return 1.0f
        if (name.startsWith("$q ") || name.endsWith(" $q")) return 0.92f
        if (name.contains(q)) return 0.78f

        val qTokens = q.split(' ').filter { it.isNotEmpty() }
        val nTokens = name.split(' ').filter { it.isNotEmpty() }
        if (qTokens.isEmpty() || nTokens.isEmpty()) return 0f

        // Check if every spoken word matches a contact word (exact, prefix, or edit distance <= 2).
        var matchedScoreSum = 0f
        for (qt in qTokens) {
            val bestToken = nTokens.maxOfOrNull { nt -> tokenScore(qt, nt) } ?: 0f
            if (bestToken == 0f) {
                matchedScoreSum = 0f
                break
            }
            matchedScoreSum += bestToken
        }
        if (matchedScoreSum > 0f) {
            return (matchedScoreSum / qTokens.size).coerceIn(0.4f, 0.95f)
        }

        // Fallback: full-string Levenshtein for merged/split words (e.g. "sairam" vs "sai ram").
        val compactQ = q.replace(" ", "")
        val compactN = name.replace(" ", "")
        if (compactN == compactQ) return 0.95f
        if (compactN.contains(compactQ) && compactQ.length >= 3) return 0.72f
        return when (levenshtein(compactQ, compactN)) {
            1 -> 0.55f
            2 -> if (compactQ.length >= 4) 0.45f else 0f
            else -> 0f
        }
    }

    private fun tokenScore(qt: String, nt: String): Float {
        if (nt == qt) return 0.9f
        if (qt.length >= 3 && nt.startsWith(qt)) return 0.75f
        val dist = levenshtein(qt, nt)
        return when {
            dist == 1 && qt.length >= 3 -> 0.6f
            dist == 2 && qt.length >= 5 -> 0.45f
            else -> 0f
        }
    }

    /** Standard iterative Levenshtein edit distance. */
    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(curr[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            val tmp = prev; prev = curr; curr = tmp
        }
        return prev[b.length]
    }

    /** Prefer a mobile number, else the first available. */
    fun preferredNumber(contact: Contact): ContactNumber? =
        contact.numbers.firstOrNull { it.type == "mobile" } ?: contact.numbers.firstOrNull()
}

/**
 * Reads the phone's contacts (including nicknames) and ranks them against a spoken name (T-030).
 * Throws [PermissionNeeded] when READ_CONTACTS is missing so the UI can request it.
 * No contact data is logged.
 */
class ContactResolver(private val context: Context) {

    fun resolve(spokenName: String): List<ScoredContact> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw PermissionNeeded(Manifest.permission.READ_CONTACTS)
        }
        return ContactMatcher.rank(spokenName, queryContacts())
    }

    private fun queryContacts(): List<Contact> {
        val nicknamesByContactId = queryNicknames()
        val projection = arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME, Phone.NUMBER, Phone.TYPE, Phone.NORMALIZED_NUMBER)
        val country = runCatching { context.getSystemService(TelephonyManager::class.java)?.simCountryIso }
            .getOrNull().orEmpty().ifBlank { Locale.getDefault().country }.uppercase(Locale.ROOT)
        val byId = LinkedHashMap<Long, Pair<String, MutableList<ContactNumber>>>()
        val queryCursor = try {
            context.contentResolver.query(Phone.CONTENT_URI, projection, null, null, null)
        } catch (_: SecurityException) {
            throw PermissionNeeded(Manifest.permission.READ_CONTACTS)
        }
        queryCursor?.use { cursor ->
            val idIdx = cursor.getColumnIndex(Phone.CONTACT_ID)
            val nameIdx = cursor.getColumnIndex(Phone.DISPLAY_NAME)
            val numberIdx = cursor.getColumnIndex(Phone.NUMBER)
            val typeIdx = cursor.getColumnIndex(Phone.TYPE)
            val normalizedIdx = cursor.getColumnIndex(Phone.NORMALIZED_NUMBER)
            while (cursor.moveToNext()) {
                val contactId = if (idIdx >= 0) cursor.getLong(idIdx) else -1L
                val name = cursor.getString(nameIdx)?.trim().orEmpty()
                val number = cursor.getString(numberIdx)?.trim().orEmpty()
                if (name.isEmpty() || number.isEmpty()) continue
                val type = typeLabel(cursor.getInt(typeIdx))
                val canonical = cursor.getString(normalizedIdx).orEmpty().ifBlank {
                    PhoneNumberUtils.formatNumberToE164(number, country).orEmpty()
                }
                val contactNumber = ContactNumber(number, type, canonical)
                val key = if (contactId >= 0L) contactId else name.hashCode().toLong()
                val entry = byId.getOrPut(key) { name to mutableListOf() }
                if (entry.second.none { ContactMatcher.numberKey(it) == ContactMatcher.numberKey(contactNumber) }) {
                    entry.second.add(contactNumber)
                }
            }
        }
        return byId.map { (id, pair) ->
            Contact(
                name = pair.first,
                numbers = pair.second,
                aliases = nicknamesByContactId[id].orEmpty(),
            )
        }
    }

    private fun queryNicknames(): Map<Long, List<String>> {
        val map = HashMap<Long, MutableList<String>>()
        val projection = arrayOf(ContactsContract.Data.CONTACT_ID, Nickname.NAME)
        val selection = "${ContactsContract.Data.MIMETYPE} = ?"
        val args = arrayOf(Nickname.CONTENT_ITEM_TYPE)
        runCatching {
            context.contentResolver.query(ContactsContract.Data.CONTENT_URI, projection, selection, args, null)
                ?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(ContactsContract.Data.CONTACT_ID)
                    val nickIdx = cursor.getColumnIndex(Nickname.NAME)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idIdx)
                        val nick = cursor.getString(nickIdx)?.trim().orEmpty()
                        if (nick.isNotEmpty()) map.getOrPut(id) { mutableListOf() }.add(nick)
                    }
                }
        }
        return map
    }

    private fun typeLabel(type: Int): String = when (type) {
        Phone.TYPE_MOBILE -> "mobile"
        Phone.TYPE_HOME -> "home"
        Phone.TYPE_WORK -> "work"
        else -> "other"
    }
}
