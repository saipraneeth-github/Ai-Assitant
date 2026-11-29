package com.example.myassistant.core

/**
 * Parses the model output format (docs/PROMPTS.md):
 *   SUMMARY: <sentences>
 *   KEY POINTS:
 *   - <point>
 * While streaming, feed() returns sentences of the SUMMARY that are ready to speak.
 * KEY POINTS are never returned for speech. finish() returns the rest plus the parsed result.
 * Tolerates a missing "SUMMARY:" label and bullets written as -, *, bullet dots, "1." or "1)".
 */
class SummaryStreamParser(minSentenceChars: Int = 20) {

    data class Result(
        /** Sentences not yet returned by feed(); speak these last. */
        val remaining: List<String>,
        val summary: String,
        val keyPoints: List<String>,
    )

    private val all = StringBuilder()
    private val chunker = SentenceChunker(minSentenceChars)
    private var summaryStart = -1
    private var fedUpTo = 0

    fun feed(delta: String): List<String> {
        all.append(delta)
        val text = all.toString()
        if (summaryStart < 0 && !locateSummaryStart(text, final = false)) return emptyList()
        val end = keyPointsIndex(text) ?: (text.length - heldBackLength(text))
        if (end <= fedUpTo) return emptyList()
        val piece = text.substring(fedUpTo, end)
        fedUpTo = end
        return chunker.feed(piece)
    }

    fun finish(): Result {
        val text = all.toString()
        if (summaryStart < 0) locateSummaryStart(text, final = true)
        val markerMatch = KEY_POINTS.find(text, summaryStart.coerceAtLeast(0))
        val end = markerMatch?.range?.first ?: text.length
        val tail = if (end > fedUpTo) text.substring(fedUpTo, end) else ""
        fedUpTo = maxOf(fedUpTo, end)
        val remaining = chunker.feed(tail) + listOfNotNull(chunker.flush())

        val summary = text.substring(summaryStart.coerceIn(0, end), end).trim()
        val points = if (markerMatch == null) emptyList() else
            text.substring(markerMatch.range.last + 1)
                .trimStart(':', ' ')
                .lines()
                .map { it.replace(BULLET, "").trim() }
                .filter { it.isNotBlank() }
                .take(5)
        return Result(remaining, summary, points)
    }

    private fun locateSummaryStart(text: String, final: Boolean): Boolean {
        SUMMARY_LABEL.find(text)?.let {
            summaryStart = it.range.last + 1
            fedUpTo = summaryStart
            return true
        }
        val t = text.trim().lowercase()
        if (!final && (t.isEmpty() || "summary:".startsWith(t))) return false  // label may still be arriving
        summaryStart = 0   // no label: treat everything as the summary
        fedUpTo = 0
        return true
    }

    private fun keyPointsIndex(text: String): Int? =
        KEY_POINTS.find(text, summaryStart.coerceAtLeast(0))?.range?.first

    /** If the last line could be the start of "KEY POINTS", hold it back until we know. */
    private fun heldBackLength(text: String): Int {
        val lastLine = text.substringAfterLast('\n')
        val probe = lastLine.trim().trimStart('*', '#', ' ').lowercase()
        return if (probe.isNotEmpty() && MARKER.startsWith(probe)) lastLine.length else 0
    }

    private companion object {
        const val MARKER = "key points"
        val SUMMARY_LABEL = Regex("""summary\s*:""", RegexOption.IGNORE_CASE)
        val KEY_POINTS = Regex("""^[ \t*#]*key\s+points""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
        val BULLET = Regex("""^\s*(?:[-*\u2022]|\d+[.)])\s*""")
    }
}
