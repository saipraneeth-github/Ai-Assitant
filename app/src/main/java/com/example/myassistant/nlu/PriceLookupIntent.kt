package com.example.myassistant.nlu

/**
 * Recognizes requests for an actual price, not definitions, and separates the public subject
 * from dates. A subject-less request must never become an external query on its own.
 */
internal data class PriceLookupIntent(
    val subject: String?,
    val periods: List<String>,
    val compare: Boolean,
    val scope: String? = null,
) {
    fun queryFor(subject: String, scope: String?, periods: List<String>): String = buildString {
        append(subject).append(" price")
        if (scope != null) append(" ").append(scope)
        if (periods.isNotEmpty()) {
            append(" for ")
            append(periods.joinToString(if (compare) " compared to " else " and "))
        }
    }

    companion object {
        private val framing = Regex(
            """^(?:(?:so|please|just|actually|okay)[,\s]+\s*|(?:i (?:was (?:just )?telling you to|need(?: you)? to|want(?: you)? to)|i (?:need|want)|could you|can you|would you|what (?:is|are|was|were)|what['’]s|how much (?:is|are|was|were|does|did|do)|check|show(?: me)?|tell me|find(?: online)?|look up|search(?: the web| online)?(?: for)?)\s+)+""",
            RegexOption.IGNORE_CASE,
        )
        private val nonQuote = Regex(
            """^(?:write|compose|draft|rewrite|explain|describe|define|imagine|brainstorm|why|what (?:does|do))\b|\b(?:mean(?:s|ing)?|definition of|cost of living)\b""",
            RegexOption.IGNORE_CASE,
        )
        private val marker = Regex("""\b(?:prices?|costs?|rates?)\b""", RegexOption.IGNORE_CASE)
        private val rateSubject = Regex(
            """\b(?:gold|silver|platinum|market|shares?|stock|fuel|petrol|diesel|bitcoin)\b""",
            RegexOption.IGNORE_CASE,
        )
        private val bareQuote = Regex("""^.+\s+(?:prices?|costs?|rates?)(?:\s+(?:in|at|on|per)\s+.+)?$""", RegexOption.IGNORE_CASE)
        private val label = Regex(
            """\b(?:prices?|costs?|(?:closing|market|spot|exchange)\s+rates?|rates?)\b""",
            RegexOption.IGNORE_CASE,
        )
        private val temporal = Regex(
            """\b(?:\d{4}-\d{2}-\d{2}|\d{1,2}(?:st|nd|rd|th)?\s+(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember|t)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)(?:[,\s]+\d{4})?|(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember|t)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\s+\d{1,2}(?:st|nd|rd|th)?(?:[,\s]+\d{4})?|yesterday|today|tomorrow|right now|now|currently|current|latest|(?:last|this|past)\s+(?:\d+\s+)?(?:day|week|month|year)s?|(?:\d+|one|two|three|four|five|six|seven)\s+days?\s+ago|(?:\d+|one|two|three|four|five|six|seven)\s+days?(?=\s+(?:prices?|rates?)))\b""",
            RegexOption.IGNORE_CASE,
        )
        private val comparison = Regex(
            """\b(?:difference|change|compared to|compared with|comparison|versus|vs|against)\b""",
            RegexOption.IGNORE_CASE,
        )
        private val referenceHowMuch = Regex(
            """^(?:so[,\s]+)?how much (?:is|was) (?:it|that)(?:\s+.+)?$""",
            RegexOption.IGNORE_CASE,
        )
        private val directive = Regex(
            """^(?:so[,\s]+)?(?:(?:what|how much)\b|check\b|show\b|find\b|tell\b|look up\b|search\b|(?:i (?:need|want|was just telling))\b)|\b(?:price of|prices of|closing price|share price|stock price|score|gold price|silver price|market price)\b""",
            RegexOption.IGNORE_CASE,
        )
        private val contextualFiller = Regex(
            """\b(?:difference|change|compared to|compared with|comparison|versus|vs|against|as of|right now)\b""",
            RegexOption.IGNORE_CASE,
        )
        private val softPrefix = Regex("""^(?:(?:the|a|an|for|of|on|at|from|between|and|in terms of)\s+)+""", RegexOption.IGNORE_CASE)
        private val softSuffix = Regex("""(?:\s+(?:the|for|of|on|at|from|between|and))+$""", RegexOption.IGNORE_CASE)
        private val bareGlue = Regex(
            """^(?:(?:the|a|an|it|that|its|this|them|those|they|same|one|of|for|of it|for it|from|between|and|on|at|in|per)\s*)+$""",
            RegexOption.IGNORE_CASE,
        )
        private val marketOnly = Regex("""^(?:in|on|at|per)\s+""", RegexOption.IGNORE_CASE)
        private val scopeStart = Regex("""\s+(?:in|on|at|per)\s+(?=\S)""", RegexOption.IGNORE_CASE)
        private val allowedTopic = Regex("""^[\p{L}\p{N}\p{Sc} .,'’()/&+_-]+$""")
        private val disallowedTopic = Regex(
            """\b(?:my|our|mine|ours|private|confidential|did i|have i|i (?:paid|bought|spent|sold))\b|@|\b(?:\d[- .()]*){7,}\b|\b(?:then|password|passcode|contact|account number|phone number|email address)\b""",
            RegexOption.IGNORE_CASE,
        )
        private val preciseTimeComparison = Regex(
            """^(?:yesterday|today|tomorrow|right now|now)(?:\s+(?:compared (?:to|with)|versus|vs|against|and)\s+(?:yesterday|today|tomorrow|right now|now))?$""",
            RegexOption.IGNORE_CASE,
        )
        private val amount = Regex("""(?<![\p{L}\p{N}])(?:\p{Sc}\s*)?\d+(?:[.,]\d+)*(?![\p{L}\p{N}])""")
        private val localArithmetic = Regex("""\b(?:between|difference|change|each|apiece|per item|times|plus|minus|divided|multiplied)\b""", RegexOption.IGNORE_CASE)
        private val whitespace = Regex("""\s+""")

        fun isPrivate(text: String): Boolean = disallowedTopic.containsMatchIn(text.replace(temporal, " "))

        fun parse(raw: String): PriceLookupIntent? {
            if (raw.length !in 1..400 || raw.any(Char::isISOControl)) return null
            val request = raw.trim().trimEnd('?', '!', '.').replace(whitespace, " ")
            val clean = request.replace(framing, "").trim()
            if (clean.isEmpty() || nonQuote.containsMatchIn(clean) || nonQuote.containsMatchIn(request)) return null
            if (localArithmetic.containsMatchIn(clean) && amount.findAll(clean.replace(temporal, " ")).take(2).count() == 2) return null
            val dates = temporal.findAll(clean).map { it.value }.distinctBy { it.lowercase() }.take(5).toList()
            val compare = comparison.containsMatchIn(clean) || dates.size > 1
            val amountReference = referenceHowMuch.matches(request) &&
                preciseTimeComparison.matches(clean.substringAfter(' ', missingDelimiterValue = ""))
            val kind = marker.find(clean)?.value?.lowercase()
            if (!amountReference &&
                (kind == null || (kind.startsWith("rate") && !rateSubject.containsMatchIn(clean)) ||
                    (dates.isEmpty() && !compare && !directive.containsMatchIn(request) &&
                        !bareQuote.matches(clean)))
            ) return null
            if (amountReference) return PriceLookupIntent(null, dates, compare)

            val undated = clean.replace(temporal, " ").replace(contextualFiller, " ").replace(whitespace, " ").trim()
            val price = label.find(undated) ?: return null
            val before = topicPiece(undated.take(price.range.first))
            val suffix = undated.substring(price.range.last + 1).trim()
            val after = if (marketOnly.containsMatchIn(suffix)) null else topicPiece(suffix)
            val together = listOfNotNull(before, after).joinToString(" ")
            val scopeMatch = scopeStart.find(together)
            val base = scopeMatch?.let { together.take(it.range.first) } ?: together
            val explicitScope = if (after == null && marketOnly.containsMatchIn(suffix)) suffix
                else scopeMatch?.let { together.substring(it.range.first).trim() }
            val subject = base.takeIf { it.isNotEmpty() && it.length <= 150 && allowedTopic.matches(it) && !isPrivate(it) }
            val scope = explicitScope?.replace(softSuffix, "")?.trim()?.takeIf { it.length <= 100 && allowedTopic.matches(it) && !isPrivate(it) }
            return PriceLookupIntent(subject, dates, compare, scope)
        }

        private fun topicPiece(text: String): String? = text.trim().trim(',').trim()
            .replace(softPrefix, "").replace(softSuffix, "").trim(' ', ',')
            .takeIf { it.isNotBlank() && !bareGlue.matches(it) }
    }
}
