package com.example.myassistant.llm

import com.example.myassistant.BuildConfig
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import java.io.File
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Debug-only Gate L probe (T-084). Attempts a single image+text turn against the installed bundle
 * using the LiteRT-LM multimodal API (`Content.ImageFile` + `Contents.of`, `visionBackend`). It never
 * runs in release builds and writes nothing to disk except a transient test PNG in the cache dir.
 *
 * UNVERIFIED on-device: the exact `sendMessage(Contents)` overload and whether the E2B bundle exposes
 * a vision modality must be confirmed by the owner on the iQOO 12. The pure verdict mapping lives in
 * [GateL] and is unit-tested; this probe only classifies the runtime outcome.
 */
object MultimodalGate {
    /** Gate L is a debug-only feasibility check. */
    fun isAvailable(): Boolean = BuildConfig.DEBUG

    suspend fun probe(modelFile: File, cacheDir: File): GateLOutcome = withContext(Dispatchers.IO) {
        if (!modelFile.isFile || modelFile.length() == 0L) return@withContext GateLOutcome.NO_MODEL
        val image = File(cacheDir, "gate-l-test.png")
        try {
            image.writeBytes(solidPng(8, 8, 0xE0, 0x40, 0x40))
        } catch (e: Exception) {
            return@withContext GateLOutcome.MODEL_ERROR
        }
        LiteRtLlmEngine.withNativeLifecycleLock {
            val rtCacheDir = File(cacheDir, "gate_l_rt").apply { mkdirs() }
            var engine: Engine? = null
            try {
                engine = Engine(
                    EngineConfig(
                        modelPath = modelFile.absolutePath,
                        backend = Backend.CPU(),
                        maxNumTokens = 2048,
                        cacheDir = rtCacheDir.absolutePath,
                        visionBackend = Backend.CPU(),
                    ),
                )
                Engine.setNativeMinLogSeverity(LogSeverity.ERROR)
                try {
                    engine.initialize()
                } finally {
                    Engine.setNativeMinLogSeverity(LogSeverity.INFINITY)
                }
                val conversation = engine.createConversation(ConversationConfig(automaticToolCalling = false))
                try {
                    val reply = conversation.sendMessage(
                        Contents.of(
                            Content.ImageFile(image.absolutePath),
                            Content.Text("Describe this image in one short sentence."),
                        ),
                    )
                    if (reply.toString().trim().isNotEmpty()) GateLOutcome.ACCEPTED else GateLOutcome.MODEL_ERROR
                } finally {
                    runCatching { conversation.close() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: LinkageError) {
                GateLOutcome.RUNTIME_UNAVAILABLE
            } catch (e: Exception) {
                GateL.classifyError(e.message)
            } finally {
                runCatching { engine?.close() }
                runCatching { image.delete() }
            }
        }
    }

    /** Builds a valid solid-color RGB PNG using Android-safe Deflater + CRC32 (no java.awt). */
    private fun solidPng(width: Int, height: Int, r: Int, g: Int, b: Int): ByteArray {
        val raw = ByteArray(height * (1 + width * 3))
        var p = 0
        repeat(height) {
            raw[p++] = 0 // filter: none
            repeat(width) {
                raw[p++] = r.toByte(); raw[p++] = g.toByte(); raw[p++] = b.toByte()
            }
        }
        val deflater = Deflater()
        deflater.setInput(raw)
        deflater.finish()
        val buffer = ByteArray(raw.size * 2 + 64)
        val compressed = ByteArray(deflater.deflate(buffer))
        deflater.end()

        val ihdr = ByteArray(13)
        fun putInt(offset: Int, value: Int) {
            ihdr[offset] = (value ushr 24).toByte(); ihdr[offset + 1] = (value ushr 16).toByte()
            ihdr[offset + 2] = (value ushr 8).toByte(); ihdr[offset + 3] = value.toByte()
        }
        putInt(0, width); putInt(4, height)
        ihdr[8] = 8; ihdr[9] = 2; ihdr[10] = 0; ihdr[11] = 0; ihdr[12] = 0

        val out = java.io.ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        fun chunk(type: String, data: ByteArray) {
            val len = ByteArray(4)
            len[0] = (data.size ushr 24).toByte(); len[1] = (data.size ushr 16).toByte()
            len[2] = (data.size ushr 8).toByte(); len[3] = data.size.toByte()
            out.write(len)
            val typeBytes = type.toByteArray(Charsets.US_ASCII)
            out.write(typeBytes); out.write(data)
            val crc = CRC32()
            crc.update(typeBytes); crc.update(data)
            val c = crc.value
            out.write(byteArrayOf((c ushr 24).toByte(), (c ushr 16).toByte(), (c ushr 8).toByte(), c.toByte()))
        }
        chunk("IHDR", ihdr)
        chunk("IDAT", compressed)
        chunk("IEND", ByteArray(0))
        return out.toByteArray()
    }
}
