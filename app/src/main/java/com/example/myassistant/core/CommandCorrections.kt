package com.example.myassistant.core

/** Explicit, exact-phrase corrections. Storage is local and each replay requires approval. */
class CommandCorrections(
    private val load: suspend () -> Map<String, String>,
    private val update: suspend (String, String?) -> Boolean,
) {
    suspend fun handle(
        input: Utterance,
        execute: suspend (Utterance) -> AssistantResponse,
    ): AssistantResponse? {
        if (input.origin != InputOrigin.DIRECT_USER) return null
        val text = input.raw.trim()
        if (text.equals("list command corrections", true)) {
            val entries = load()
            return AssistantResponse(if (entries.isEmpty()) "No command corrections saved."
                else entries.entries.joinToString("\n") { "${it.key} means ${it.value}" })
        }
        if (text.startsWith("forget command phrase ", true)) {
            val key = normalize(text.substring("forget command phrase ".length))
            return AssistantResponse(if (update(key, null)) "Command correction removed." else "No matching correction.")
        }
        if (text.startsWith("when I say ", true)) {
            val match = definition.matchEntire(text) ?: return AssistantResponse("Say when I say a phrase, I mean a command.")
            val key = normalize(match.groupValues[1])
            val target = match.groupValues[2].trim()
            if (key.isBlank() || key == normalize(target) || YesNo.isStandaloneReply(Utterance(key).text)) {
                return AssistantResponse("Choose a different command phrase.")
            }
            return AssistantResponse("Save the phrase $key to mean $target?", pending = Confirm(onYes = {
                AssistantResponse(if (update(key, target)) "Command correction saved." else "Correction storage is full.")
            }))
        }
        val target = load()[normalize(text)] ?: return null
        return AssistantResponse("Use your saved command, $target?", pending = Confirm(onYes = {
            execute(Utterance(target, input.origin))
        }))
    }

    private fun normalize(value: String) = value.trim().lowercase().replace(Regex("\\s+"), " ")
    private val definition = Regex("""when i say (.{1,80}?),? i mean (.{1,240})""", RegexOption.IGNORE_CASE)
}
