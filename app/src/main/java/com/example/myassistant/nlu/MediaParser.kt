package com.example.myassistant.nlu

enum class MediaAction { NEXT, PREVIOUS, PAUSE, STOP, RESUME, PLAY, SEARCH }

data class MediaCommand(
    val action: MediaAction,
    val query: String = "",
    val appName: String = "",
    val searchOnly: Boolean = false,
    /** Unlike ordinary OpenTune search, this explicitly forbids offering playback. */
    val noPlayback: Boolean = false,
)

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
    private val stop = Regex("""stop(?:\s+(?:the\s+|this\s+|my\s+)?(?:music|playback|song|track|audio|player|playing))""", RegexOption.IGNORE_CASE)
    private val resume = Regex("""(?:resume(?:\s+(?:the\s+)?(?:music|playback|song|track))?|continue(?:\s+(?:the\s+)?(?:music|song|playback))?)""", RegexOption.IGNORE_CASE)
    private val anyMusic = Regex("""(?:(?:some|the|any|a)\s+)?(?:music|songs?|tracks?|something)""", RegexOption.IGNORE_CASE)
    private val politePrefix = Regex("""^(?:(?:please|could you|can you|would you) )+""", RegexOption.IGNORE_CASE)
    // Scope "start" / "turn on" to explicit media phrases so "turn on flashlight" and "start my commute" still reach Device/Routine skills.
    private val play = Regex("""(?:(?:play|put on|start playing)(?: (.+))?|(?:start|turn on) ((?:(?:some|the|any|a)\s+)?(?:music|songs?|tracks?|audio|playlist|radio|something)(?: .+)?))""", RegexOption.IGNORE_CASE)
    private val namedApp = Regex("""(.+?) (?:in app (.+)|(?:on|in) (Spotify|YouTube Music|Apple Music|Amazon Music|Deezer|Tidal|Open\s?Tune(?:\s+.+)?|Tune))""", RegexOption.IGNORE_CASE)
    private val openAndPlay = Regex("""(?:open|launch) (?:the app )?(.+?) (?:and (?:then )?|then )play(?: (.+))?""", RegexOption.IGNORE_CASE)
    private val songPrefix = Regex("""^(?:the )?(?:song|track)(?: called| named)? (?=\S)""", RegexOption.IGNORE_CASE)

    private val lookup = Regex("""(?:find|search(?: for)?|look up) (.+)""", RegexOption.IGNORE_CASE)
    private val songLookupObject = Regex(
        """(?:(?:a|an|the) )?(?:song|track)(?: (?:(?:called|named) )?(.+))?""",
        RegexOption.IGNORE_CASE,
    )
    private val withholdPlayback = Regex(
        """(?:\s*[,;]\s*|\s+)(?:(?:(?:but|and)\s+)?(?:do not|don['’]?t|never)\s+play(?:\s+(?:it|that|anything))?|without\s+playing(?:\s+(?:it|that|anything))?|(?:show\s+)?results\s+only)(?:\s+(?:yet|automatically))?$""",
        RegexOption.IGNORE_CASE,
    )
    private val titleByArtist = Regex(""".+\s+by\s+\S.*""", RegexOption.IGNORE_CASE)
    private val missingTitle = Regex("""(?:called|named|like this|like that|such as)""", RegexOption.IGNORE_CASE)

    internal fun isAppHandoff(text: String): Boolean = openAndPlay.matches(clean(text))

    private fun clean(text: String): String = text.trim().trimEnd('?', '!', '.').trim()
        .replace(Regex("""\s+"""), " ").replaceFirst(politePrefix, "")

    fun parse(text: String): MediaCommand? {
        val cleanCommand = clean(text)
        val noPlayback = withholdPlayback.find(cleanCommand)
        val command = noPlayback?.let { cleanCommand.substring(0, it.range.first).trim() } ?: cleanCommand
        val mixedTarget = namedApp.matchEntire(command)
        TeluguEnglishCommands.songTitle(mixedTarget?.groupValues?.get(1) ?: command)?.let { title ->
            val app = mixedTarget?.let { it.groupValues[2].ifEmpty { it.groupValues[3] } }.orEmpty()
            return MediaCommand(MediaAction.SEARCH, title, app, searchOnly = true, noPlayback = noPlayback != null)
        }
        lookup.matchEntire(command)?.let { request ->
            val body = request.groupValues[1]
            val target = namedApp.matchEntire(body)
            val content = target?.groupValues?.get(1) ?: body
            val title = songLookupObject.matchEntire(content)?.groupValues?.get(1)
                ?: content.takeIf { noPlayback != null && (target != null || titleByArtist.matches(it)) }
            if (title != null) {
                val app = target?.let { it.groupValues[2].ifEmpty { it.groupValues[3] } }.orEmpty()
                return MediaCommand(MediaAction.SEARCH, title.takeUnless(missingTitle::matches).orEmpty(), app, searchOnly = true, noPlayback = noPlayback != null)
            }
        }
        lookup.matchEntire(command)?.let { request ->
            val target = namedApp.matchEntire(request.groupValues[1])
            val app = target?.let { it.groupValues[2].ifEmpty { it.groupValues[3] } }.orEmpty()
            if (target != null && Regex("""^Open\s?Tune\b|^Tune$""", RegexOption.IGNORE_CASE).containsMatchIn(app)) {
                return MediaCommand(MediaAction.SEARCH, target.groupValues[1].replaceFirst(songPrefix, ""), app, searchOnly = true, noPlayback = noPlayback != null)
            }
        }
        openAndPlay.matchEntire(command)?.let {
            val query = it.groupValues[2].replaceFirst(songPrefix, "")
            val app = it.groupValues[1]
            return if (noPlayback != null) MediaCommand(MediaAction.SEARCH, query, app, searchOnly = true, noPlayback = true)
            else if (query.isEmpty() || anyMusic.matches(query)) MediaCommand(MediaAction.PLAY, appName = app)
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
                if (noPlayback != null) MediaCommand(MediaAction.SEARCH, content, app, searchOnly = true, noPlayback = true)
                else if (anyMusic.matches(content)) MediaCommand(MediaAction.PLAY, appName = app)
                else MediaCommand(MediaAction.SEARCH, content, app)
            }
        }
    }
}
