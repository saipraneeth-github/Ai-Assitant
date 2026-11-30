package com.example.myassistant.web

/**
 * Splits finished article text into sentences for TextRank (T-054).
 *
 * Handles the cases the task card names: abbreviations ("Dr.", "Rs."), dotted acronyms and
 * initials ("U.S.", "J. R. R."), and decimals ("1.8", "3.14159" — a dot between digits is never
 * a boundary). A '.' ends a sentence only when followed by whitespace (or end of text) and the
 * next visible character looks like a sentence start (uppercase, digit, or an opening quote);
 * '!' and '?' are strong terminators. Closing quotes/brackets after a terminator stay with the
 * sentence. Sentence text is kept intact, including its terminator.
 *
 * This is distinct from core/SentenceChunker, which chunks a live LLM stream for speech.
 */
object SentenceSplitter {

    private val ABBREVIATIONS = setOf(
        "dr", "mr", "mrs", "ms", "prof", "sr", "jr", "st", "vs", "etc", "no", "vol", "fig",
        "inc", "ltd", "co", "corp", "dept", "univ", "approx", "est", "govt", "hon", "rev",
        "gen", "col", "capt", "lt", "sgt", "maj", "rs", "cr", "pvt", "assn", "bros",
        "rep", "sen", "pres", "supt", "insp", "det", "adm", "cmdr",
    )

    private const val CLOSERS = "\"')]}»’”"
    private const val OPENERS = "\"'([{«‘“"

    fun split(text: String): List<String> {
        val sentences = mutableListOf<String>()
        val current = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            current.append(c)
            if (c == '.' || c == '!' || c == '?') {
                // Absorb a run of terminators ("...", "?!", "..").
                var end = i
                while (end + 1 < text.length && text[end + 1] in ".!?") {
                    end++
                    current.append(text[end])
                }
                // Absorb closing quotes/brackets: `She said "Stop." Then…`
                while (end + 1 < text.length && text[end + 1] in CLOSERS) {
                    end++
                    current.append(text[end])
                }
                val next = end + 1
                val atEnd = next >= text.length
                if (atEnd || text[next].isWhitespace()) {
                    val nextChar = if (atEnd) null else text.substring(next).firstOrNull { !it.isWhitespace() }
                    val boundary = when {
                        c == '!' || c == '?' -> true
                        atEnd -> true
                        isAbbreviation(text, i) -> false
                        isAcronymOrInitial(text, i, nextChar) -> false
                        nextChar == null -> true
                        else -> nextChar.isUpperCase() || nextChar.isDigit() || nextChar in OPENERS
                    }
                    if (boundary) {
                        val sentence = current.toString().trim()
                        if (sentence.isNotEmpty()) sentences += sentence
                        current.clear()
                    }
                }
                i = end + 1
            } else {
                i++
            }
        }
        val tail = current.toString().trim()
        if (tail.isNotEmpty()) sentences += tail
        return sentences
    }

    /** The word immediately before the dot, e.g. "Dr" for "Dr." — checked against the abbrev list. */
    private fun isAbbreviation(text: String, dot: Int): Boolean {
        val token = tokenBefore(text, dot)
        val last = if ('.' in token) token.substringAfterLast('.') else token
        return last.lowercase() in ABBREVIATIONS
    }

    /** "U.S", "e.g" (letter-dot runs) and single-letter initials before a capital ("J. R. R."). */
    private fun isAcronymOrInitial(text: String, dot: Int, nextChar: Char?): Boolean {
        val token = tokenBefore(text, dot)
        if (token.isEmpty()) return false
        if (ACRONYM.matches(token)) return true
        return token.length == 1 && token[0].isLetter() && nextChar != null && nextChar.isUpperCase()
    }

    private fun tokenBefore(text: String, dot: Int): String {
        var start = dot
        while (start > 0 && (text[start - 1].isLetter() || text[start - 1] == '.')) start--
        return text.substring(start, dot)
    }

    private val ACRONYM = Regex("(?:[A-Za-z]\\.)+[A-Za-z]?")
}
