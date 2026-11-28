package com.example.myassistant.core

interface Skill {
    val id: String

    /** Pure function: no Android calls. Return null if this skill does not handle the utterance. */
    fun match(utterance: Utterance): Match?

    /** Does the work. Return a friendly response on failure; throw PermissionNeeded if a permission is missing. */
    suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse
}
