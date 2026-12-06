package com.example.myassistant.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

/**
 * Dynamically gathers up to 50 concise keyterms (<= 64 chars each) from the user's top contacts
 * and installed launcher apps to bias Sarvam AI Saaras V4 speech recognition so personal names
 * and apps are never misrecognized.
 *
 * Privacy: Keyterms are cached in memory only and NEVER logged.
 */
class KeytermProvider(private val context: Context) {

    @Volatile
    private var cachedTerms: List<String> = emptyList()

    @Volatile
    private var cachedAtMs: Long = 0L

    fun getKeyterms(extra: List<String> = emptyList()): List<String> {
        val now = SystemClock.elapsedRealtime()
        val base = if (cachedTerms.isNotEmpty() && now - cachedAtMs < CACHE_TTL_MS) {
            cachedTerms
        } else {
            refresh().also {
                cachedTerms = it
                cachedAtMs = now
            }
        }
        return sanitize(extra + base + DEFAULT_TERMS)
    }

    private fun refresh(): List<String> {
        val terms = LinkedHashSet<String>()
        readTopContacts(terms, limit = 25)
        readInstalledApps(terms, limit = 20)
        return terms.toList()
    }

    private fun readTopContacts(dest: MutableSet<String>, limit: Int) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) return
        runCatching {
            val uri = ContactsContract.Contacts.CONTENT_URI
            val projection = arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
            context.contentResolver.query(
                uri,
                projection,
                "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} IS NOT NULL",
                null,
                "${ContactsContract.Contacts.STARRED} DESC, ${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} ASC",
            )?.use { cursor ->
                val col = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
                if (col < 0) return@use
                var count = 0
                while (cursor.moveToNext() && count < limit) {
                    val name = cursor.getString(col)?.trim().orEmpty()
                    if (name.length in 2..MAX_TERM_CHARS && dest.add(name)) {
                        count++
                    }
                }
            }
        }
    }

    private fun readInstalledApps(dest: MutableSet<String>, limit: Int) {
        runCatching {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(intent, 0)
            var count = 0
            for (info in resolved) {
                if (count >= limit) break
                val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
                if (label.length in 2..MAX_TERM_CHARS && dest.add(label)) {
                    count++
                }
            }
        }
    }

    companion object {
        const val MAX_KEYTERMS = 50
        const val MAX_TERM_CHARS = 64
        private const val CACHE_TTL_MS = 5 * 60_000L

        private val DEFAULT_TERMS = listOf(
            "Hey Echo",
            "MyAssistant",
            "WhatsApp",
            "Spotify",
            "YouTube",
            "Gemma",
        )

        internal fun sanitize(raw: List<String>): List<String> =
            raw.asSequence()
                .map { it.trim().replace(Regex("\\s+"), " ") }
                .filter { it.length in 2..MAX_TERM_CHARS }
                .distinctBy { it.lowercase() }
                .take(MAX_KEYTERMS)
                .toList()
    }
}
