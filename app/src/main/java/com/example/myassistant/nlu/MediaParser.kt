package com.example.myassistant.nlu

enum class MediaAction { NEXT, PREVIOUS, PAUSE, STOP, RESUME, PLAY, SEARCH }

data class MediaCommand(val action: MediaAction, val query: String = "", val appName: String = "")

object MediaParser {
    private val next = Regex(
        """(?:(?:play|go to|skip to)\s+(?:the\s+)?next(?:\s+(?:song|track|music))?|change\s+(?:the\s+)?(?:song|track)|skip(?:\s+(?:the\s+|this\s+)?(?:song|track))?|next(?:\s+(?:song|track))?)""",
        RegexOption.IGNORE_CASE,
    )
    private val previous = Regex(
        """(?:(?:play|go to|back to)\s+(?:the\s+)?(?:previous|last)(?:\s+(?:song|track|music))?|(?:previous|last)\s+(?:song|track)|go back\s+(?:a|one)\s+(?:song|track)|previous)""",
        RegexOption.IGNORE_CASE,
    )
    private val pause = Regex("""pause(?:\s+(?:the\s+|this\s+|my\s+)?(?:music|playback|song|track|audio|player))?""", RegexOption.IGNORE_CASE)
    private val stop = Regex("""s?top(?:\s+(?:the\s+|this\s+|my\s+)?(?:music|playback|song|track|audio|player|playing))""", RegexOption.IGNORE_CASE)
    private val resume = Regex("""(?:resume(?:\s+(?:the\s+)?(?:music|playback|song|track))?|continue(?:\s+(?:the\s+)?(?:music|song|playback))?)""", RegexOption.IGNORE_CASE)
    private val anyMusic = Regex("""(?:(?:some|the|any|a)\s+)?(?:music|songs?|tracks?|something)""", RegexOption.IGNORE_CASE)
    private val politePrefix = Regex("""^(?:(?:please|could you|can you|would you) )+""", RegexOption.IGNORE_CASE)
    // Scope "start" / "turn on" to explicit media phrases so "turn on flashlight" and "start my commute" still reach Device/Routine skills.
    private val play = Regex("""(?:(?:play|put on|start playing)(?: (.+))?|(?:start|turn on) ((?:(?:some|the|any|a)\s+)?(?:music|songs?|tracks?|audio|playlist|radio|something)(?: .+)?))""", RegexOption.IGNORE_CASE)
    private val namedApp = Regex("""(.+?) (?:in app (.+)|(?:on|in) (Spotify|YouTube Music|Apple Music|Amazon Music|Deezer|Tidal))""", RegexOption.IGNORE_CASE)
    private val openAndPlay = Regex("""(?:open|launch) (?:the app )?(.+?) (?:and (?:then )?|then )play(?: (.+))?""", RegexOption.IGNORE_CASE)
    private val songPrefix = Regex("""^(?:the )?(?:song|track)(?: called| named)? (?=\S)""", RegexOption.IGNORE_CASE)

    internal fun isAppHandoff(text: String): Boolean = openAndPlay.matches(clean(text))

    private fun clean(text: String): String = text.trim().trimEnd('?', '!', '.').trim()
        .replace(Regex("""\s+"""), " ").replaceFirst(politePrefix, "")

    fun parse(text: String): MediaCommand? {
        val command = clean(text)
        openAndPlay.matchEntire(command)?.let {
            val query = it.groupValues[2].replaceFirst(songPrefix, "")
            val app = it.groupValues[1]
            return if (query.isEmpty() || anyMusic.matches(query)) MediaCommand(MediaAction.PLAY, appName = app)
            else MediaCommand(MediaAction.SEARCH, query, app)
        }
        return when {
            next.matches(command) -> MediaCommand(MediaAction.NEXT)
            previous.matches(command) -> MediaCommand(MediaAction.PREVIOUS)
            pause.matches(command) -> MediaCommand(MediaAction.PAUSE)
            stop.matches(command) -> MediaCommand(MediaAction.STOP)
            resume.matches(command) -> MediaCommand(MediaAction.RESUME)
            else -> {
                val playMatch = play.matchEntire(command) ?: return null
                val query = playMatch.groupValues[1].ifEmpty { playMatch.groupValues[2] }
                val target = namedApp.matchEntire(query)
                val content = (target?.groupValues?.get(1) ?: query).replaceFirst(songPrefix, "")
                val app = target?.let { it.groupValues[2].ifEmpty { it.groupValues[3] } }.orEmpty()
                if (anyMusic.matches(content)) MediaCommand(MediaAction.PLAY, appName = app)
                else MediaCommand(MediaAction.SEARCH, content, app)
            }
        }
    }
}
