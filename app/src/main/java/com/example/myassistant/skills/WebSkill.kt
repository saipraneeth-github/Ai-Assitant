package com.example.myassistant.skills

import com.example.myassistant.core.AssistantMode
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Source
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.SettingsStore
import com.example.myassistant.nlu.WebQueryParser
import com.example.myassistant.web.ConnectivityChecker
import com.example.myassistant.web.GoogleHandoff
import com.example.myassistant.web.PrivateSearchProvider
import com.example.myassistant.web.SearchCache
import com.example.myassistant.web.SearchProvider
import com.example.myassistant.web.SearchResult
import kotlinx.coroutines.flow.first

/**
 * Grounded web Q&A (T-041/T-042). Follows the mode order from ARCHITECTURE §9:
 *  - OFFLINE (or no connectivity): cached summary if present, else the offline message.
 *  - ONLINE: Gemini grounded search; on failure, offer "Open in Google?" via a Confirm.
 *  - PRIVATE: source links from the configured search provider, with a Google handoff as fallback.
 * The query is only sent to Gemini in ONLINE mode; the Google hand-off is always user-confirmed.
 */
class WebSkill(
    private val provider: SearchProvider,
    private val settings: SettingsStore,
    private val connectivity: ConnectivityChecker,
    private val cache: SearchCache,
    private val privateSearch: PrivateSearchProvider? = null,
) : Skill {
    override val id = "web"

    override fun match(utterance: Utterance): Match? {
        val query = WebQueryParser.parse(utterance.text) ?: return null
        return Match(query.score, mapOf("query" to query.query))
    }

    suspend fun offerLookup(ctx: SkillContext, question: Utterance): AssistantResponse {
        if (settings.mode.first() == AssistantMode.OFFLINE) {
            return AssistantResponse("I don't have enough reliable information offline. Enable a web mode to look it up.")
        }
        return AssistantResponse("I need current or verified information. Search the web for this?", pending = Confirm(onYes = {
            run(ctx, question, Match(1f, mapOf("query" to question.raw.trim())))
        }))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val query = match.slots.getValue("query")
        val mode = settings.mode.first()

        if (mode == AssistantMode.OFFLINE || !connectivity.isOnline()) {
            val cached = cache.get(query)
            return if (cached != null) toResponse(cached, cached = true) else AssistantResponse(Spoken.OFFLINE)
        }

        return when (mode) {
            AssistantMode.PRIVATE -> {
                val hits = privateSearch?.search(query).orEmpty().take(3)
                if (hits.isEmpty()) offerGoogle(ctx, query, "I couldn't get private search results. Open in Google?")
                else AssistantResponse(
                    spoken = "I found ${hits.size} sources for that search.",
                    display = hits.joinToString("\n\n") { hit -> "${hit.title}\n${hit.snippet}".trimEnd() },
                    sources = hits.map { Source(it.title, it.url) },
                )
            }
            else -> {   // ONLINE
                val result = provider.search(query)
                if (result != null) {
                    cache.put(query, result)
                    toResponse(result)
                } else {
                    offerGoogle(ctx, query, "I couldn't get a web answer. Open in Google?")
                }
            }
        }
    }

    private fun offerGoogle(ctx: SkillContext, query: String, prompt: String): AssistantResponse =
        AssistantResponse(
            spoken = prompt,
            pending = Confirm(onYes = {
                GoogleHandoff.openInGoogle(ctx.appContext, query)
                AssistantResponse("Opening Google.")
            }),
        )

    private fun toResponse(result: SearchResult, cached: Boolean = false): AssistantResponse =
        AssistantResponse(
            spoken = if (cached) "${result.summary} (cached)" else result.summary,
            display = result.summary,
            keyPoints = result.keyPoints,
            sources = result.sources,
        )
}
