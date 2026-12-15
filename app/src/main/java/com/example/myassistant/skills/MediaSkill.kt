package com.example.myassistant.skills

import android.app.KeyguardManager
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.KeyEvent
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.YesNo
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.MediaAction
import com.example.myassistant.nlu.MediaParser
import com.example.myassistant.service.NotificationAccessService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal fun askSongTitle(search: suspend (String) -> AssistantResponse): AssistantResponse =
    AssistantResponse("Which song should I look up? Say the title, and the artist if you know it.",
        pending = object : PendingAction {
            override suspend fun onReply(reply: Utterance): AssistantResponse {
                if (YesNo.isNo(reply.text) || reply.text in setOf("stop", "never mind", "cancel")) {
                    return AssistantResponse(Spoken.CANCELLED)
                }
                if (reply.text.isBlank() || reply.raw.length > 240) {
                    return AssistantResponse("Please say just the title and artist.", pending = this)
                }
                return search(reply.raw.trim())
            }
        })

class MediaSkill(
    private val preferredApp: suspend () -> String = { "" },
) : Skill {
    override val id = "media"

    override fun match(utterance: Utterance): Match? {
        val command = MediaParser.parse(utterance.raw) ?: return null
        return Match(
            1.0f,
            mapOf(
                "action" to command.action.name,
                "query" to command.query,
                "app" to command.appName,
                "searchOnly" to command.searchOnly.toString(),
                "noPlayback" to command.noPlayback.toString(),
            ),
        )
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val action = MediaAction.valueOf(match.slots.getValue("action"))
        if (action == MediaAction.SEARCH && match.slots.getValue("query").isBlank()) {
            val target = match.slots.getValue("app").ifBlank { preferredApp() }
            return askSongTitle { title ->
                playSearch(ctx.appContext, title, target, searchOnly = true, noPlayback = true)
            }
        }
        val context = ctx.appContext
        return when (action) {
            MediaAction.PLAY -> {
                val app = match.slots.getValue("app").ifBlank { preferredApp() }
                if (OpenTuneTarget.isUnclearRequestedName(app)) return unclearOpenTune()
                val player = try {
                    currentPlayer(context, app)
                } catch (_: SecurityException) {
                    null
                }
                val playActions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE
                when {
                    player?.playbackState?.state == PlaybackState.STATE_PLAYING ->
                        AssistantResponse("Music is already playing.")
                    player != null && ((player.playbackState?.actions ?: 0L) and playActions) != 0L -> {
                        try {
                            player.transportControls.play()
                            openPlayingApp(context, player.packageName)
                            playbackResult(player)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: RuntimeException) {
                            playSearch(context, "", app)
                        }
                    }
                    else -> playSearch(context, "", app)
                }
            }
            MediaAction.SEARCH -> {
                val query = match.slots.getValue("query")
                val searchOnly = match.slots["searchOnly"].toBoolean()
                playSearch(context, query, match.slots.getValue("app").ifBlank { preferredApp() },
                    searchOnly, noPlayback = match.slots["noPlayback"].toBoolean())
            }
            else -> controlPlayback(context, action)
        }
    }

    private fun activePlayers(context: Context): List<MediaController> {
        val manager = context.getSystemService(MediaSessionManager::class.java) ?: return emptyList()
        return manager.getActiveSessions(ComponentName(context, NotificationAccessService::class.java))
            .filter { it.packageName != context.packageName }
    }

    private fun currentPlayer(context: Context, requested: String = ""): MediaController? {
        var players = activePlayers(context)
        if (requested.isNotBlank()) {
            val exactOpenTune = OpenTuneTarget.fromRequestedName(requested)
            val packages = if (exactOpenTune != null) listOf(exactOpenTune.packageName)
                else findLaunchableApps(context, requested).map { it.packageName }
            players = players.filter { it.packageName.equals(requested, ignoreCase = true) || it.packageName in packages }
        }
        return players.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: players.firstOrNull()
    }

    private fun openPlayingApp(context: Context, packageName: String) {
        if (context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true) return
        val launch = context.packageManager.getLaunchIntentForPackage(packageName) ?: return
        try {
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            // Playback was already sent through the media session.
        } catch (_: SecurityException) {
            // Android can restrict opening the player when the assistant is in the background.
        }
    }

    private fun controlPlayback(context: Context, action: MediaAction): AssistantResponse {
        val player = try {
            currentPlayer(context)
        } catch (_: SecurityException) {
            null
        }

        if (player == null) {
            if (dispatchMediaKey(context, action)) {
                return AssistantResponse(
                    spoken = playbackSpokenFeedback(action),
                    display = playbackSpokenFeedback(action),
                    panel = com.example.myassistant.core.ResponsePanel.MEDIA,
                )
            }
            return AssistantResponse("Open a music app and start playback first.")
        }

        val supported = when (action) {
            MediaAction.NEXT -> PlaybackState.ACTION_SKIP_TO_NEXT
            MediaAction.PREVIOUS -> PlaybackState.ACTION_SKIP_TO_PREVIOUS
            MediaAction.PAUSE -> PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE
            MediaAction.STOP -> PlaybackState.ACTION_STOP or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE
            MediaAction.RESUME -> PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE
            MediaAction.PLAY, MediaAction.SEARCH -> error("Expected a playback control")
        }
        val state = player.playbackState
        if (state == null || (state.actions and supported) == 0L) {
            if (dispatchMediaKey(context, action)) {
                return AssistantResponse(spoken = playbackSpokenFeedback(action), panel = com.example.myassistant.core.ResponsePanel.MEDIA)
            }
            return AssistantResponse("Your current player doesn't support that command.")
        }
        when (action) {
            MediaAction.NEXT -> player.transportControls.skipToNext()
            MediaAction.PREVIOUS -> player.transportControls.skipToPrevious()
            MediaAction.PAUSE -> player.transportControls.pause()
            MediaAction.STOP -> {
                if ((state.actions and PlaybackState.ACTION_PAUSE) != 0L) {
                    player.transportControls.pause()
                } else {
                    player.transportControls.stop()
                }
            }
            MediaAction.RESUME -> player.transportControls.play()
            MediaAction.PLAY, MediaAction.SEARCH -> error("Expected a playback control")
        }
        return AssistantResponse(spoken = "", display = playbackSpokenFeedback(action), panel = com.example.myassistant.core.ResponsePanel.MEDIA)
    }

    private fun playbackSpokenFeedback(action: MediaAction): String = when (action) {
        MediaAction.NEXT -> "Skipping to next track."
        MediaAction.PREVIOUS -> "Playing previous track."
        MediaAction.PAUSE -> "Playback paused."
        MediaAction.STOP -> "Music stopped."
        MediaAction.RESUME -> "Resuming playback."
        else -> "Playback command sent."
    }

    private fun dispatchMediaKey(context: Context, action: MediaAction): Boolean {
        val keyCode = when (action) {
            MediaAction.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaAction.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            MediaAction.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            MediaAction.STOP -> KeyEvent.KEYCODE_MEDIA_PAUSE
            MediaAction.RESUME -> KeyEvent.KEYCODE_MEDIA_PLAY
            MediaAction.PLAY, MediaAction.SEARCH -> return false
        }
        val audio = context.getSystemService(AudioManager::class.java) ?: return false
        if (!audio.isMusicActive && action != MediaAction.RESUME) return false
        return runCatching {
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            true
        }.getOrDefault(false)
    }

    private suspend fun playSearch(
        context: Context,
        query: String,
        appName: String,
        searchOnly: Boolean = false,
        noPlayback: Boolean = false,
    ): AssistantResponse {
        if (OpenTuneTarget.isUnclearRequestedName(appName)) return unclearOpenTune()
        val exactOpenTune = OpenTuneTarget.fromRequestedName(appName)
        if (query.isNotBlank() && exactOpenTune != null) {
            return OpenTuneMedia(context, exactOpenTune.packageName).searchAndOffer(query, searchOnly = noPlayback)
        }
        val onlySearch = searchOnly || noPlayback
        val intent = Intent(if (onlySearch) MediaStore.INTENT_ACTION_MEDIA_SEARCH else MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            .putExtra(SearchManager.QUERY, query)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pm = context.packageManager
        val apps = pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo.applicationInfo }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }

        val chosen = if (appName.isNotEmpty()) {
            val matches = if (exactOpenTune != null) {
                (apps + findLaunchableApps(context, exactOpenTune.packageName))
                    .filter { it.packageName == exactOpenTune.packageName }.distinctBy { it.packageName }
            } else apps.filter { it.loadLabel(pm).toString().equals(appName, ignoreCase = true) }
                .ifEmpty { findLaunchableApps(context, appName) }
            if (matches.isEmpty()) return AssistantResponse("I couldn't find $appName on this phone.")
            matches.singleOrNull() ?: return AssistantResponse("More than one app matches $appName. Say its full name.")
        } else {
            if (apps.isEmpty()) {
                return AssistantResponse(
                    if (onlySearch) "Which music app should I search in? Say the song title and app name."
                    else "I couldn't find a music app that supports search and play.",
                )
            }
            val active = try {
                currentPlayer(context)?.packageName
            } catch (_: SecurityException) {
                null
            }
            val default = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            apps.firstOrNull { it.packageName == active }
                ?: apps.firstOrNull { it.packageName == default }
                ?: apps.singleOrNull()
                ?: return AssistantResponse("Which music app should I use? Try asking again with the app name.")
        }

        val pkg = chosen.packageName
        if (query.isNotBlank() && (pkg == OpenTuneMedia.PACKAGE || pkg == OpenTuneMedia.PROTOTYPE_PACKAGE)) {
            return OpenTuneMedia(context, pkg).searchAndOffer(query, searchOnly = noPlayback)
        }
        if (onlySearch) {
            val label = chosen.loadLabel(pm)
            if (context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true) {
                return AssistantResponse("Unlock your phone to open the search in $label.")
            }
            return try {
                context.startActivity(intent.setPackage(pkg))
                AssistantResponse("I opened the search in $label.")
            } catch (_: ActivityNotFoundException) {
                AssistantResponse("$label doesn't offer a search-only action from Android.")
            } catch (_: SecurityException) {
                AssistantResponse("Android couldn't open the search in $label from here.")
            }
        }
        val session = try {
            activePlayers(context).firstOrNull {
                it.packageName == pkg &&
                    ((it.playbackState?.actions ?: 0L) and PlaybackState.ACTION_PLAY_FROM_SEARCH) != 0L
            }
        } catch (_: SecurityException) {
            null
        }
        if (session != null && query.isNotBlank()) {
            try {
                session.transportControls.playFromSearch(query, Bundle())
                return AssistantResponse("I sent the song request to ${chosen.loadLabel(pm)}.")
            } catch (_: RuntimeException) {
                // A player session can disappear between discovery and dispatch.
            }
        }
        if (query.isBlank()) resumeFromService(context, pkg)?.let { return it }
        if (context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true) {
            return AssistantResponse("Unlock your phone to open ${chosen.loadLabel(pm)} and start playback.")
        }
        val target = intent.setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        // The installed OpenTune build declares the media-play action with URI filters.
        // Android's plain play-from-search intent cannot resolve those filters.
        if (pkg == "com.Arturo254.opentune") {
            target.data = if (query.isBlank()) Uri.parse("vnd.youtube:search")
            else Uri.Builder().scheme("https").authority("music.youtube.com").appendPath("search")
                .appendQueryParameter("q", query).build()
        }
        return try {
            context.startActivity(target)
            AssistantResponse(spoken = "", display = "Playback request sent to ${chosen.loadLabel(pm)}.")
        } catch (_: ActivityNotFoundException) {
            if (query.isBlank()) return AssistantResponse("${chosen.loadLabel(pm)} doesn’t accept play requests from Android.")
            val search = Intent(MediaStore.INTENT_ACTION_MEDIA_SEARCH)
                .setPackage(pkg)
                .putExtra(SearchManager.QUERY, query)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(search)
                AssistantResponse("I opened the search in ${chosen.loadLabel(pm)}.")
            } catch (_: ActivityNotFoundException) {
                AssistantResponse("${chosen.loadLabel(pm)} doesn’t accept play or search requests from Android.")
            } catch (_: SecurityException) {
                AssistantResponse("Android couldn't open that music app from here.")
            }
        } catch (_: SecurityException) {
            AssistantResponse("Android couldn't open that music app from here.")
        }
    }

    private fun unclearOpenTune() = AssistantResponse("Which music app should I use? Say the full app name. Nothing played.")

    private suspend fun resumeFromService(context: Context, packageName: String): AssistantResponse? =
        withContext(Dispatchers.Main.immediate) {
            val service = context.packageManager.queryIntentServices(
                Intent("android.media.browse.MediaBrowserService").setPackage(packageName), 0,
            ).map { it.serviceInfo }.firstOrNull { it.exported } ?: return@withContext null
            val ready = CompletableDeferred<Boolean>()
            val callback = object : MediaBrowser.ConnectionCallback() {
                override fun onConnected() { ready.complete(true) }
                override fun onConnectionFailed() { ready.complete(false) }
                override fun onConnectionSuspended() { ready.complete(false) }
            }
            val browser = MediaBrowser(context, ComponentName(service.packageName, service.name), callback, null)
            try {
                browser.connect()
                if (withTimeoutOrNull(2_000L) { ready.await() } != true || !browser.isConnected) return@withContext null
                val player = MediaController(context, browser.sessionToken)
                val actions = player.playbackState?.actions ?: 0L
                if ((actions and (PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE)) == 0L) {
                    return@withContext null
                }
                player.transportControls.play()
                openPlayingApp(context, packageName)
                playbackResult(player)
            } catch (e: CancellationException) {
                throw e
            } catch (_: RuntimeException) {
                null
            } finally {
                browser.disconnect()
            }
        }

    private suspend fun playbackResult(player: MediaController): AssistantResponse {
        val started = withTimeoutOrNull(2_500L) {
            while (player.playbackState?.state != PlaybackState.STATE_PLAYING) delay(100)
            true
        } == true
        return if (started) AssistantResponse(spoken = "", display = "Music is playing.")
        else AssistantResponse("I sent the play request. The player hasn't started playback yet.")
    }
}
