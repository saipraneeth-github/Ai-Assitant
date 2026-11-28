package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance

/**
 * Temporary test skill (T-012): "echo hello" → speaks "hello".
 * Lets the owner verify the full voice loop before real skills are wired.
 * Remove once enough real skills exist to test with.
 */
class EchoSkill : Skill {
    override val id = "echo"

    override fun match(utterance: Utterance): Match? =
        if (utterance.text.startsWith("echo ")) {
            Match(1f, mapOf("t" to utterance.text.removePrefix("echo ")))
        } else {
            null
        }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse =
        AssistantResponse(match.slots.getValue("t"))
}
