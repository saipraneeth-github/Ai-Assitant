package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.WebQueryParser
import com.example.myassistant.web.GoogleHandoff
import com.example.myassistant.web.PublicPageReader
import com.example.myassistant.web.SearchCache
import com.example.myassistant.web.SearchResult
import okhttp3.HttpUrl

internal data class LookupProvider(
    val name: String,
    val allowed: suspend () -> Boolean = { true },
    val search: suspend (String) -> SearchResult?,
)

/** Creates a consent prompt. Only an approved prompt can call its bound destination. */
internal class WebSkill(
    private val lookupsEnabled: suspend () -> Boolean,
    private val isOnline: () -> Boolean,
    private val providers: suspend () -> List<LookupProvider>,
    private val cache: SearchCache,
    private val wikipedia: LookupProvider? = null,
    private val readPage: (suspend (HttpUrl) -> SearchResult?)? = null,
    private val privateSynthesis: (suspend (String, SearchResult) -> AssistantResponse?)? = null,
    private val openBrowser: (SkillContext, String) -> Unit = { ctx, query ->
        GoogleHandoff.openInGoogle(ctx.appContext, query)
    },
) : Skill {
    override val id = "web"

    override fun match(utterance: Utterance): Match? {
        val raw = utterance.raw.trim()
        article.matchEntire(raw)?.let { return Match(1f, mapOf("url" to it.groupValues[1])) }
        wiki.matchEntire(raw)?.let {
            val query = it.groupValues[1].ifBlank { it.groupValues[2] }
            return Match(1f, mapOf("wiki" to query))
        }
        val query = WebQueryParser.parse(utterance.raw) ?: return null
        return Match(query.score, mapOf("query" to query.query))
    }

    suspend fun offerLookup(ctx: SkillContext, question: Utterance): AssistantResponse =
        offer(ctx, question, WebQueryParser.lookupText(question.raw))

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        if (utterance.origin != InputOrigin.DIRECT_USER) return AssistantResponse("I can look up queries you provide directly.")
        match.slots["url"]?.let { return offerPage(it) }
        match.slots["wiki"]?.let { return offer(ctx, utterance, WebQueryParser.lookupText(it), wikiOnly = true) }
        return offer(ctx, utterance, match.slots.getValue("query").trim().trimEnd('?', '!').trimEnd())
    }

    private suspend fun offer(ctx: SkillContext, utterance: Utterance, query: String, wikiOnly: Boolean = false): AssistantResponse {
        if (utterance.origin != InputOrigin.DIRECT_USER) {
            return AssistantResponse("I can look up queries you provide directly.")
        }
        if (query.length !in 1..400 || query.any(Char::isISOControl)) {
            return AssistantResponse("Try a shorter search query.")
        }
        unavailable(query)?.let { return it }
        val provider = if (wikiOnly) wikipedia else providers().firstOrNull() ?: wikipedia?.takeUnless {
            timeSensitive.containsMatchIn(query)
        }
        if (provider == null) return offerBrowser(ctx, query)
        return approve(provider.name, query) {
            if (!provider.allowed()) return@approve AssistantResponse("That provider has been disabled. Try the lookup again.")
            val result = provider.search(query)
            if (result != null) {
                cache.put(query, result)
                if (!wikiOnly) privateSynthesis?.invoke(query, result) ?: toResponse(result)
                else toResponse(result)
            } else if (wikiOnly) {
                AssistantResponse("Wikipedia didn't return a readable result. Try the topic's full name.")
            } else {
                AssistantResponse(
                    spoken = "I couldn't get results from ${provider.name}. Open Google Search in your browser?",
                    display = browserDisclosure(query),
                    pending = browserConfirmation(ctx, query),
                )
            }
        }
    }

    private suspend fun offerPage(raw: String): AssistantResponse {
        val url = PublicPageReader.parseUrl(raw) ?: return AssistantResponse("Paste a public HTTPS article link.")
        val read = readPage ?: return AssistantResponse("Page reading is unavailable.")
        return unavailable(url.toString()) ?: approve(url.host, url.toString()) {
            val result = read(url)
            if (result == null) AssistantResponse("I couldn't read that page. Try the final HTTPS link to a public article.")
            else toResponse(result)
        }
    }

    private suspend fun unavailable(query: String): AssistantResponse? {
        val enabled = lookupsEnabled()
        if (enabled && isOnline()) return null
        val cached = cache.get(query)
        return when {
            cached != null -> toResponse(cached, cached = true)
            !enabled -> AssistantResponse("Internet lookups are off. Choose Private or Online to check online.")
            else -> AssistantResponse(Spoken.OFFLINE)
        }
    }

    private fun approve(destination: String, query: String, run: suspend () -> AssistantResponse): AssistantResponse =
        AssistantResponse(
            spoken = "Send this query to $destination? $query",
            display = "$destination will receive this query:\n$query",
            pending = Confirm(onYes = { unavailable(query) ?: run() }),
        )

    private fun offerBrowser(ctx: SkillContext, query: String) = AssistantResponse(
        spoken = "Open Google Search in your browser for $query?",
        display = browserDisclosure(query),
        pending = browserConfirmation(ctx, query),
    )

    private fun browserDisclosure(query: String) = "Google Search in your browser will receive this query:\n$query"

    private fun browserConfirmation(ctx: SkillContext, query: String) = Confirm(onYes = {
        unavailable(query) ?: try {
            openBrowser(ctx, query)
            AssistantResponse("Opening Google Search.", origin = AnswerOrigin.WEB)
        } catch (_: android.content.ActivityNotFoundException) {
            AssistantResponse("I couldn't open a browser.")
        }
    })

    private fun toResponse(result: SearchResult, cached: Boolean = false) = AssistantResponse(
        spoken = if (cached) "${result.summary} (cached)" else result.summary,
        display = if (cached) "${result.summary} (cached)" else result.summary,
        keyPoints = result.keyPoints,
        sources = result.sources,
        origin = AnswerOrigin.WEB,
    )

    private companion object {
        val article = Regex("""^(?:(?:read|open|summari[sz]e)\s+(?:this\s+|the\s+)?(?:link\s+|article\s+|page\s+)?)?(https?://\S+)$""", RegexOption.IGNORE_CASE)
        val wiki = Regex("""^(?:search\s+wikipedia\s+for|(?:look up|find|search(?:\s+for)?)\s+(.+?)\s+on\s+wikipedia|wikipedia)\s*(.*)$""", RegexOption.IGNORE_CASE)
        val timeSensitive = Regex("""\b(?:news|latest|today|tonight|live|currently|current|score|forecast|weather|stock price|exchange rate|right now|near me|opening hours)\b""", RegexOption.IGNORE_CASE)
    }
}
