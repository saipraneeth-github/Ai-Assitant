package com.example.myassistant.skills

import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Source
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.web.PrivateSearchProvider
import com.example.myassistant.web.WebHit
import java.net.URI
import kotlinx.coroutines.CancellationException

/** One configured search index, not a browser, page reader, or account integration. */
internal data class ResearchIndex(val name: String, val provider: PrivateSearchProvider)

/** Explicit consent is required even in Auto. Only this turn's topic leaves the device. */
internal class ResearchSkill(
    private val lookupsEnabled: suspend () -> Boolean,
    private val isOnline: () -> Boolean,
    private val indexes: () -> List<ResearchIndex>,
    private val webPermission: suspend () -> ToolPermission,
) : Skill {
    override val id = "research"

    override fun match(utterance: Utterance): Match? {
        val input = utterance.raw.trim()
        val prefix = command.find(input) ?: return null
        return Match(1f, mapOf("topic" to input.substring(prefix.range.last + 1).trim(' ')))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        if (utterance.origin != InputOrigin.DIRECT_USER || this.match(utterance) != match) {
            return AssistantResponse("Type Research: followed by a public topic to search.")
        }
        val topic = match.slots.getValue("topic")
        if (topic.length !in 1..320 || !plainTopic.matches(topic) || operators.containsMatchIn(topic)) {
            return AssistantResponse("Type Research: followed by a short public topic, without URLs or search operators.")
        }
        unavailable()?.let { return it }

        // The index list is constructed from local provider configuration; it does not make requests.
        val index = indexes().firstOrNull() ?: return AssistantResponse(
            "Research needs a configured Brave Search or Google Programmable Search API. It won't open a browser instead.",
        )
        val query = "($topic) (site:github.com OR site:reddit.com)"
        return AssistantResponse(
            spoken = "Send this Research query to ${index.name}?",
            display = "${index.name} will receive exactly this query:\n$query\nUse a public topic, without private details.",
            pending = Confirm(onYes = run@{
                unavailable()?.let { return@run it }
                if (indexes().none { it === index }) {
                    return@run AssistantResponse("That Research index is no longer available. Type a new request to choose again.")
                }
                val hits = try {
                    index.provider.search(query)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
                toResponse(hits)
            }).forRoutineStep { declined -> declined },
        )
    }

    private suspend fun unavailable(): AssistantResponse? = when {
        webPermission() == ToolPermission.DISABLED -> AssistantResponse("Web lookup is turned off in tool settings.")
        !lookupsEnabled() -> AssistantResponse("Internet lookups are turned off. Research only works online.")
        !isOnline() -> AssistantResponse(Spoken.OFFLINE)
        else -> null
    }

    private fun toResponse(hits: List<WebHit>): AssistantResponse {
        // Keep index text out of TTS, model context, and follow-ups. Only visible source chips use titles.
        val sources = hits.asSequence().mapNotNull(ResearchLinks::source)
            .distinctBy { it.first }.take(5).map { it.second }.toList()
        val message = if (sources.isEmpty()) {
            "The search index didn't return eligible GitHub or Reddit links. It may be unavailable or have no matches."
        } else {
            "I found ${sources.size} indexed links. I didn't open the pages, so dates, comments, and claims aren't independently verified."
        }
        return AssistantResponse(message, sources = sources, origin = AnswerOrigin.WEB)
    }

    private companion object {
        val command = Regex("""^research(?: *: *| +|$)""", RegexOption.IGNORE_CASE)
        val plainTopic = Regex("""[\p{L}\p{M}\p{N} _.,'?!/+&#-]+""")
        val operators = Regex("""\b(?:OR|AND|NOT|NEAR)\b""")
    }
}

/** Accept only stable public-shaped HTTPS links; discard tracking and navigation fragments. */
private object ResearchLinks {
    private val githubRepo = Regex("""[A-Za-z0-9_.-]{1,100}""")
    private val githubOwner = Regex("""[A-Za-z0-9-]{1,39}""")
    private val pathPart = Regex("""[A-Za-z0-9_.+@-]{1,140}""")
    private val issue = Regex("""[1-9][0-9]{0,11}""")
    private val readme = Regex("""README(?:[._-][A-Za-z0-9]{1,12}){0,3}""", RegexOption.IGNORE_CASE)
    private val subreddit = Regex("""[A-Za-z0-9_]{2,30}""")
    private val postId = Regex("""[A-Za-z0-9]{3,15}""")
    private val hiddenChars = Regex("""[\p{C}\p{Zl}\p{Zp}]""")
    private val whitespace = Regex("""\s+""")
    private val githubReserved = setOf(
        "about", "account", "apps", "blog", "codespaces", "collections", "contact", "dashboard",
        "enterprise", "events", "explore", "features", "github-copilot", "issues", "join", "login",
        "logout", "marketplace", "new", "notifications", "orgs", "pricing", "pulls", "search",
        "security", "session", "settings", "site", "sponsors", "topics", "trending", "users",
    )

    fun source(hit: WebHit): Pair<String, Source>? {
        if (hit.url.length !in 1..2048) return null
        val url = try {
            URI(hit.url)
        } catch (_: java.net.URISyntaxException) {
            return null
        }
        if (!url.scheme.equals("https", true) || url.rawUserInfo != null || url.port !in setOf(-1, 443)) return null
        val path = url.rawPath?.removePrefix("/")?.removeSuffix("/") ?: return null
        val parts = path.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." || !pathPart.matches(it) }) return null
        val host = url.host?.lowercase() ?: return null
        val (label, cleanUrl, key) = when (host) {
            "github.com", "www.github.com" -> {
                val kind = githubKind(parts) ?: return null
                val canonical = parts.take(2).map(String::lowercase) + parts.drop(2)
                val clean = "https://github.com/${canonical.joinToString("/")}"
                Triple(kind, clean, clean)
            }
            "reddit.com", "www.reddit.com", "old.reddit.com" -> {
                if (parts.size !in 4..5 || parts[0] != "r" || parts[2] != "comments" ||
                    !subreddit.matches(parts[1]) || !postId.matches(parts[3])
                ) return null
                val base = "https://www.reddit.com/r/${parts[1].lowercase()}/comments/${parts[3].lowercase()}"
                Triple("Reddit thread", if (parts.size == 5) "$base/${parts.last()}" else base, base)
            }
            else -> return null
        }
        val title = hit.title.take(512).replace(hiddenChars, " ").replace(whitespace, " ").trim().take(140)
        val evidence = "$label · indexed"
        return key to Source(if (title.isBlank()) evidence else "$evidence: $title", cleanUrl)
    }

    private fun githubKind(parts: List<String>): String? {
        if (parts.size < 2 || !githubOwner.matches(parts[0]) || !githubRepo.matches(parts[1]) ||
            parts[0].lowercase() in githubReserved
        ) return null
        return when {
            parts.size == 2 -> "GitHub repository"
            parts[2] == "issues" && (parts.size == 3 || parts.size == 4 && issue.matches(parts[3])) -> "GitHub issues"
            parts[2] == "releases" && (parts.size == 3 || parts.size >= 5 && parts[3] == "tag") -> "GitHub releases"
            parts[2] == "blob" && parts.size >= 5 && readme.matches(parts.last()) -> "GitHub README"
            else -> null
        }
    }
}
