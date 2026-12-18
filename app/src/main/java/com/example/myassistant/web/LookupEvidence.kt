package com.example.myassistant.web

import com.example.myassistant.core.CricketQuery

/** Rank before the three-source cap, without making additional network requests. */
internal object LookupEvidence {
    private val matchup = Regex("""(?i)\b(?:vs|v/s|versus|against)\b""")
    private val sport = Regex("""(?i)\b(?:cricket|match|score|scorecard|runs|wickets|innings|toss|won|highlights|updates?)\b""")
    private val noise = Regex("""(?i)\b(?:sign in|subscribe now|accept cookies|download our app|betting odds|fantasy tips|follow us on)\b""")
    private val words = Regex("""[\p{L}\p{N}]{3,}""")
    private val filler = setOf("the", "for", "and", "from", "this", "that", "latest", "show", "what", "about", "give", "tell", "please", "check", "search", "with", "are")

    fun select(query: String, hits: List<WebHit>): List<WebHit> {
        val odi = CricketQuery.odi.containsMatchIn(query) && CricketQuery.isUpdate(query)
        val fixture = CricketQuery.isUpdate(query) || (matchup.containsMatchIn(query) && sport.containsMatchIn(query))
        val named = if (fixture) CricketQuery.teams(query) else emptyList()
        val number = CricketQuery.number(query)
        val terms = words.findAll(query.lowercase()).map { it.value }.toSet() - filler
        return hits.mapNotNull { hit ->
            val text = hit.title + " " + hit.snippet
            if (!CricketQuery.teams(text).containsAll(named)) return@mapNotNull null
            if (odi && number != null && number != CricketQuery.number(text)) return@mapNotNull null
            if (odi && !CricketQuery.odi.containsMatchIn(text)) return@mapNotNull null
            if (fixture && !relevant(query, text)) return@mapNotNull null
            if (fixture && !sport.containsMatchIn(text) && !CricketQuery.odi.containsMatchIn(text)) return@mapNotNull null
            val overlap = words.findAll(text.lowercase()).map { it.value }.toSet().intersect(terms).size
            hit to (overlap + (if (odi && CricketQuery.odi.containsMatchIn(hit.title)) 3 else 0) -
                (if (noise.containsMatchIn(text)) 4 else 0))
        }.sortedByDescending { it.second }.map { it.first }
            .distinctBy { it.url.substringBefore('#').substringBefore("?utm_").trimEnd('/').ifBlank { it.title } }
            .distinctBy { it.snippet.ifBlank { it.title }.lowercase().filter(Char::isLetterOrDigit) }
            .take(3)
    }

    fun relevant(query: String, sentence: String): Boolean {
        if (noise.containsMatchIn(sentence)) return false
        if (!CricketQuery.isUpdate(query) && !(matchup.containsMatchIn(query) && sport.containsMatchIn(query))) return true
        if (CricketQuery.odi.containsMatchIn(query) && CricketQuery.otherFormat.containsMatchIn(sentence)) return false
        val number = CricketQuery.number(query)
        if (number != null && CricketQuery.number(sentence)?.let { it != number } == true) return false
        if (CricketQuery.matchAward.containsMatchIn(query) && CricketQuery.seriesAward.containsMatchIn(sentence)) return false
        val requested = CricketQuery.teams(query)
        return requested.size < 2 || requested.containsAll(CricketQuery.teams(sentence))
    }

    fun answersFixture(query: String, text: String): Boolean {
        if (!CricketQuery.specific(query) || !CricketQuery.isUpdate(query)) return true
        if (!relevant(query, text)) return false
        if (CricketQuery.matchAward.containsMatchIn(query)) return CricketQuery.matchAward.containsMatchIn(text)
        if (Regex("""(?i)\bwho won\b""").containsMatchIn(query)) {
            return Regex("""(?i)\b(won|winner|beat|defeated|victory|abandoned|tied|no result|cancelled|washed out)\b""").containsMatchIn(text)
        }
        return true
    }
}
