package com.example.myassistant.skills

import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.PriceLookupIntent
import com.example.myassistant.nlu.WebQueryParser
import com.example.myassistant.web.GoogleHandoff
import com.example.myassistant.web.PublicPageReader
import com.example.myassistant.web.SearchCache
import com.example.myassistant.web.SearchResult
import com.example.myassistant.web.SearchReadout
import com.example.myassistant.web.LookupEvidence
import com.example.myassistant.core.CricketQuery
import okhttp3.HttpUrl

internal data class LookupProvider(
    val name: String,
    val allowed: suspend () -> Boolean = { true },
    val search: suspend (String) -> SearchResult?,
)

/**
 * Web retrieval and summarization skill.
 * - Executes directly in Auto mode (never auto-cancelling on a 7-second confirmation timeout).
 * - Uses real open-web providers (+ WebView/Jina/Readability4J fetch + Gemma summarize).
 * - Uses Wikipedia ONLY when the user explicitly asks for Wikipedia.
 */
internal class WebSkill(
    private val lookupsEnabled: suspend () -> Boolean,
    private val isOnline: () -> Boolean,
    private val providers: suspend () -> List<LookupProvider>,
    private val cache: SearchCache,
    private val wikipedia: LookupProvider? = null,
    private val readPage: (suspend (HttpUrl) -> SearchResult?)? = null,
    private val privateSynthesis: (suspend (String, SearchResult) -> AssistantResponse?)? = null,
    private val requireConfirmation: suspend () -> Boolean = { true },
    private val onSearchSubmitted: (String) -> Unit = {},
    private val toolPermission: suspend () -> ToolPermission = { ToolPermission.AUTO_RUN },
    private val openBrowser: (SkillContext, String) -> Unit = { ctx, query ->
        GoogleHandoff.openInGoogle(ctx.appContext, query)
    },
    private val matchAward: (suspend (String, SearchResult) -> SearchResult?)? = null,
) : Skill {
    override val id = "web"

    /** Only an explicit destination may bypass local chat. Bare "search", news and
     * general questions still go through their existing local/live routing. */
    fun explicitCommands(): Skill = object : Skill {
        override val id = "explicit_web"

        override fun match(utterance: Utterance): Match? {
            val raw = utterance.raw.trim()
            if (utterance.origin != InputOrigin.DIRECT_USER) return null
            article.matchEntire(raw)?.let { return Match(1f, mapOf("url" to it.groupValues[1])) }
            wiki.matchEntire(raw)?.let {
                return Match(1f, mapOf("wiki" to it.groupValues[1].ifBlank { it.groupValues[2] }))
            }
            val query = explicitSearch.matchEntire(raw)?.groupValues?.get(1) ?: return null
            return Match(1f, mapOf("query" to query))
        }

        override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
            match.slots["url"]?.let { return offerPage(it) }
            val wiki = match.slots["wiki"]
            val query = (wiki ?: match.slots.getValue("query")).trim().trimEnd('?', '!').trimEnd()
            if (PriceLookupIntent.isPrivate(query)) {
                return AssistantResponse("I won't send personal details to the web. Ask for a public topic instead.")
            }
            return offer(ctx, utterance, query, wikiOnly = wiki != null,
                forceConfirmation = KnowledgeNeed.isRecentEvent(utterance.text))
        }
    }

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

    suspend fun offerLookup(ctx: SkillContext, question: Utterance, forceConfirmation: Boolean = false): AssistantResponse =
        offer(ctx, question, WebQueryParser.lookupText(question.raw), forceConfirmation = forceConfirmation)

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        if (utterance.origin != InputOrigin.DIRECT_USER) return AssistantResponse("I can look up queries you provide directly.")
        match.slots["url"]?.let { return offerPage(it) }
        match.slots["wiki"]?.let { return offer(ctx, utterance, WebQueryParser.lookupText(it), wikiOnly = true) }
        return offer(ctx, utterance, match.slots.getValue("query").trim().trimEnd('?', '!').trimEnd())
    }

    private suspend fun offer(
        ctx: SkillContext,
        utterance: Utterance,
        query: String,
        wikiOnly: Boolean = false,
        forceConfirmation: Boolean = false,
    ): AssistantResponse {
        if (utterance.origin != InputOrigin.DIRECT_USER) {
            return AssistantResponse("I can look up queries you provide directly.")
        }
        if (query.length !in 1..400 || query.any(Char::isISOControl)) {
            return AssistantResponse("Try a shorter search query.")
        }
        unavailable(query)?.let { return it }
        val available = if (wikiOnly) listOfNotNull(wikipedia) else providers()
        val provider = available.firstOrNull() ?: return offerBrowser(ctx, query)
        val confirm = forceConfirmation || needsApproval()

        val execute: suspend () -> AssistantResponse = execute@{
            if (confirm) {
                if (!provider.allowed()) {
                    AssistantResponse("That search provider is disabled. Try again.")
                } else {
                    unavailable(query)?.let { return@execute it }
                    onSearchSubmitted(query)
                    val result = provider.search(query)
                    if (result != null) {
                        present(query, result, wikiOnly)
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
            } else {
                var matchedResult: SearchResult? = null
                var anyAllowed = false
                for (candidate in available) {
                    if (!candidate.allowed()) continue
                    unavailable(query)?.let { return@execute it }
                    if (needsApproval()) return@execute offer(ctx, utterance, query, wikiOnly, forceConfirmation = true)
                    anyAllowed = true
                    onSearchSubmitted(query)
                    val result = candidate.search(query)
                    if (result != null) {
                        matchedResult = result
                        break
                    }
                }
                if (matchedResult != null) {
                    present(query, matchedResult, wikiOnly)
                } else if (!anyAllowed) {
                    AssistantResponse("That search provider is disabled. Try again.")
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

        return if (confirm) approve(provider.name, query, execute) else execute()
    }

    private suspend fun offerPage(raw: String): AssistantResponse {
        val read = readPage ?: return AssistantResponse("Page reading is unavailable.")
        return offerPage(raw, forceConfirmation = false) { url ->
            val result = read(url)
            if (result == null) AssistantResponse("I couldn't read that page. Try the final HTTPS link to a public article.")
            else toResponse(result)
        }
    }

    /** A URL supplied by the share sheet or clipboard always needs a deliberate approval. */
    suspend fun offerSharedPage(raw: String, read: suspend (HttpUrl) -> AssistantResponse): AssistantResponse =
        offerPage(raw, forceConfirmation = true, read = read)

    private suspend fun offerPage(
        raw: String,
        forceConfirmation: Boolean,
        read: suspend (HttpUrl) -> AssistantResponse,
    ): AssistantResponse {
        val url = PublicPageReader.parseUrl(raw) ?: return AssistantResponse("Paste a public HTTPS article link.")
        val address = url.toString()
        unavailable(address)?.let { return it }
        if (!forceConfirmation && !needsApproval()) return unavailable(address) ?: read(url)
        return AssistantResponse(
            spoken = "Open the page on ${url.host}?",
            display = "${url.host} will receive a request for this address:\n$address",
            pending = Confirm(onYes = { unavailable(address) ?: read(url) }),
        )
    }

    private suspend fun needsApproval(): Boolean =
        requireConfirmation() || toolPermission() == ToolPermission.ASK_FIRST

    private suspend fun unavailable(query: String): AssistantResponse? {
        if (toolPermission() == ToolPermission.DISABLED) {
            return AssistantResponse("That tool is turned off in Settings.")
        }
        val enabled = lookupsEnabled()
        if (enabled && isOnline()) return null
        val cached = cache.get(query)
        return when {
            cached != null -> toResponse(cached, cached = true, query = query)
            !enabled -> AssistantResponse("Internet lookups are turned off in Settings. Switch to Auto mode to search online.")
            else -> AssistantResponse(Spoken.OFFLINE)
        }
    }

    private fun approve(destination: String, query: String, run: suspend () -> AssistantResponse): AssistantResponse =
        AssistantResponse(
            spoken = "Search $destination for $query?",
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
            onSearchSubmitted(query)
            AssistantResponse("Opening Google Search.", origin = AnswerOrigin.WEB)
        } catch (_: android.content.ActivityNotFoundException) {
            AssistantResponse("I couldn't open a browser.")
        }
    })

    private suspend fun present(query: String, result: SearchResult, wikiOnly: Boolean): AssistantResponse {
        if (!wikiOnly && CricketQuery.asksForAward(query)) {
            val verified = matchAward?.invoke(query, result) ?: return AssistantResponse(
                "I couldn't verify the Player of the Match from these reports.",
                sources = result.sources, origin = AnswerOrigin.WEB,
            )
            cache.put(query, verified)
            return toResponse(verified, query = query)
        }
        val answer = if (wikiOnly) null else privateSynthesis?.invoke(query, result)
        // Cache the answer that was actually shown. Never re-fetch pages during offline replay.
        val ready = if (answer != null && answer.display.isNotBlank() && answer.sources.isNotEmpty() &&
            !(answer.keyPoints.isEmpty() && SearchReadout.isSourceCount(answer.display)) &&
            !(result.snippetCards && answer.display == result.summary && answer.keyPoints == result.keyPoints)
        ) {
            SearchResult(answer.display, answer.keyPoints, answer.sources)
        } else result
        if (!wikiOnly && !LookupEvidence.answersFixture(query, ready.summary)) {
            return AssistantResponse(
                "I couldn't verify that match result. Which date or tournament did you mean?",
                origin = AnswerOrigin.WEB,
            )
        }
        val checked = if (ready.snippetCards || wikiOnly) ready else
            ready.copy(keyPoints = ready.keyPoints.filter { LookupEvidence.relevant(query, it) })
        cache.put(query, checked)
        return toResponse(checked, query = query)
    }

    private fun toResponse(result: SearchResult, cached: Boolean = false, query: String = "") = AssistantResponse(
        spoken = (if (cached) "Cached result. " else "") +
            if (result.snippetCards) result.summary
            else SearchReadout.brief(result.summary, result.keyPoints, query),
        display = if (cached) "${result.summary} (cached)" else result.summary,
        keyPoints = result.keyPoints,
        sources = result.sources,
        origin = AnswerOrigin.WEB,
    )

    private companion object {
        val article = Regex("""^(?:(?:read|open|summari[sz]e)\s+(?:this\s+|the\s+)?(?:link\s+|article\s+|page\s+)?)?(https?://\S+)$""", RegexOption.IGNORE_CASE)
        val wiki = Regex("""^(?:(?:look up|find|search(?:\s+for)?)\s+(.+?)\s+on\s+wikipedia|(?:search\s+wikipedia\s+for|wikipedia)\s+(.+))$""", RegexOption.IGNORE_CASE)
        val explicitSearch = Regex("""^(?:search\s+(?:the\s+web|online)\s+for|find\s+online)\s+(.+)$""", RegexOption.IGNORE_CASE)
    }
}
