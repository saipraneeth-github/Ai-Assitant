package com.example.myassistant.web

import com.example.myassistant.core.CricketQuery
import com.example.myassistant.core.Source

/** Only report a player explicitly linked to the award. Batting figures cannot establish it. */
internal object MatchAward {
    private const val role = """(?i:(?:player|man) of (?:the )?match|POTM|MOTM)"""
    private const val person = """(\p{Lu}[\p{L}’'-]+(?: \p{Lu}[\p{L}’'-]+){1,3})"""
    private val patterns = listOf(
        Regex("""\b$person (?i:was (?:named|awarded|adjudged|declared|selected as)|has been (?:named|awarded|given)|is|won|wins|received|bagged|gets|got|takes home) (?:the )?$role\b"""),
        Regex("""\b$role(?: (?i:award))?(?: (?i:goes to|went to|was awarded to|was|is)|\s*[:–—-])\s+$person\b"""),
        Regex("""\b$person\s*[,(:–—-]\s*(?i:the )?$role\b"""),
    )
    private val reject = Regex("""(?i)\b(?:who|predicted|prediction|might|should|could|would|not|if|odds|will|wasn't|never|rumour|likely)\b""")
    private val invalidName = Regex("""\b(?:The|India|Sri Lanka|Match|Award|Player|Live|Cricket|Captain|Scorecard|Highlights|ODI|IND|SL)\b""")
    private val year = Regex("""\b(?:19|20)\d\d\b""")

    fun extract(query: String, reports: List<Pair<Source, String>>): SearchResult? {
        val winners = linkedMapOf<String, MutableList<Source>>()
        val requestedYear = year.find(query)?.value
        for ((source, report) in reports) {
            val header = source.title + " " + report.take(600)
            val date = CricketQuery.dateKey(query)
            if (date != null && date != (CricketQuery.dateKey(header) ?: CricketQuery.dateKey(source.url))) continue
            if (requestedYear != null && requestedYear !in header && requestedYear !in source.url) continue
            if (!CricketQuery.teams(header).containsAll(CricketQuery.teams(query))) continue
            if (CricketQuery.odi.containsMatchIn(query) && !CricketQuery.odi.containsMatchIn(header)) continue
            if (CricketQuery.number(query)?.let { it != CricketQuery.number(header) } == true) continue
            for (sentence in SentenceSplitter.split(report.take(30_000))) {
                if (!CricketQuery.matchAward.containsMatchIn(sentence) || !LookupEvidence.relevant(query, sentence)) continue
                val line = sentence.replace(Regex("""\s+"""), " ")
                if (date != null && CricketQuery.dateKey(line)?.let { it != date } == true) continue
                if (reject.containsMatchIn(line) || '?' in line) continue
                if (requestedYear != null && year.findAll(line).any { it.value != requestedYear }) continue
                for (pattern in patterns) {
                    val name = pattern.find(line)?.groupValues?.get(1) ?: continue
                    if (invalidName.containsMatchIn(name)) continue
                    winners.getOrPut(name) { mutableListOf() }.add(source)
                    break
                }
            }
        }
        val winner = winners.entries.singleOrNull() ?: return null
        return SearchResult("${winner.key} was Player of the Match.", emptyList(), winner.value.distinctBy { it.url })
    }
}
