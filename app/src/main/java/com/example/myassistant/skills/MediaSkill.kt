package com.example.myassistant.skills

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.MediaStore
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.MediaAction
import com.example.myassistant.nlu.MediaParser
import com.example.myassistant.service.NotificationAccessService

class MediaSkill(
    private val preferredApp: suspend () -> String = { "" },
) : Skill {
    override val id = "media"

    override fun match(utterance: Utterance): Match? {
        val command = MediaParser.parse(utterance.raw) ?: return null
        return Match(
            1.0f,
            mapOf("action" to command.action.name, "query" to command.query, "app" to command.appName),
        )
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val context = ctx.appContext
        val action = MediaAction.valueOf(match.slots.getValue("action"))
        return if (action == MediaAction.SEARCH) {
            val named = match.slots.getValue("app")
            playSearch(context, match.slots.getValue("query"), named.ifBlank { preferredApp() })
        } else {
            controlPlayback(context, action)
        }
    }

    private fun currentPlayer(context: Context): MediaController? {
        val manager = context.getSystemService(MediaSessionManager::class.java) ?: return null
        val players = manager.getActiveSessions(ComponentName(context, NotificationAccessService::class.java))
            .filter { it.packageName != context.packageName && it.playbackState != null }
        return players.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: players.firstOrNull()
    }

    private fun controlPlayback(context: Context, action: MediaAction): AssistantResponse {
        val player = try {
            currentPlayer(context)
        } catch (_: SecurityException) {
            return AssistantResponse("For playback controls, enable notification access for MyAssistant in Android settings when parked.")
        } ?: return AssistantResponse("Open a music app and start playback first.")

        val supported = when (action) {
            MediaAction.NEXT -> PlaybackState.ACTION_SKIP_TO_NEXT
            MediaAction.PREVIOUS -> PlaybackState.ACTION_SKIP_TO_PREVIOUS
            MediaAction.PAUSE -> PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE
            MediaAction.RESUME -> PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE
            MediaAction.SEARCH -> error("Search uses a music app intent")
        }
        val state = player.playbackState
        if (state == null || (state.actions and supported) == 0L) {
            return AssistantResponse("Your current player doesn't support that command.")
        }
        when (action) {
            MediaAction.NEXT -> player.transportControls.skipToNext()
            MediaAction.PREVIOUS -> player.transportControls.skipToPrevious()
            MediaAction.PAUSE -> player.transportControls.pause()
            MediaAction.RESUME -> player.transportControls.play()
            MediaAction.SEARCH -> error("Search uses a music app intent")
        }
        return AssistantResponse(spoken = "", display = "Playback command sent.")
    }

    private fun playSearch(context: Context, query: String, appName: String): AssistantResponse {
        if (query.isBlank()) return AssistantResponse("What would you like to play?")
        val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            .putExtra(SearchManager.QUERY, query)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pm = context.packageManager
        val apps = pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo.applicationInfo }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }

        val chosen = if (appName.isNotEmpty()) {
            val matches = apps.filter { it.loadLabel(pm).toString().equals(appName, ignoreCase = true) }
            if (matches.isEmpty()) return AssistantResponse("I can't search and play in $appName on this phone.")
            matches.singleOrNull()
                ?: return AssistantResponse("More than one supported music app has that name.")
        } else {
            if (apps.isEmpty()) return AssistantResponse("I couldn't find a music app that supports search and play.")
            val active = try {
                currentPlayer(context)?.packageName
            } catch (_: SecurityException) {
                null
            }
            val default = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            apps.firstOrNull { it.packageName == active }
                ?: apps.firstOrNull { it.packageName == default }
                ?: apps.singleOrNull()
                ?: return AssistantResponse("Say the song again with the music app name.")
        }

        return try {
            context.startActivity(intent.setPackage(chosen.packageName))
            AssistantResponse(spoken = "", display = "Playback request sent to ${chosen.loadLabel(pm)}.")
        } catch (_: ActivityNotFoundException) {
            AssistantResponse("That music app is unavailable.")
        } catch (_: SecurityException) {
            AssistantResponse("Android couldn't open that music app from here.")
        }
    }
}
