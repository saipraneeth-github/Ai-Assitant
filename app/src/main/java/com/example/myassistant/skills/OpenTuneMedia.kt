package com.example.myassistant.skills

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.browse.MediaBrowser as PlatformBrowser
import android.media.session.MediaController as PlatformController
import android.media.session.PlaybackState
import android.os.Bundle
import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaController
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.example.myassistant.core.AssistantResponse
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Uses OpenTune's own library session; never substitutes an external player or search provider. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class OpenTuneMedia(private val context: Context, private val packageName: String = PACKAGE) {
    private val label = if (packageName == PROTOTYPE_PACKAGE) "OpenTune Prototype" else "OpenTune"
    suspend fun searchAndOffer(query: String, searchOnly: Boolean = false): AssistantResponse {
        if (query.isBlank()) return AssistantResponse("Which song should I look up in $label?")
        val target = service() ?: return searchUnavailable("service_missing")
        val ready = CompletableDeferred<Int>()
        val listener = object : MediaBrowser.Listener {
            override fun onSearchResultChanged(browser: MediaBrowser, queryResult: String, itemCount: Int,
                params: MediaLibraryService.LibraryParams?) {
                if (queryResult == query) ready.complete(itemCount)
            }
        }
        var stage = "connect"
        val matches = useBrowser(target, listener) {
            stage = "commands"
            val commands = availableSessionCommands
            if (!commands.contains(SessionCommand.COMMAND_CODE_LIBRARY_SEARCH) ||
                !commands.contains(SessionCommand.COMMAND_CODE_LIBRARY_GET_SEARCH_RESULT)
            ) return@useBrowser null
            stage = "request"
            val search = await(search(query, null))
            if (search.resultCode != LibraryResult.RESULT_SUCCESS) return@useBrowser null
            stage = "notice"
            if (ready.await() == 0) return@useBrowser emptyList()
            stage = "results"
            val result = await(getSearchResult(query, 0, 8, null))
            if (result.resultCode != LibraryResult.RESULT_SUCCESS) return@useBrowser null
            result.value.orEmpty().mapNotNull { item ->
                val data = item.mediaMetadata
                if (data.isPlayable != true || item.mediaId.isBlank()) return@mapNotNull null
                OpenTuneTrack(item.mediaId, data.title?.toString().orEmpty(), data.artist?.toString().orEmpty())
            }
        } ?: return searchUnavailable(stage)
        Log.i("OpenTuneMedia", "catalog target=$targetKind result=ok count=" + matches.size)
        return OpenTunePlaybackFlow(::play, label).offer(matches, searchOnly)
    }

    private val targetKind: String get() = if (packageName == PROTOTYPE_PACKAGE) "prototype" else "regular"

    private fun searchUnavailable(stage: String): AssistantResponse {
        Log.i("OpenTuneMedia", "catalog target=$targetKind result=unavailable stage=$stage")
        return AssistantResponse(
            "I couldn't get a search result back from $label. Nothing played. You can search inside $label directly.",
        )
    }

    private suspend fun play(track: OpenTuneTrack): AssistantResponse =
        withContext(Dispatchers.Main.immediate) {
            val target = service() ?: return@withContext AssistantResponse("$label is no longer available.")
            val ready = CompletableDeferred<Boolean>()
            val browser = PlatformBrowser(context, target, object : PlatformBrowser.ConnectionCallback() {
                override fun onConnected() { ready.complete(true) }
                override fun onConnectionFailed() { ready.complete(false) }
                override fun onConnectionSuspended() { ready.complete(false) }
            }, null)
            try {
                browser.connect()
                if (withTimeoutOrNull(4_000L) { ready.await() } != true || !browser.isConnected) {
                    return@withContext AssistantResponse("I couldn't reconnect to $label. Nothing was sent.")
                }
                val controller = PlatformController(context, browser.sessionToken)
                val actions = controller.playbackState?.actions ?: 0L
                if ((actions and PlaybackState.ACTION_PLAY_FROM_MEDIA_ID) == 0L) {
                    return@withContext AssistantResponse("$label didn't offer exact-track playback. Nothing was sent.")
                }
                // One command carries the exact provider ID. Never call generic Play on the existing queue.
                controller.transportControls.playFromMediaId(track.id, Bundle())
                AssistantResponse("I sent $label the play request for ${track.label}.")
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: RuntimeException) {
                AssistantResponse("I couldn't send that track to $label.")
            } finally {
                runCatching { browser.disconnect() }
            }
        }

    private fun service(): ComponentName? =
        context.packageManager.queryIntentServices(
            Intent("android.media.browse.MediaBrowserService").setPackage(packageName), 0,
        ).map { it.serviceInfo }.singleOrNull { it.exported && it.packageName == packageName }
            ?.let { ComponentName(it.packageName, it.name) }

    private suspend fun <T> useBrowser(target: ComponentName, listener: MediaBrowser.Listener,
        block: suspend MediaBrowser.() -> T?): T? = withContext(Dispatchers.Main.immediate) {
        try {
            val future = MediaBrowser.Builder(context, SessionToken(context, target))
                .setListener(listener).buildAsync()
            try {
                withTimeoutOrNull(12_000L) { await(future).block() }
            } finally {
                MediaController.releaseFuture(future)
            }
        } catch (_: ExecutionException) {
            null
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: RuntimeException) {
            null
        }
    }

    private suspend fun <T> await(future: Future<T>): T {
        try {
            while (!future.isDone) delay(30)
            return future.get()
        } finally {
            if (!future.isDone) future.cancel(false)
        }
    }

    companion object {
        const val PACKAGE = "com.Arturo254.opentune"
        const val PROTOTYPE_PACKAGE = "com.Arturo254.opentune.jarvisprototype"
    }
}

