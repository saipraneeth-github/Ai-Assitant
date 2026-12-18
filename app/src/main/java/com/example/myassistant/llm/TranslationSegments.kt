package com.example.myassistant.llm

/** Keep sentences intact where possible. Spoken Indic transcripts often omit punctuation. */
internal object TranslationSegments {
    const val EDIT_LIMIT = 4_000
    private const val MAX_CHARS = 160
    private val sentenceEnd = Regex("""(?<=[.!?])\s+|(?<=[।॥])\s*|\n+""")
    private val clauseEnd = Regex("""(?<=[,;:])\s+|\s+(?=(?:తర్వాత|కానీ|అప్పుడు|అలాగే|అందుకే|అందువల్ల|తరువాత|మరియు)\s)""")

    fun split(text: String): List<String> = buildList {
        for (sentence in text.split(sentenceEnd)) {
            var rest = sentence.trim()
            while (rest.length > MAX_CHARS) {
                val window = rest.take(MAX_CHARS + 1)
                val clause = clauseEnd.findAll(window).lastOrNull { it.range.first >= MAX_CHARS / 2 }
                val boundary = clause?.range?.first ?: window.indexOfLast(Char::isWhitespace)
                val end = if (boundary > 0) boundary else rest.indexOfFirst(Char::isWhitespace)
                if (end <= 0) break // Never cut through a single word, date or identifier.
                add(rest.take(end).trimEnd())
                rest = rest.drop(end).trimStart()
            }
            if (rest.isNotEmpty()) add(rest)
        }
    }
}
