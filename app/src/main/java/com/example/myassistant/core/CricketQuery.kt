package com.example.myassistant.core

/** Repair a recognizer's acronym only in a cricket question. Leave dictated content alone. */
internal object CricketQuery {
    private const val month = """(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"""
    private const val day = """(?:0?[1-9]|[12]\d|3[01])(?:st|nd|rd|th)?"""
    private val fixtureDate = Regex("""(?i)\b(?:$day $month|$month $day),? (?:19|20)\d\d\b|\b(?:19|20)\d\d-\d\d-\d\d\b""")
    private val timeReference = Regex("""(?i)\b(?:$month|today|yesterday|tomorrow|last|next|this|latest|current|(?:19|20)\d\d)\b""")

    fun dateKey(text: String): String? {
        val raw = fixtureDate.find(text)?.value?.lowercase() ?: return null
        val parts = Regex("""\d+|[a-z]{3,}""").findAll(raw).map { it.value }.toList()
        if ('-' in raw) return raw
        val monthIndex = "jan feb mar apr may jun jul aug sep oct nov dec".split(" ").indexOf(parts.first { it.first().isLetter() }.take(3)) + 1
        val dayNumber = parts.first { it.first().isDigit() }
        return "${parts.last()}-${monthIndex.toString().padStart(2, '0')}-${dayNumber.padStart(2, '0')}"
    }

    fun previousDate(previous: String, question: String): String? {
        if (timeReference.containsMatchIn(question) || otherFormat.containsMatchIn(previous) || otherFormat.containsMatchIn(question)) return null
        if (number(previous) != null && number(question) != null && number(previous) != number(question)) return null
        return fixtureDate.findAll(previous).singleOrNull()?.value
    }

    fun previousOrdinal(previous: String, question: String): String? {
        if (odi.containsMatchIn(question) || otherFormat.containsMatchIn(question) ||
            timeReference.containsMatchIn(question) || !matchAward.containsMatchIn(question)) return null
        return ordinal.findAll(previous).singleOrNull()?.value
    }

    fun asksForAward(text: String) = matchAward.containsMatchIn(text) &&
        (odi.containsMatchIn(text) || teams(text).size == 2 || specific(text) && winner.containsMatchIn(text))
    private val countries = listOf(
        "India" to "india|ind", "Sri Lanka" to "sri\\s*lanka|sl|lka", "Australia" to "australia|aus",
        "England" to "england|eng", "Pakistan" to "pakistan|pak", "South Africa" to "south africa|sa",
        "New Zealand" to "new zealand|nz", "Bangladesh" to "bangladesh|ban", "West Indies" to "west indies|wi",
        "Afghanistan" to "afghanistan|afg", "Zimbabwe" to "zimbabwe|zim", "Ireland" to "ireland|ire",
        "Netherlands" to "netherlands", "Scotland" to "scotland|sco", "Nepal" to "nepal|nep",
    ).map { (name, regex) -> name to Regex("""(?i)\b(?:$regex)\b""") }
    fun teams(text: String) = countries.mapNotNull { (name, pattern) ->
        pattern.find(text)?.let { it.range.first to name }
    }.sortedBy { it.first }.map { it.second }

