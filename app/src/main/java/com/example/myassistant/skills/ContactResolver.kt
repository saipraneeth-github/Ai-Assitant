package com.example.myassistant.skills

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.core.content.ContextCompat
import com.example.myassistant.core.PermissionNeeded

/** One phone number on a contact, with a spoken-friendly type label. */
data class ContactNumber(val number: String, val type: String)

/** A contact with one or more numbers. */
data class Contact(val name: String, val numbers: List<ContactNumber>)

/** A contact paired with its match score (1.0 exact … 0.4 fuzzy). */
data class ScoredContact(val contact: Contact, val score: Float)

/**
 * Pure contact matching (no Android types) so it can be unit-tested on the JVM (T-030).
 * Ranking: exact name (1.0) → case-insensitive contains (0.7) → Levenshtein ≤ 2 (0.5 / 0.4).
 * Returns the top 3. When a contact has several numbers, "mobile" is preferred.
 */
object ContactMatcher {

    fun normalize(s: String): String =
        s.lowercase().replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), "").replace(Regex("\\s+"), " ").trim()

    fun rank(query: String, contacts: List<Contact>): List<ScoredContact> {
        val q = normalize(query)
        if (q.isEmpty()) return emptyList()
        return contacts.mapNotNull { c ->
            val score = score(q, normalize(c.name))
            if (score > 0f) ScoredContact(c, score) else null
        }.sortedWith(
            compareByDescending<ScoredContact> { it.score }.thenBy { it.contact.name },
        ).take(3)
    }

    private fun score(q: String, name: String): Float = when {
        name == q -> 1.0f
        name.contains(q) -> 0.7f
        else -> when (levenshtein(q, name)) {
            1 -> 0.5f
            2 -> 0.4f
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
 * Reads the phone's contacts and ranks them against a spoken name (T-030).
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
        val projection = arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER, Phone.TYPE)
        val byName = LinkedHashMap<String, MutableList<ContactNumber>>()
        context.contentResolver.query(Phone.CONTENT_URI, projection, null, null, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(Phone.DISPLAY_NAME)
            val numberIdx = cursor.getColumnIndex(Phone.NUMBER)
            val typeIdx = cursor.getColumnIndex(Phone.TYPE)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIdx) ?: continue
                val number = cursor.getString(numberIdx) ?: continue
                val type = typeLabel(cursor.getInt(typeIdx))
                byName.getOrPut(name) { mutableListOf() }.add(ContactNumber(number, type))
            }
        }
        return byName.map { (name, numbers) -> Contact(name, numbers) }
    }

    private fun typeLabel(type: Int): String = when (type) {
        Phone.TYPE_MOBILE -> "mobile"
        Phone.TYPE_HOME -> "home"
        Phone.TYPE_WORK -> "work"
        else -> "other"
    }
}
