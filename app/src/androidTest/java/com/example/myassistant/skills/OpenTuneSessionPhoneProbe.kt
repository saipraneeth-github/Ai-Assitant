package com.example.myassistant.skills

import android.content.ComponentName
import android.util.Log
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.MyAssistantApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Only checks capabilities of the installed app. No search query or playback is sent. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class OpenTuneSessionPhoneProbe {
    @Test
    fun reportsSearchAndPlaybackCapabilitiesWithoutCallingThem() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("probeOpenTuneSession") == "true")
        withContext(Dispatchers.Main.immediate) {
            val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
            val target = ComponentName("com.Arturo254.opentune", "com.arturo254.opentune.playback.MusicService")
            val browserFuture = MediaBrowser.Builder(app, SessionToken(app, target)).buildAsync()
            try {
                val browser = withTimeout(5_000L) {
                    while (!browserFuture.isDone) delay(30)
                    browserFuture.get()
                }
                val caps = browser.availableSessionCommands
                Log.i("OpenTuneSessionQA", "search=${caps.contains(SessionCommand.COMMAND_CODE_LIBRARY_SEARCH)} " +
                    "results=${caps.contains(SessionCommand.COMMAND_CODE_LIBRARY_GET_SEARCH_RESULT)} " +
                    "setItem=${browser.isCommandAvailable(Player.COMMAND_SET_MEDIA_ITEM)} " +
                    "prepare=${browser.isCommandAvailable(Player.COMMAND_PREPARE)} " +
                    "play=${browser.isCommandAvailable(Player.COMMAND_PLAY_PAUSE)}")
            } finally {
                MediaController.releaseFuture(browserFuture)
            }
        }
    }

    @Test
    fun reportsAtomicExactTrackActionWithoutPlaying() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("probeOpenTuneSession") == "true")
        withContext(Dispatchers.Main.immediate) {
            val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
            val target = ComponentName("com.Arturo254.opentune", "com.arturo254.opentune.playback.MusicService")
            val ready = kotlinx.coroutines.CompletableDeferred<Boolean>()
            val browser = android.media.browse.MediaBrowser(app, target,
                object : android.media.browse.MediaBrowser.ConnectionCallback() {
                    override fun onConnected() { ready.complete(true) }
                    override fun onConnectionFailed() { ready.complete(false) }
                    override fun onConnectionSuspended() { ready.complete(false) }
                }, null)
            try {
                browser.connect()
                org.junit.Assert.assertTrue("OpenTune's player service did not accept a connection",
                    withTimeout(5_000L) { ready.await() } && browser.isConnected)
                val controller = android.media.session.MediaController(app, browser.sessionToken)
                val actions = controller.playbackState?.actions ?: 0L
                val exact = actions and android.media.session.PlaybackState.ACTION_PLAY_FROM_MEDIA_ID != 0L
                Log.i("OpenTuneSessionQA", "exactTrack=$exact")
                org.junit.Assert.assertTrue("OpenTune did not advertise exact-track playback", exact)
            } finally {
                browser.disconnect()
            }
        }
    }

    @Test fun searchesThroughProductionRouterWithoutPlaying() = runBlocking<Unit> {
        val trackQuery = InstrumentationRegistry.getArguments().getString("approvedOpenTuneTestQuery")
        assumeTrue(!trackQuery.isNullOrBlank())
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val context = object : com.example.myassistant.core.SkillContext {
            override val appContext = app
        }
        val utterance = com.example.myassistant.core.Utterance("Find ${checkNotNull(trackQuery)} in OpenTune")
        val routed = kotlinx.coroutines.withTimeoutOrNull(18_000L) { app.container.router.handle(context, utterance) }
        val routeKind = when {
            routed == null -> "router_timeout"
            routed.pending != null -> "pending"
            routed.display.startsWith("I couldn't get a search result") -> "provider_unavailable"
            routed.display.startsWith("I didn’t find a playable") -> "no_playable_results"
            routed.display.startsWith("I couldn't find OpenTune") -> "app_discovery"
            routed.display.contains("disabled", ignoreCase = true) -> "tool_disabled"
            else -> "other_response"
        }
        if (routeKind == "pending") return@runBlocking
        val direct = OpenTuneMedia(app).searchAndOffer(checkNotNull(trackQuery))
        val directKind = when {
            direct.pending != null -> "pending"
            direct.display.startsWith("I couldn't get a search result") -> "provider_unavailable"
            direct.display.startsWith("I didn’t find a playable") -> "no_playable_results"
            else -> "other_response"
        }
        org.junit.Assert.fail("OpenTune search: route=$routeKind direct=$directKind")
    }


    @Test fun readsOpenTuneSearchProtocolWithoutPlaying() = runBlocking<Unit> {
        val trackQuery = InstrumentationRegistry.getArguments().getString("approvedOpenTuneTestQuery")
        assumeTrue(!trackQuery.isNullOrBlank())
        val query = checkNotNull(trackQuery)
        withContext(Dispatchers.Main.immediate) {
            val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
            val target = ComponentName("com.Arturo254.opentune", "com.arturo254.opentune.playback.MusicService")
            val update = kotlinx.coroutines.CompletableDeferred<Pair<Boolean, Int>>()
            val listener = object : MediaBrowser.Listener {
                override fun onSearchResultChanged(browser: MediaBrowser, query: String, itemCount: Int,
                    params: androidx.media3.session.MediaLibraryService.LibraryParams?) {
                    update.complete((query == trackQuery) to itemCount)
                }
            }
            suspend fun <T> phase(future: java.util.concurrent.Future<T>): T? =
                kotlinx.coroutines.withTimeoutOrNull(7_000L) {
                    while (!future.isDone) delay(30)
                    future.get()
                }
            val future = MediaBrowser.Builder(app, SessionToken(app, target)).setListener(listener).buildAsync()
            try {
                val browser = checkNotNull(phase(future)) { "OpenTune connection timeout" }
                val entered = phase(browser.search(query, null))
                val changed = kotlinx.coroutines.withTimeoutOrNull(4_000L) { update.await() }
                val result = phase(browser.getSearchResult(query, 0, 8, null))
                val data = result?.value.orEmpty()
                val summary = "searchCode=${entered?.resultCode} matchedCallback=${changed?.first} " +
                    "notifiedCount=${changed?.second} fetchCode=${result?.resultCode} raw=${data.size} " +
                    "playable=${data.count { it.mediaMetadata.isPlayable == true }} " +
                    "namedWithId=${data.count { !it.mediaMetadata.title.isNullOrBlank() && it.mediaId.isNotBlank() }}"
                org.junit.Assert.assertTrue(summary, data.isNotEmpty())
                Log.i("OpenTuneSessionQA", summary)
            } finally {
                MediaController.releaseFuture(future)
            }
        }
    }


    @Test fun searchesPrototypeAndDeclinesBeforePlayback() = runBlocking<Unit> {
        val query = InstrumentationRegistry.getArguments().getString("approvedOpenTunePrototypeTestQuery")
        assumeTrue(!query.isNullOrBlank())
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val context = object : com.example.myassistant.core.SkillContext {
            override val appContext = app
        }
        val response = app.container.router.handle(context,
            com.example.myassistant.core.Utterance("Find ${checkNotNull(query)} in OpenTune Prototype"))
        val pending = response.pending
        org.junit.Assert.assertNotNull("Prototype search did not reach a choice or confirmation", pending)
        org.junit.Assert.assertTrue("Unexpected music provider", response.spoken.contains("OpenTune Prototype"))
        val declined = app.container.router.handle(context,
            com.example.myassistant.core.Utterance("no"), pending)
        org.junit.Assert.assertNull("Declining must clear the pending music request", declined.pending)
        org.junit.Assert.assertTrue("Declining must not ask for playback", declined.spoken.contains("Nothing played"))
    }

}
