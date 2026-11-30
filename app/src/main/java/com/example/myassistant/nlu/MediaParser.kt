package com.example.myassistant.nlu

enum class MediaAction { NEXT, PREVIOUS, PAUSE, RESUME, SEARCH }

data class MediaCommand(val action: MediaAction, val query: String = "", val appName: String = "")

object MediaParser {
    private val next = Regex(
        """(?:change (?:the )?(?:song|track)|skip(?: (?:the |this )?(?:song|track))?|(?:skip to the )?next (?:song|track))""",
        RegexOption.IGNORE_CASE,
    )
    private val previous = Regex("""(?:previous (?:song|track)|go back (?:a|one) (?:song|track))""", RegexOption.IGNORE_CASE)
    private val pause = Regex("""pause(?: (?:the )?(?:music|playback|song))?""", RegexOption.IGNORE_CASE)
    private val resume = Regex("""(?:resume(?: (?:the )?(?:music|playback|song))?|(?:continue|play) (?:the )?music)""", RegexOption.IGNORE_CASE)
    private val play = Regex("""play(?: (.+))?""", RegexOption.IGNORE_CASE)
    private val namedApp = Regex("""(.+?) (?:in app (.+)|(?:on|in) (Spotify|YouTube Music|Apple Music|Amazon Music|Deezer|Tidal))""", RegexOption.IGNORE_CASE)

    fun parse(text: String): MediaCommand? {
        val command = text.trim().trimEnd('?', '!', '.').trim().replace(Regex("""\s+"""), " ")
        return when {
            next.matches(command) -> MediaCommand(MediaAction.NEXT)
            previous.matches(command) -> MediaCommand(MediaAction.PREVIOUS)
            pause.matches(command) -> MediaCommand(MediaAction.PAUSE)
            resume.matches(command) -> MediaCommand(MediaAction.RESUME)
            else -> {
                val query = play.matchEntire(command)?.groupValues?.get(1) ?: return null
                val target = namedApp.matchEntire(query) ?: return MediaCommand(MediaAction.SEARCH, query)
                val app = target.groupValues[2].ifEmpty { target.groupValues[3] }
                MediaCommand(MediaAction.SEARCH, target.groupValues[1], app)
            }
        }
    }
}
