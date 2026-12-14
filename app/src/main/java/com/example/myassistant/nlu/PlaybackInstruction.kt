package com.example.myassistant.nlu

/**
 * Recognizes a playback denial before the general router can reinterpret the request.
 * A denial can narrow a recognized search, but never becomes authorization to play.
 */
internal object PlaybackInstruction {
    enum class Constraint { NONE, WITHHOLD, CONFLICT }

    private val quotedTitle = Regex("""["“][^"”]*["”]""")
    private val denial = Regex(
        """\b(?:(?:do\s+not|don'?t|never|must\s+not|should\s+not|shouldn'?t|cannot|can'?t)\s+(?:please\s+)?(?:play|resume|start\s+(?:playing|playback)|autoplay)\b|without\s+(?:playing|starting\s+playback)\b|no\s+(?:playback|autoplay)\b)""",
        RegexOption.IGNORE_CASE,
    )
    private val resultsOnly = Regex("""\b(?:search|results)\s+only\b""", RegexOption.IGNORE_CASE)
    private val mediaNoun = Regex("""\b(?:song|track|music|playback|open\s*tune|spotify|youtube\s+music)\b""", RegexOption.IGNORE_CASE)
    private val literalContentLead = Regex(
        """^(?:(?:please|could you|can you)\s+)*(?:remind\s+me|note(?:\s+that)?|write|compose|draft)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val resumedPermission = Regex(
        """(?:^|[.!?;,]\s*|\b(?:but|actually|instead|then|or)\s+|\b(?:you\s+(?:can|may|should)|go\s+ahead\s+and|please\s+))(?:(?:you\s+(?:can|may|should)|go\s+ahead\s+and|please)\s+)*(?:play|resume|start\s+(?:playing|playback)|autoplay)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val informationalLead = Regex(
        """^(?:why|how|what\s+(?:does|is|would)|when|tell\s+me\s+why|explain)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun inspect(raw: String): Constraint {
        val plain = quotedTitle.replace(raw.replace('’', '\''), " ").trim()
        val first = denial.find(plain) ?: resultsOnly.find(plain)?.takeIf {
            mediaNoun.containsMatchIn(plain) || MediaParser.parse(raw)?.noPlayback == true
        } ?: return Constraint.NONE
        // Keep punctuation: disjoint clauses often arrive in one final recognizer result.
        val afterDenial = plain.substring(first.range.last + 1)
        if (resumedPermission.containsMatchIn(afterDenial)) return Constraint.CONFLICT
        return if (informationalLead.containsMatchIn(plain) || literalContentLead.containsMatchIn(plain)) {
            Constraint.NONE
        } else Constraint.WITHHOLD
    }
}
