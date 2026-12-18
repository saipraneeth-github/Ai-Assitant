package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import java.time.LocalTime
import kotlinx.coroutines.CancellationException

/**
 * Instant (< 1ms) local handler for conversational greetings so simple openers like
 * "hello jarvis" or "good morning" never stall waiting 45-120s for an LLM cold load.
 */
internal class GreetingSkill(
    private val userDisplayName: suspend () -> String = { "" },
    private val assistantName: suspend () -> String = { "MyAssistant" },
    private val enabled: suspend (String) -> Boolean = { true },
) : Skill {
    override val id = "greeting"

    override fun match(utterance: Utterance): Match? {
        val clean = utterance.text
            .replace(Regex("""[.,!?]+$"""), "")
            .trim()
        if (helpRegex.matches(clean)) return Match(1f, mapOf("op" to "help"))
        if (!greetingRegex.matches(clean)) return null
        return Match(1.0f, mapOf("raw" to clean))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        if (match.slots["op"] == "help") {
            val tools = examples.filterKeys { enabled(it) }.values.toList()
            return if (tools.isEmpty()) AssistantResponse("Check Settings to enable offline tools.")
            else AssistantResponse("Offline, you can say: ${tools.joinToString(". ")}.", keyPoints = tools)
        }
        val raw = match.slots["raw"].orEmpty()
        val userName = try { userDisplayName().trim() } catch (e: CancellationException) { throw e } catch (_: Exception) { "" }
        val botName = try { assistantName().trim() } catch (e: CancellationException) { throw e } catch (_: Exception) { "" }.ifEmpty { "MyAssistant" }
        val hour = LocalTime.now().hour
        val reply = when {
            raw.contains("how are you") ->
                if (userName.isNotEmpty()) "Doing great, $userName. What can I help you with?"
                else "Doing great. What can I help you with?"
            raw.startsWith("good morning") ->
                if (userName.isNotEmpty()) "Good morning, $userName. How can I help?"
                else "Good morning. How can I help?"
            raw.startsWith("good afternoon") ->
                if (userName.isNotEmpty()) "Good afternoon, $userName. How can I help?"
                else "Good afternoon. How can I help?"
            raw.startsWith("good evening") ->
                if (userName.isNotEmpty()) "Good evening, $userName. How can I help?"
                else "Good evening. How can I help?"
            hour in 5..11 && userName.isNotEmpty() ->
                "Hello $userName, $botName is ready. What do you need?"
            userName.isNotEmpty() ->
                "Hey $userName, ready when you are."
            else ->
                "Hello! $botName is ready. What can I help with?"
        }
        return AssistantResponse(spoken = reply, display = reply)
    }

    private companion object {
        val helpRegex = Regex("""(?:help|what can you do(?: for me)?|how can you help(?: me)?|what are your capabilities)""")
        val examples = mapOf(
            "timer" to "Set a timer for five minutes",
            "note" to "Note buy milk",
            "list" to "Read my shopping list",
            "reminder" to "Remind me tomorrow at nine to call Sam",
        )
        val greetingRegex = Regex(
            """^(?:hi|hello|hellow|hey|heyy|yo|good morning|good afternoon|good evening)(?:\s+(?:there|jarvis|jarivs|myassistant|my assistant|assistant|echo|buddy|bro|friend))?(?:\s+how are you(?:\s+doing)?)?$""",
        )
    }
}
