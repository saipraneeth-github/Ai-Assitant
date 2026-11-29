package com.example.myassistant.core

/**
 * Turns streamed text deltas into complete sentences. Pure Kotlin, no Android types.
 * A '.', '!' or '?' only ends a sentence once the NEXT character has arrived and is whitespace,
 * so "3.5" and "Dr. Smith" are not split. A newline also ends a sentence.
 * Sentences shorter than [minChars] are merged with the next one so we never speak "Yes." alone.
 */
class SentenceChunker(private val minChars: Int = 20) {
    private val buf = StringBuilder()

    fun feed(delta: String): List<String> {
        buf.append(delta)
        val out = mutableListOf<String>()
        var start = 0
        var i = 0
        while (i < buf.length) {
            val c = buf[i]
            val boundaryEnd = when {
                c == '\n' -> i
                (c == '.' || c == '!' || c == '?') &&
                    i + 1 < buf.length && buf[i + 1].isWhitespace() &&
                    !isAbbreviation(start, i) -> i + 1
                else -> -1
            }
            if (boundaryEnd >= 0) {
                val candidate = buf.substring(start, boundaryEnd).trim()
                if (candidate.isEmpty()) {
                    start = i + 1
                } else if (candidate.length >= minChars) {
                    out += candidate
                    start = i + 1
                }
                // else: too short, keep accumulating (merge with the next sentence)
            }
            i++
        }
        buf.delete(0, start)
        return out
    }

    /** Returns whatever text is left (call at end of stream), or null if nothing is left. */
    fun flush(): String? {
        val rest = buf.toString().trim()
        buf.setLength(0)
        return rest.ifEmpty { null }
    }

    private fun isAbbreviation(start: Int, dot: Int): Boolean {
        if (buf[dot] != '.') return false
        var j = dot - 1
        while (j >= start && (buf[j].isLetterOrDigit() || buf[j] == '.')) j--
        val word = buf.substring(j + 1, dot).lowercase()
        return word in ABBREVIATIONS || (word.length == 1 && word[0].isLetter())
    }

    private companion object {
        val ABBREVIATIONS = setOf(
            "dr", "mr", "mrs", "ms", "prof", "sr", "jr", "st", "vs", "etc",
            "e.g", "i.e", "u.s", "u.k", "inc", "ltd", "approx",
        )
    }
}