    private val ordinal = Regex("""(?i)\b(first|1st|second|2nd|third|3rd|fourth|4th|fifth|5th)[ -]+(?:o[ .-]*d[ .-]*[ia]|audio|one[ -]day international)\b""")
    fun number(text: String): Int? = when (ordinal.find(text)?.groupValues?.get(1)?.lowercase()) {
        "first", "1st" -> 1
        "second", "2nd" -> 2
        "third", "3rd" -> 3
        "fourth", "4th" -> 4
        "fifth", "5th" -> 5
        else -> null
    }
    val matchAward = Regex("""(?i)\b(?:(?:man|player) of (?:the )?match|potm|motm)\b""")
    val seriesAward = Regex("""(?i)\b(?:man|player) of (?:the )?series\b""")
    private val winner = Regex("""(?i)\bwho (?:on|won|one)\b""")
    private val teamCorrection = Regex("""(?i)^(?:i (?:asked|am asking|was asking)(?: you)? about|i meant|what about|no i said)\b""")
    private val school = Regex("""(?i)\b(what is|what's|whats|show me|tell me) (the )?school (?=between|of|in|for)""")
    private val lanka = Regex("""(?i)\b(?:3|three|sree|shri|sri) lan[ck]a\b""")
    private val matchup = Regex("""(?i)\b(?:vs|v/s|versus|against)\b""")
    fun correction(text: String) = teamCorrection.containsMatchIn(text) && teams(text).size == 2 &&
        Regex("""(?i)\b(series|cricket|match|odi)\b""").containsMatchIn(text)
    fun specific(text: String) = number(text) != null || matchAward.containsMatchIn(text)
    fun ambiguous(text: String) = number(text) != null && Regex("""(?i)\baudio\b""").containsMatchIn(text) &&
        (winner.containsMatchIn(text) || lanka.containsMatchIn(text) || matchup.containsMatchIn(text))
    private val acronym = Regex("""(?i)\bo[ .-]*d[ .-]*[ai]\b\.?""")
    private val cricket = Regex("""(?i)\b(cricket|wickets?|innings|runs?|batting|bowling|toss|match(?:es)?|score(?:s|card)?|one day international|odi series|oda series|oda (?:live )?(?:updates?|highlights))\b""")
    private val preserve = Regex("""(?i)\b(note|remember|send|message|text|call|write|translate|repeat|spell|dictate|email|remind|draft|meaning|definition|aid|assistance)\b|["“”]|https?://""")
    private val update = Regex("""(?i)\b(updates?|latest|live|scores?|scorecard|highlights|result[s]?|fixtures?|schedule|today|yesterday|match(?:es)?|toss|playing xi|who won|vs|versus)\b""")
    private val shortFormat = Regex("""(?i)^(?:(?:i (?:said|meant)|what about|only|the) )?o[ .-]*d[ .-]*[ai](?: (?:one|match|only|score|updates?))?$""")
    val odi = Regex("""(?i)\b(?:o[ .-]*d[ .-]*is?|one[ -]day internationals?)\b""")
    val otherFormat = Regex("""(?i)\b(?:t[ -]?20i?s?|test (?:series|matches?|cricket)|ipl)\b""")

    fun voice(text: String): String {
        if (preserve.containsMatchIn(text)) return text
        val numbered = number(text) != null
        val sports = cricket.containsMatchIn(text) || matchup.containsMatchIn(text) ||
            (numbered && winner.containsMatchIn(text))
        if (!sports) return text
        var result = text.replace(lanka, "Sri Lanka")
        val pair = teams(result).size == 2
        if (pair && matchup.containsMatchIn(result)) {
            result = result.replace(school) { it.groupValues[1] + " the score " }
        }
        if (numbered && (pair || matchAward.containsMatchIn(result))) {
            result = result.replace(ordinal) { it.groupValues[1] + " ODI" }
        }
        if (acronym.containsMatchIn(result) && (pair || cricket.containsMatchIn(result) || numbered)) {
            result = acronym.replace(result, "ODI")
        }
        if (odi.containsMatchIn(result) || matchAward.containsMatchIn(result) || (pair && cricket.containsMatchIn(result))) {
            result = winner.replace(result) { if (it.value.first().isUpperCase()) "Who won" else "who won" }
                .replace(Regex("""\?\s+(?=[\p{L}])"""), " ")
        }
        return result
    }

    fun isUpdate(text: String) = (odi.containsMatchIn(text) && (update.containsMatchIn(text) || number(text) != null)) ||
        (matchup.containsMatchIn(text) && Regex("""(?i)\b(series|score|winner|who won)\b""").containsMatchIn(text) && teams(text).size == 2) ||
        matchAward.containsMatchIn(text) && (winner.containsMatchIn(text) || matchup.containsMatchIn(text) ||
            text.startsWith("who was ", ignoreCase = true)) ||
        correction(text) || ambiguous(text)
    fun isFormatReply(text: String) = shortFormat.matches(text)
}
