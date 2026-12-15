package com.example.myassistant.skills

import com.example.myassistant.core.LlmEngine
import com.example.myassistant.data.PersonalMemoryStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Continual personal memory learner (`files/memory.md`).
 * 1. Instant deterministic extraction for explicit personal statements ("I live in...", "I prefer...").
 * 2. Background on-device Gemma reflection (only when Gemma is already loaded in RAM) to capture
 *    subtle personal preferences, projects, and goals that regexes miss—making the AI smarter over
 *    time without slowing down replies or leaking sensitive credentials.
 */
internal class MemoryLearner(
    private val store: PersonalMemoryStore,
    private val allowLearning: suspend () -> Boolean,
    private val llm: LlmEngine? = null,
) {

    suspend fun learnFromUserMessage(rawMessage: String): Boolean {
        val text = rawMessage.trim().replace(Regex("\\s+"), " ")
        if (text.length !in 10..260) return false
        if (text.endsWith("?")) return false
        // Explicit memory commands stay on the separately guarded PersonalMemorySkill path.
        if (!personalStatement.containsMatchIn(text) || memoryInstruction.containsMatchIn(text)) return false
        if (sensitivePattern.containsMatchIn(text) || !permitted()) return false

        val deterministic = extractFact(text)
        if (deterministic != null) {
            return store.rememberIfNew(deterministic, ::permitted)
        }

        // Only run background LLM reflection when Gemma is already loaded and the message sounds personal.
        val engine = llm ?: return false
        if (!engine.isLoaded || !personalSignal.containsMatchIn(text)) return false

        val prompt = """
            Extract AT MOST ONE short, enduring personal fact or preference about the user from this message (e.g. "Prefers concise answers", "Building an Android voice assistant", "Lives in Hyderabad").
            Ignore temporary commands, questions, passwords, or small talk.
            If there is no lasting personal fact to remember, reply with ONLY: NONE

            Message: $text
            Fact:
        """.trimIndent()
        val raw = try {
            withTimeoutOrNull(6_000L) { engine.generate(prompt, maxTokens = 40) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }?.lineSequence()?.firstOrNull()?.trim()?.trim('-', '*', '"', ' ') ?: return false
        if (raw.isBlank() || raw.equals("NONE", ignoreCase = true) || sensitivePattern.containsMatchIn(raw)) {
            return false
        }
        return store.rememberIfNew(raw, ::permitted)
    }

    private suspend fun permitted(): Boolean = try {
        allowLearning()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    private fun extractFact(text: String): String? {
        for (rule in rules) {
            val match = rule.regex.find(text) ?: continue
            val value = match.groupValues.getOrNull(1)?.trim()?.trimEnd('.', '!', ',') ?: continue
            if (value.length in 2..140) {
                return rule.format(value)
            }
        }
        return null
    }

    private data class Rule(val regex: Regex, val format: (String) -> String)

    private companion object {
        val personalStatement = Regex("""^(?:i|my)\b""", RegexOption.IGNORE_CASE)
        val memoryInstruction = Regex(
            """\b(?:remember|forget|memorize|memorise|(?:don['\u2019]?t|do not|never)(?: ever)? (?:save|store|keep|record|retain|learn|log)|off the record)\b""",
            RegexOption.IGNORE_CASE,
        )
        val sensitivePattern = Regex(
            """\b(?:password|passcode|pin|otp|cvv|card number|ssn|aadhaar|pan number|secret key|api key|verification code|security code|sign[- ]in code)\b""",
            RegexOption.IGNORE_CASE,
        )
        val personalSignal = Regex(
            """\b(?:i'm|i am|my |i work|i study|i prefer|i like|i love|i hate|i usually|i always|i never|i drive|i commute|i wake|i leave|remind me|my project|my goal|my car|my office|my home|my wife|my husband|my schedule)\b""",
            RegexOption.IGNORE_CASE,
        )

        val rules = listOf(
            Rule(Regex("""\b(?:my name is|call me)\s+([A-Za-z][A-Za-z\s.'-]{1,40})""", RegexOption.IGNORE_CASE)) {
                "User's name is $it"
            },
            Rule(Regex("""\bi (?:live|stay|am based) in\s+([^.;!?]{2,60})""", RegexOption.IGNORE_CASE)) {
                "Lives in $it"
            },
            Rule(Regex("""\bi (?:work as|am a|am an)\s+([^.;!?]{3,70})""", RegexOption.IGNORE_CASE)) {
                "Works as / is $it"
            },
            Rule(Regex("""\bmy (?:office|workplace|company) is(?:\s+(?:at|in))?\s+([^.;!?]{2,90})""", RegexOption.IGNORE_CASE)) {
                "Workplace: $it"
            },
            Rule(Regex("""\b(?:i commute by|i usually commute by)\s+([^.;!?]{2,60})""", RegexOption.IGNORE_CASE)) {
                "Commutes by $it"
            },
            Rule(Regex("""\b(?:i drive a|my car is(?: a)?)\s+([^.;!?]{2,60})""", RegexOption.IGNORE_CASE)) {
                "Drives $it"
            },
            Rule(Regex("""\bi (?:usually )?wake up at\s+([^.;!?]{2,40})""", RegexOption.IGNORE_CASE)) {
                "Usually wakes up at $it"
            },
            Rule(Regex("""\bi (?:usually )?leave for work at\s+([^.;!?]{2,40})""", RegexOption.IGNORE_CASE)) {
                "Leaves for work at $it"
            },
            Rule(Regex("""\bmy (?:wife|husband|partner|mom|mother|dad|father|boss)(?:'s)? name is\s+([A-Za-z][A-Za-z\s.'-]{1,50})""", RegexOption.IGNORE_CASE)) {
                "Family/contact note: $it"
            },
            Rule(Regex("""\bi(?:'m| am) allergic to\s+([^.;!?]{2,80})""", RegexOption.IGNORE_CASE)) {
                "Allergic to $it"
            },
            Rule(Regex("""\bi(?:'m| am) (?:preparing for|studying|learning|building|working on)\s+([^.;!?]{3,100})""", RegexOption.IGNORE_CASE)) {
                "Currently working on / preparing for $it"
            },
            Rule(Regex("""\bi (?:prefer|like|love|enjoy)\s+([^.;!?]{3,90})""", RegexOption.IGNORE_CASE)) {
                "Prefers / likes $it"
            },
            Rule(Regex("""\bi (?:don't like|dislike|hate|avoid)\s+([^.;!?]{3,90})""", RegexOption.IGNORE_CASE)) {
                "Dislikes / avoids $it"
            },
            Rule(Regex("""\bmy (?:favorite|favourite)\s+([^.;!?]{4,90})""", RegexOption.IGNORE_CASE)) {
                "Favorite $it"
            },
            Rule(Regex("""\bmy goal is(?:\s+to)?\s+([^.;!?]{4,100})""", RegexOption.IGNORE_CASE)) {
                "Goal: $it"
            },
        )
    }
}
