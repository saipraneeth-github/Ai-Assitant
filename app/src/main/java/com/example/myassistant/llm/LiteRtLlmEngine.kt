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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class LiteRtLlmEngine(private val model: File, private val cacheDir: File) : LlmEngine {
    private val mutex = Mutex()

    @Volatile
    private var engine: Engine? = null

    override val isLoaded: Boolean get() = engine != null

    override suspend fun load() {
        withContext(worker) {
            mutex.withLock { loadIfNeeded() }
        }
    }

    override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flow {
        if (prompt.isBlank()) throw LlmException("Enter a prompt first.")
        if (maxTokens !in 1 until CONTEXT_TOKENS || prompt.length > MAX_PROMPT_LENGTH) {
            throw LlmException("prompt too long")
        }
        mutex.withLock {
            val loaded = loadIfNeeded()
            try {
                loaded.createConversation(ConversationConfig(automaticToolCalling = false)).use { conversation ->
                    emitAll(stream(conversation, prompt, maxTokens))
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
        if (!isLoaded) return
        runBlocking(worker) {
            mutex.withLock {
                val loaded = engine ?: return@withLock
                try {
                    loaded.close()
                } finally {
                    engine = null
                }
            }
        }
    }

    private fun loadIfNeeded(): Engine {
        engine?.let { return it }
        if (!model.isFile || model.length() == 0L) {
            throw LlmException("Install ${model.name} in the model directory first.")
        }
        try {
            // Native diagnostics can contain model inputs. Keep them out of Logcat.
            Engine.setNativeMinLogSeverity(LogSeverity.INFINITY)
            return Engine(
                EngineConfig(
                    modelPath = model.absolutePath,
                    backend = Backend.CPU(),
                    maxNumTokens = CONTEXT_TOKENS,
                    cacheDir = cacheDir.absolutePath,
                ),
            ).also {
                it.initialize()
                engine = it
            }
        } catch (_: LinkageError) {
            throw LlmException("The on-device runtime is unavailable on this device.")
        } catch (_: OutOfMemoryError) {
            throw LlmException("There isn't enough memory to load the model.")
        } catch (_: Exception) {
            throw LlmException("I couldn't load the model. Check that the file matches the runtime.")
        }
    }

    private fun stream(conversation: Conversation, prompt: String, maxTokens: Int): Flow<String> = flow {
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
                // The library's Flow adapter does not stop native inference on cancellation.
                // Keep the conversation and engine alive until the terminal callback.
                withContext(NonCancellable) {
                    runCatching { conversation.cancelProcess() }
                    finished.await()
                }
            }
        }
    }

    private fun generationFailure(error: Throwable): LlmException {
        val detail = error.message.orEmpty()
        val contextLimit = detail.contains("token", ignoreCase = true) &&
            listOf("max", "limit", "exceed", "too long", "context").any { detail.contains(it, ignoreCase = true) }
        return LlmException(if (contextLimit) "prompt too long" else "The model couldn't finish the response.")
    }

    private companion object {
        const val CONTEXT_TOKENS = 4096
        const val MAX_PROMPT_LENGTH = 32_768
        @OptIn(ExperimentalCoroutinesApi::class)
        val worker = Dispatchers.IO.limitedParallelism(1)
    }
}
