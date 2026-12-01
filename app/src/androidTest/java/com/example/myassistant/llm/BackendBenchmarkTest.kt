package com.example.myassistant.llm

import android.os.SystemClock
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.MyAssistantApp
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackendBenchmarkTest {
    @OptIn(ExperimentalApi::class)
    @Test
    fun compareOneBackend() = runBlocking {
        val label = InstrumentationRegistry.getArguments().getString("backend")
        assumeTrue("Run explicitly with -e backend cpu or gpu", label == "cpu" || label == "gpu")
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val models = app.container.modelManager
        assumeTrue("Stage the same Gemma 4 E2B model on both runs", models.isInstalled(models.active) &&
            models.active.fileName == "gemma-4-E2B-it.litertlm")
        val cache = app.cacheDir.resolve("benchmark-$label").apply { mkdirs() }
        val backend = if (label == "gpu") Backend.GPU() else Backend.CPU()
        ExperimentalFlags.enableBenchmark = true
        try {
            Engine(EngineConfig(
                modelPath = models.modelFile(models.active).absolutePath,
                backend = backend,
                maxNumTokens = 4096,
                cacheDir = cache.absolutePath,
            )).use { engine ->
                val beforeLoad = SystemClock.elapsedRealtime()
                engine.initialize()
                Log.i(TAG, "$label load_ms=${SystemClock.elapsedRealtime() - beforeLoad}")
                repeat(3) { run ->
                    engine.createConversation(ConversationConfig(
                        samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.8),
                        automaticToolCalling = false,
                    )).use { conversation ->
                        withTimeout(90_000) {
                            conversation.sendMessageAsync(
                                message = Message.user(PROMPT),
                                maxOutputToken = 128,
                                thinkingConfig = ThinkingConfig(enableThinking = false),
                            ).collect {}
                        }
                        val stats = conversation.getBenchmarkInfo()
                        assertTrue("The model should emit tokens", stats.lastDecodeTokenCount > 0)
                        Log.i(TAG, "$label run=${run + 1} ttft_s=${stats.timeToFirstTokenInSecond} " +
                            "prefill_tokens=${stats.lastPrefillTokenCount} decode_tokens=${stats.lastDecodeTokenCount} " +
                            "decode_tok_s=${stats.lastDecodeTokensPerSecond}")
                    }
                }
            }
        } finally {
            ExperimentalFlags.enableBenchmark = false
        }
    }

    companion object {
        private const val TAG = "MyAssistantBench"
        private val PROMPT = "Background passage: " +
            "The library opens on Saturday at ten. It has a garden and a room with maps. ".repeat(35) +
            "Write a detailed story about a librarian exploring these maps. Use at least 150 words."
    }
}
