package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.YesNo
import java.util.concurrent.atomic.AtomicBoolean

/** Exact stock/prototype identity, independent of installed launcher labels. */
internal enum class OpenTuneTarget(val packageName: String, val label: String) {
    REGULAR("com.Arturo254.opentune", "OpenTune"),
    PROTOTYPE("com.Arturo254.opentune.jarvisprototype", "OpenTune Prototype");

    companion object {
        fun fromRequestedName(name: String): OpenTuneTarget? {
            val requested = name.trim().replace(Regex("\\s+"), "")
            return entries.firstOrNull {
                it.packageName.equals(requested, ignoreCase = true) ||
                    it.label.replace(" ", "").equals(requested, ignoreCase = true)
            }
        }

        fun isUnclearRequestedName(name: String): Boolean = fromRequestedName(name) == null &&
            (name.trim().equals("Tune", ignoreCase = true) ||
                Regex("^open\\s*tune\\b", RegexOption.IGNORE_CASE).containsMatchIn(name.trim()))
    }
}

/** Provider identity is opaque. Never turn it into a free-form "play from search" request. */
internal data class OpenTuneTrack(val id: String, val title: String, val artist: String = "") {
    val label: String get() = if (artist.isBlank()) title else "$title by $artist"
}

/** Presentation and confirmation only: this class never talks to Android or starts a search. */
internal class OpenTunePlaybackFlow(
    private val playExact: suspend (OpenTuneTrack) -> AssistantResponse,
    private val appLabel: String = "OpenTune",
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    fun offer(matches: List<OpenTuneTrack>, searchOnly: Boolean = false): AssistantResponse {
        val tracks = matches.asSequence()
            .filter { it.id.isNotBlank() && it.title.isNotBlank() }
            .map { it.copy(title = metadataLabel(it.title), artist = metadataLabel(it.artist)) }
            .filter { it.title.isNotBlank() }
            .distinctBy { it.id }.take(3).toList()
        if (tracks.isEmpty()) return AssistantResponse(
            "I didn't find a playable track in $appLabel. Try the title and artist. Nothing played.",
        )
        if (searchOnly) {
            val labels = tracks.map { it.label }
            return AssistantResponse(
                "$appLabel found: ${labels.joinToString("; ")}. Nothing played.",
                keyPoints = labels,
            )
        }
        val expiredAt = nowMs() + 45_000L
        return when (tracks.size) {
            1 -> confirm(tracks.single(), expiredAt)
            else -> choices(tracks, expiredAt, true)
        }
    }

    private fun choices(tracks: List<OpenTuneTrack>, expiredAt: Long, repeat: Boolean): AssistantResponse {
        val options = tracks.mapIndexed { index, track -> "${index + 1}, ${track.label}" }.joinToString(". ")
        return AssistantResponse(
            "$appLabel found: $options. Say an option number, or say cancel.",
            pending = object : PendingAction {
                override suspend fun onReply(reply: Utterance): AssistantResponse {
                    if (nowMs() >= expiredAt) return expired()
                    if (YesNo.isNo(reply.text)) return AssistantResponse("Cancelled. Nothing played.")
                    val selection = when (reply.text.removePrefix("option ").trim()) {
                        "1", "one", "first" -> 0
                        "2", "two", "second" -> 1
                        "3", "three", "third" -> 2
                        else -> -1
                    }
                    return tracks.getOrNull(selection)?.let { confirm(it, expiredAt) }
                        ?: if (repeat) choices(tracks, expiredAt, false)
                        else AssistantResponse("I couldn’t tell which track you meant. Nothing played.")
                }
            },
        )
    }

    private fun confirm(track: OpenTuneTrack, expiredAt: Long): AssistantResponse {
        val consumed = AtomicBoolean(false)
        return AssistantResponse(
            "Play ${track.label} in $appLabel?",
            pending = Confirm(onYes = {
                if (nowMs() >= expiredAt || !consumed.compareAndSet(false, true)) expired()
                else playExact(track)
            }, onNo = AssistantResponse("Cancelled. Nothing played.")),
        )
    }

    private fun expired() = AssistantResponse("That $appLabel choice is no longer active. Nothing played.")

    private fun metadataLabel(raw: String): String =
        raw.take(200).replace(Regex("[\\p{C}\\s]+"), " ").trim().take(100)
}

