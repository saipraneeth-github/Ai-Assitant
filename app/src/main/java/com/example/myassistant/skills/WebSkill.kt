package com.example.myassistant.skills

import com.example.myassistant.core.AssistantMode
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.SettingsStore
import com.example.myassistant.nlu.WebQueryParser
import com.example.myassistant.web.ConnectivityChecker
import com.example.myassistant.web.GoogleHandoff
import com.example.myassistant.web.SearchCache
import com.example.myassistant.web.SearchProvider
import com.example.myassistant.web.SearchResult
import kotlinx.coroutines.flow.first

/**
 * Grounded web Q&A (T-041/T-042). Follows the mode order from ARCHITECTURE §9:
 *  - OFFLINE (or no connectivity): cached summary if present, else the offline message.
 *  - ONLINE: Gemini grounded search; on failure, offer "Open in Google?" via a Confirm.
 *  - PRIVATE: the local PrivatePipeline arrives in P5; until then, offer the Google hand-off.
 * The query is only sent to Gemini in ONLINE mode; the Google hand-off is always user-confirmed.
 */
class WebSkill(
    private val provider: SearchProvider,
    private val settings: SettingsStore,
    private val connectivity: ConnectivityChecker,
    private val cache: SearchCache,
) : Skill {
    override val id = "web"

    override fun match(utterance: Utterance): Match? {
        val query = WebQueryParser.parse(utterance.text) ?: return null
        return Match(query.score, mapOf("query" to query.query))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val query = match.slots.getValue("query")
        val mode = settings.mode.first()

        if (mode == AssistantMode.OFFLINE || !connectivity.isOnline()) {
            val cached = cache.get(query)
            return if (cached != null) toResponse(cached, cached = true) else AssistantResponse(Spoken.OFFLINE)
        }

        return when (mode) {
            AssistantMode.PRIVATE ->
                offerGoogle(ctx, query, "Private web answers aren't ready yet. Open in Google?")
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
