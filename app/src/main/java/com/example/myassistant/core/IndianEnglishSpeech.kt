package com.example.myassistant.core

/** Post-decoder vocabulary for Indian English questions. No audio or transcript storage. */
internal class IndianEnglishSpeech {
    private val question = Regex("""(?i)^(?:(?:hey|hi|hello) jarvis[, ]+)?(?:what|who|when|how|why|where|which|explain|tell me|check|show me|is there|can you explain)\b""")
    private val protected = Regex("""(?i)["“”]|https?://|@|\b(call|sms|send|write|note|repeat|translate|spell|dictate|email|message|remind|remember|contact|password|otp|transfer|pay|set|cancel|delete|open|play|alarm|timer)\b""")
    private val quantity = """\b(\d+(?:\.\d+)?|one|two|three|four|five|six|seven|eight|nine|ten|twenty|fifty|hundred)\s+"""
    private val amounts = Regex("""(?i)$quantity(lacks?|lac|lakhs?|crows?|crores?)\b(?=\s+(?:indian )?(?:rupees?|inr)\b)""")
    // Accept common Whisper homophones only in a currency conversion with an explicit unit.
    private val rupeesFirst = Regex(
        """(?i)\b((?:rupees?|inr)\s+(?:(?:are|is|there|equal|equivalent|to|in|for|per|make|equals)\s+){0,5})""" +
            quantity + """(lacs?|lacks?|lakhs?|locks?|lucks?|larks?|laks?|laakh|black|crows?|crores?)\b(?=[?!. ]*$)""",
    )
    private val acronym = Regex("""(?i)\b(u[ .-]+p[ .-]+i|i[ .-]+p[ .-]+l|i[ .-]+r[ .-]+c[ .-]+t[ .-]+c|g[ .-]+s[ .-]+t|i[ .-]+s[ .-]+r[ .-]+o)\b""")
    private val locations = Regex("""(?i)\b(weather|temperature|forecast|rain|traffic|time) (in|at|for) (bang lore|bengal uru|hyder abad|vishaka patnam|new deli|mumbai city)\b""")
    private val cities = mapOf("bang lore" to "Bangalore", "bengal uru" to "Bengaluru", "hyder abad" to "Hyderabad",
        "vishaka patnam" to "Visakhapatnam", "new deli" to "New Delhi", "mumbai city" to "Mumbai")

    // Learn only a single substitution from this finite vocabulary, scoped to the same neighbouring
    // words. Keeping indices instead of user-entered text prevents learning an arbitrary command.
    private val choices = mapOf("propose" to "prepone", "lacks" to "lakh", "lack" to "lakh", "crow" to "crore",
        "crows" to "crores", "deli" to "Delhi", "poona" to "Pune",
        "school" to "score", "banglore" to "Bangalore", "roopees" to "rupees")
    private val anchors = setOf("of", "in", "for", "the", "new", "rupees", "india", "match", "today",
        "weather", "runs", "between", "crore", "lakh", "one", "two", "three", "five", "ten")
    private val learned = mutableSetOf<Pattern>()
    private data class Pattern(val word: String, val before: String, val after: String)
    private val word = Regex("""[\p{L}\p{N}]+""")
    private fun eligible(text: String) = text.length in 5..250 && question.containsMatchIn(text) && !protected.containsMatchIn(text)
    private fun pattern(words: List<String>, i: Int): Pattern? {
        if (words[i] !in choices) return null
        if (words[i] == "propose") {
            // Both verbs are legitimate. Require an explicit edit of the same definition question.
            return if (words == listOf("what", "does", "it", "mean", "to", "propose", "a", "meeting"))
                Pattern("propose", "to", "meeting") else null
        }
        val left = words.getOrNull(i - 1).orEmpty()
        val right = words.getOrNull(i + 1).orEmpty()
        if (left !in anchors || right !in anchors) return null
        return Pattern(words[i], left, right)
    }

    @Synchronized fun learn(before: String, edited: String) {
        if (!eligible(before) || !eligible(edited)) return
        val a = word.findAll(before.lowercase()).map { it.value }.toList()
        val b = word.findAll(edited.lowercase()).map { it.value }.toList()
        if (a.size != b.size) return
        val i = a.indices.singleOrNull { a[it] != b[it] } ?: return
        if (choices[a[i]]?.lowercase() != b[i]) return
        pattern(a, i)?.let { learned += it }
    }

    @Synchronized fun clear() = learned.clear()

    @Synchronized fun repair(raw: String): String {
        if (!eligible(raw)) return raw
        val words = word.findAll(raw).map { it.value.lowercase() }.toList()
        var i = 0
        val adapted = if (learned.isEmpty()) raw else word.replace(raw) { hit ->
            val key = pattern(words, i++)
            if (key != null && key in learned) choices.getValue(key.word) else hit.value
        }
        return adapted.replace(rupeesFirst) {
            it.groupValues[1] + it.groupValues[2] + if (it.groupValues[3].startsWith("c", true)) " crore" else " lakh"
        }.replace(amounts) {
            it.groupValues[1] + if (it.groupValues[2].startsWith("c", true)) " crore" else " lakh"
        }.replace(acronym) { it.value.filter(Char::isLetter).uppercase() }
            .replace(locations) { it.groupValues[1] + " " + it.groupValues[2] + " " + cities.getValue(it.groupValues[3].lowercase()) }
    }
}
