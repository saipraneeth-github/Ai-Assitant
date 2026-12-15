package com.example.myassistant.llm

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.BuildConfig
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.ui.MainActivity
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Explicit Preview-only product-path smoke test. No chat store, voice, tools or action router. */
@RunWith(AndroidJUnit4::class)
class PreviewTextBackendPhoneTest {
    @Test(timeout = 600_000L)
    fun cpuThenTwoGpuTurns() = runBlocking<Unit> {
        assumeTrue(
            "Opt in with -e jarvisPreviewBackend 1",
            InstrumentationRegistry.getArguments().getString("jarvisPreviewBackend") == "1",
        )
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        assumeTrue("Only Jarvis Preview is eligible", BuildConfig.DEBUG && app.packageName == PREVIEW_ID)
        val preferences = checkNotNull(app.container.previewBackend)
        preferences.restore()
        assumeTrue("GPU is currently suppressed; do not bypass its safety guard",
            preferences.state.value.guard == GpuGuard.CLEAR)
        val models = app.container.modelManager
        assumeTrue(
            "Preview needs the existing Gemma 4 E2B model; no model will be downloaded",
            models.active == ModelCatalog.E2B && models.isInstalled(ModelCatalog.E2B),
        )
        assumeTrue("Start with an idle, unloaded Preview model", !models.llm.isLoaded)
        val verified = withTimeoutOrNull(90_000L) {
            models.verify(ModelCatalog.E2B.copy(sha256 = GEMMA_SHA256))
        }
        assumeTrue("Not run: Preview Gemma SHA-256 unavailable or mismatched", verified == true)
        val inst = InstrumentationRegistry.getInstrumentation()
        val activity = inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            inst.waitForIdleSync()
            assertTrue("Preview must be foreground for this test", app.container.previewForeground.resumed)
            exercise(models, TextBackend.CPU, turns = 1)
            exercise(models, TextBackend.GPU, turns = 2)
        } finally {
            inst.runOnMainSync { activity.finish() }
        }
    }

    private suspend fun exercise(models: ModelManager, backend: TextBackend, turns: Int) {
        // Do not change the user's opt-in preference or arm/clear the persistent guard.
        assertTrue("Model slot unavailable", models.selectTextBackend(backend))
        try {
            Log.i("PreviewTextBackend", "backend=$backend stage=loading")
            withTimeout(90_000L) { models.llm.load() }
            Log.i("PreviewTextBackend", "backend=$backend stage=loaded")
            val loaded = checkNotNull(models.textPerformance)
            assertEquals(backend, loaded.requested)
            // A successful CPU fallback is not evidence that GPU generation works.
            assertEquals("Backend unavailable or fell back during load", backend, loaded.active)
            repeat(turns) { turn ->
                assertTrue("Model unloaded between consecutive turns", models.llm.isLoaded)
                val start = SystemClock.elapsedRealtime()
                var firstMs: Long? = null
                withTimeout(80_000L) {
                    models.llm.generateStream(PROMPT, maxTokens = 64).collect { chunk ->
                        if (firstMs == null && chunk.isNotBlank()) {
                            firstMs = SystemClock.elapsedRealtime() - start
                        }
                    }
                }
                val elapsed = SystemClock.elapsedRealtime() - start
                assertTrue("No visible model output", firstMs != null)
                val result = checkNotNull(models.textPerformance)
                assertEquals("Effective backend changed mid-run", backend, result.active)
                assertEquals(ModelCatalog.E2B.id, models.active.id)
                Log.i(
                    "PreviewTextBackend",
                    "backend=$backend turn=${turn + 1} context=${loaded.contextTokens} " +
                        "session_load_ms=${loaded.loadMs} first_text_ms=$firstMs elapsed_ms=$elapsed " +
                        "decode_tokens_per_s=${result.decodeTokensPerSecond}",
                )
            }
        } finally {
            Log.i("PreviewTextBackend", "backend=$backend stage=releasing")
            assertTrue("Model teardown busy", withTimeout(20_000L) { models.unloadAndAwait() })
            assertTrue("Could not clear diagnostic selection", models.selectTextBackend(null))
            Log.i("PreviewTextBackend", "backend=$backend stage=released")
        }
    }

    private companion object {
        const val PREVIEW_ID = "com.example.myassistant.englishqa"
        // https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/blob/6e5c4f1/gemma-4-E2B-it.litertlm
        const val GEMMA_SHA256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c"
        const val PROMPT = "Explain in two short sentences why a rainbow can appear after rain."
    }
}
