package com.example.myassistant.llm

import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.LlmException
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.ThinkingConfig
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class LiteRtLlmEngine(
    private val model: File,
    private val cacheDir: File,
    private val debugLoadErrors: Boolean = false,
    private val cleanupScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : LlmEngine {
    private val mutex = Mutex()
    private var draining: Deferred<Unit>? = null

    @Volatile
    private var engine: Engine? = null

    @Volatile
    private var activeContextTokens: Int = EXTENDED_CONTEXT_TOKENS

    override val isLoaded: Boolean get() = engine != null

    override suspend fun load() {
        withContext(worker) {
            mutex.withLock { loadIfNeeded() }
        }
    }

    override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flow {
        if (prompt.isBlank()) throw LlmException("Enter a prompt first.")
        if (maxTokens < 1 || prompt.length > MAX_PROMPT_LENGTH) {
            throw LlmException("prompt too long")
        }
        mutex.withLock {
            if (draining?.isCompleted == false) {
                throw LlmException("The local model is still stopping. Reopen the app if it stays unavailable.")
            }
            val loaded = loadIfNeeded()
            if (maxTokens >= activeContextTokens) {
                throw LlmException("prompt too long")
            }
            try {
                val conversation = loaded.createConversation(ConversationConfig(automaticToolCalling = false))
                var cleanupDeferred = false
                try {
                    emitAll(stream(conversation, prompt, maxTokens) { finished ->
                        cleanupDeferred = true
                        draining = cleanupScope.async(Dispatchers.IO) {
                            runCatching { conversation.cancelProcess() }
                            finished.await()
                            runCatching { conversation.close() }
                        }
                    })
                } finally {
                    if (!cleanupDeferred) conversation.close()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: LlmException) {
                throw e
            } catch (e: Exception) {
                throw generationFailure(e)
            } catch (_: OutOfMemoryError) {
                throw LlmException("The model ran out of memory.")
            }
        }
    }.flowOn(worker)

    override fun unload() {
        cleanupScope.launch(Dispatchers.IO) {
            unloadCurrent()
        }
    }

    /** Suspends until any active conversation drains and the native Engine is fully closed. */
    internal suspend fun unloadAndAwait() = withContext(Dispatchers.IO) {
        unloadCurrent()
    }

    private suspend fun unloadCurrent() {
        mutex.withLock {
            // Wait for any cancelled stream's conversation to drain so teardown isn't dropped.
            try {
                draining?.await()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            // Serialize native teardown against any subsequent engine initialization across instances.
            nativeLifecycleLock.withLock release@{
                val target = engine ?: return@release
                try {
                    target.close()
                } catch (_: Exception) {
                    // Android still owns process teardown if native release fails.
                } finally {
                    engine = null
                }
            }
        }
    }

    private suspend fun loadIfNeeded(): Engine {
        engine?.let { return it }
        if (!model.isFile || model.length() == 0L) {
            throw LlmException("Install ${model.name} in the model directory first.")
        }
        if (!model.canRead()) {
            throw LlmException("MyAssistant can't read the model. Copy it to the app's private model directory.")
        }
        return nativeLifecycleLock.withLock {
            engine?.let { return@withLock it }
            try {
                Engine.setNativeMinLogSeverity(if (debugLoadErrors) LogSeverity.ERROR else LogSeverity.INFINITY)
                var loadedCandidate: Engine? = null
                var chosenTokens = DEFAULT_CONTEXT_TOKENS
                for (tokens in listOf(EXTENDED_CONTEXT_TOKENS, DEFAULT_CONTEXT_TOKENS)) {
                    val candidate = Engine(
                        EngineConfig(
                            modelPath = model.absolutePath,
                            backend = Backend.CPU(),
                            maxNumTokens = tokens,
                            cacheDir = cacheDir.absolutePath,
                        ),
                    )
                    try {
                        candidate.initialize()
                        loadedCandidate = candidate
                        chosenTokens = tokens
                        break
                    } catch (err: Exception) {
                        runCatching { candidate.close() }
                        if (tokens == DEFAULT_CONTEXT_TOKENS) throw err
                    }
                }
                Engine.setNativeMinLogSeverity(LogSeverity.INFINITY)
                activeContextTokens = chosenTokens
                val ready = checkNotNull(loadedCandidate) { "Model engine failed to initialize" }
                engine = ready
                ready
            } catch (_: LinkageError) {
                throw LlmException("The on-device runtime is unavailable on this device.")
            } catch (_: OutOfMemoryError) {
                throw LlmException("There isn't enough memory to load the model.")
            } catch (_: Exception) {
                throw LlmException("I couldn't load the model. Check that the file matches the runtime.")
            }
        }
    }

    private fun stream(
        conversation: Conversation,
        prompt: String,
        maxTokens: Int,
        deferCleanup: (Deferred<Unit>) -> Unit,
    ): Flow<String> = flow {
        val finished = CompletableDeferred<Unit>()
        var started = false
        try {
            emitAll(callbackFlow<String> {
                conversation.sendMessageAsync(
                    message = Message.user(prompt),
                    callback = object : MessageCallback {
                        override fun onMessage(message: Message) {
                            val delta = message.toString()
                            if (delta.isNotEmpty()) trySend(delta)
                        }

                        override fun onDone() {
                            finished.complete(Unit)
                            close()
                        }

                        override fun onError(throwable: Throwable) {
                            finished.complete(Unit)
                            close(generationFailure(throwable))
                        }
                    },
                    maxOutputToken = maxTokens,
                    thinkingConfig = ThinkingConfig(enableThinking = false),
                )
                started = true
                awaitClose {}
            }.buffer(Channel.UNLIMITED))
        } finally {
            if (started && !finished.isCompleted) {
                // An absent terminal callback must not hold the assistant's voice or UI turn.
                deferCleanup(finished)
            }
        }
    }

    private fun generationFailure(error: Throwable): LlmException {
        val detail = error.message.orEmpty()
        val contextLimit = detail.contains("token", ignoreCase = true) &&
            listOf("max", "limit", "exceed", "too long", "context").any { detail.contains(it, ignoreCase = true) }
        return LlmException(if (contextLimit) "prompt too long" else "The model couldn't finish the response.")
    }

    companion object {
        private const val DEFAULT_CONTEXT_TOKENS = 4096
        private const val EXTENDED_CONTEXT_TOKENS = 8192
        private const val MAX_PROMPT_LENGTH = 32_768
        /** Prevents native initialization and close from running at the same time across text & vision engines. */
        private val nativeLifecycleLock = Mutex()
        @OptIn(ExperimentalCoroutinesApi::class)
        private val worker = Dispatchers.IO.limitedParallelism(1)

        internal suspend fun <T> withNativeLifecycleLock(block: suspend () -> T): T =
            nativeLifecycleLock.withLock { block() }
    }
}
