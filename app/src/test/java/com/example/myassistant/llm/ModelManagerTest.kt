package com.example.myassistant.llm

import com.example.myassistant.ui.bundleStatusLabel
import com.example.myassistant.ui.selectedInstalled
import com.example.myassistant.core.FakeLlmEngine
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.LlmException
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * T-051 acceptance tests (a)-(f) plus the timer-restart and preload rules.
 * Uses the injected scope (runTest's backgroundScope) so `delay()` runs on virtual time;
 * the timeout is kept small so the same tests also run on a real-time harness.
 */
class ModelManagerTest {

    private val dir: File = Files.createTempDirectory("models").toFile()
    private val idle = 200L

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun TestScope.manager(
        engine: LlmEngine,
        timeout: Flow<Long> = flowOf(idle),
    ): ModelManager = ModelManager(
        engineFactory = { engine },
        scope = backgroundScope,
        modelsDir = dir,
        idleTimeout = timeout,
    ).also { runCurrent() } // let the init collector apply the timeout flow

    /** A fake whose stream pauses mid-generation until the test opens the gate. */
    private class GatedFake(private val gate: CompletableDeferred<Unit>) : LlmEngine {
        var unloadCount = 0
            private set
        private var loaded = false
        override val isLoaded: Boolean get() = loaded
        override suspend fun load() { loaded = true }
        override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flow {
            load()
            emit("start ")
            gate.await()
            emit("end")
        }
        override fun unload() { loaded = false; unloadCount++ }
    }

    @Test
    fun secondaryBundleDoesNotMakeTheSelectedDefaultReadyAndReleasePreservesSelection() = runTest {
        val manager = manager(FakeLlmEngine(listOf("ok")))
        val secondary = ModelCatalog.GEMMA3_1B
        manager.modelFile(secondary).writeText("demo")
        val files = ModelCatalog.all.map { com.example.myassistant.ui.ModelStatus(it, manager.isInstalled(it)) }
        assertFalse(files.selectedInstalled(manager.selection.value.id))
        manager.switchTo(secondary)
        assertTrue(files.selectedInstalled(manager.selection.value.id))
        manager.llm.load()
        assertEquals("Loaded", bundleStatusLabel(true, true, manager.llm.isLoaded))
        assertTrue(manager.unloadAndAwait())
        assertEquals(secondary, manager.selection.value)
        assertEquals("Selected · idle", bundleStatusLabel(true, true, manager.llm.isLoaded))
        assertEquals("Installed", bundleStatusLabel(false, true, true))
        assertEquals("Selected · missing", bundleStatusLabel(true, false, false))
    }

    @Test
    fun explicit_release_refuses_active_turn_then_allows_a_fresh_load() = runTest {
        val gate = CompletableDeferred<Unit>()
        val fake = GatedFake(gate)
        val manager = manager(fake)
        val turn = launch { manager.llm.generate("test") }
        runCurrent()
        assertFalse(manager.unloadAndAwait())
        assertTrue(fake.isLoaded)
        gate.complete(Unit)
        turn.join()
        assertTrue(manager.unloadAndAwait())
        assertFalse(fake.isLoaded)
        manager.llm.load()
        assertTrue(fake.isLoaded)
    }

    @Test
    fun vision_owns_model_until_its_session_finishes() = runTest {
        val fake = FakeLlmEngine(listOf("ok"))
        val manager = manager(fake)
        manager.llm.generate("Use the cached text engine")
        val started = CompletableDeferred<Unit>()
        val done = CompletableDeferred<Unit>()
        val job = launch {
            assertEquals("vision result", manager.withVisionModel { selected ->
                assertEquals(manager.modelFile(manager.active), selected)
                assertFalse(fake.isLoaded)
                started.complete(Unit)
                done.await()
                "vision result"
            })
        }
        started.await()

        assertTrue(runCatching { manager.llm.generate("Would load another engine") }.exceptionOrNull() is LlmException)
        assertEquals(null, manager.withVisionModel { error("A second vision session must not start") })
        assertEquals(1, fake.loadCount)

        done.complete(Unit)
        job.join()
        assertEquals("ok", manager.llm.generate("Text is available again"))
        assertEquals(2, fake.loadCount)
    }

    @Test
    fun busy_text_prevents_vision_and_cancelled_vision_releases_reservation() = runTest {
        val textGate = CompletableDeferred<Unit>()
        val fake = GatedFake(textGate)
        val manager = manager(fake)
        val textJob = launch { manager.llm.generate("Text generation") }
        runCurrent()
        assertEquals(null, manager.withVisionModel { error("Do not interrupt a running text turn") })
        assertEquals(0, fake.unloadCount)

        textGate.complete(Unit)
        textJob.join()
        val started = CompletableDeferred<Unit>()
        val visionJob = launch {
            manager.withVisionModel {
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()
        assertEquals(1, fake.unloadCount)
        visionJob.cancelAndJoin()

        assertEquals("start end", manager.llm.generate("Try again after cancellation"))
        assertEquals("vision can start again", manager.withVisionModel { "vision can start again" })
    }

    // (a) first generate triggers load once; a second generate reuses the loaded model.
    @Test
    fun first_generate_loads_once() = runTest {
        val fake = FakeLlmEngine(listOf("Hello ", "world."))
        val manager = manager(fake)
        assertEquals("Hello world.", manager.llm.generate("hi"))
        assertEquals(1, fake.loadCount)
        manager.llm.generate("again")
        assertEquals(1, fake.loadCount)
    }

    // (b) unload fires after the idle timeout, not before.
    @Test
    fun idle_timeout_unloads() = runTest {
        val fake = FakeLlmEngine(listOf("ok"))
        val manager = manager(fake)
        manager.llm.generate("hi")
        assertTrue(fake.isLoaded)
        // 100 ms margin (not 1 ms) so the test also holds on a real-time harness where
        // runCurrent() yields instead of being instantaneous; virtual time is exact either way.
        advanceTimeBy(idle - 100)
        runCurrent()
        assertTrue("must stay loaded before the timeout", fake.isLoaded)
        advanceTimeBy(150)
        runCurrent()
        assertFalse("must unload after the timeout", fake.isLoaded)
    }

    // The idle timer restarts when a generation finishes.
    @Test
    fun generation_restarts_idle_timer() = runTest {
        val fake = FakeLlmEngine(listOf("ok"))
        val manager = manager(fake)
        manager.llm.generate("one")
        advanceTimeBy(idle - 100)
        runCurrent()
        manager.llm.generate("two") // resets the countdown
        advanceTimeBy(idle - 100)
        runCurrent()
        assertTrue("second generation must restart the timer", fake.isLoaded)
        advanceTimeBy(200)
        runCurrent()
        assertFalse(fake.isLoaded)
    }

    // (c) no unload while generating: neither the idle timer nor trim-memory may unload mid-stream.
    @Test
    fun no_unload_while_generating() = runTest {
        val gate = CompletableDeferred<Unit>()
        val fake = GatedFake(gate)
        val manager = manager(fake)
        val output = StringBuilder()
        backgroundScope.launch { output.append(manager.llm.generate("hi")) }
        runCurrent() // stream emits "start " and pauses at the gate
        assertTrue(fake.isLoaded)
        advanceTimeBy(idle * 2)
        runCurrent()
        assertTrue("idle timer must not unload mid-generation", fake.isLoaded)
        manager.onTrimMemory(80) // TRIM_MEMORY_COMPLETE while busy
        assertEquals(0, fake.unloadCount)
        gate.complete(Unit)
        runCurrent()
        assertEquals("start end", output.toString())
        advanceTimeBy(idle + 50)
        runCurrent()
        assertFalse("idle countdown starts after the generation finishes", fake.isLoaded)
    }

    @Test
    fun defer_critical_trim_until_last_user_finishes_even_when_pinned() = runTest {
        val gate = CompletableDeferred<Unit>()
        val fake = GatedFake(gate)
        val manager = ModelManager(
            { fake }, backgroundScope, dir, unlockRamRestriction = flowOf(true),
        )
        val first = launch { manager.llm.generate("one") }
        val second = launch { manager.llm.generate("two") }
        runCurrent()
        manager.onTrimMemory(15)
        first.cancelAndJoin()
        assertTrue(fake.isLoaded)
        gate.complete(Unit)
        second.join()
        assertEquals(1, fake.unloadCount)
        assertFalse(fake.isLoaded)
        assertEquals("start end", manager.llm.generate("next"))
        assertTrue(fake.isLoaded)
    }

    @Test
    fun switching_off_keep_warm_restarts_idle_timer() = runTest {
        val pinned = kotlinx.coroutines.flow.MutableStateFlow(true)
        val fake = FakeLlmEngine(listOf("ok"))
        val manager = ModelManager(
            { fake }, backgroundScope, dir, flowOf(idle), unlockRamRestriction = pinned,
        )
        runCurrent()
        manager.llm.generate("test")
        advanceTimeBy(2 * idle)
        assertTrue(fake.isLoaded)
        pinned.value = false
        runCurrent()
        advanceTimeBy(idle + 50)
        runCurrent()
        assertFalse(fake.isLoaded)
    }

    // (d) onTrimMemory at RUNNING_CRITICAL (15) unloads when idle.
    @Test
    fun trim_running_critical_unloads_when_idle() = runTest {
        val fake = FakeLlmEngine(listOf("ok"))
        val manager = manager(fake)
        manager.llm.generate("hi")
        manager.onTrimMemory(15) // ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        assertFalse(fake.isLoaded)
    }

    // (d, negative) mild pressure below BACKGROUND must NOT unload.
    @Test
    fun trim_mild_pressure_keeps_model() = runTest {
        val fake = FakeLlmEngine(listOf("ok"))
        val manager = manager(fake)
        manager.llm.generate("hi")
        manager.onTrimMemory(10) // RUNNING_LOW
        manager.onTrimMemory(20) // UI_HIDDEN
        assertTrue(fake.isLoaded)
    }

    // (d) BACKGROUND (40) and above unload when idle.
    @Test
    fun trim_background_unloads_when_idle() = runTest {
        val fake = FakeLlmEngine(listOf("ok"))
        val manager = manager(fake)
        manager.llm.generate("hi")
        manager.onTrimMemory(40) // TRIM_MEMORY_BACKGROUND
        assertFalse(fake.isLoaded)
    }

    // (e) switchTo unloads the previous model; the next generate uses the new engine.
    @Test
    fun switch_to_unloads_previous_model() = runTest {
        val first = FakeLlmEngine(listOf("first"))
        val second = FakeLlmEngine(listOf("second"))
        val created = mutableListOf<File>()
        val manager = ModelManager(
            engineFactory = { file -> created += file; if (created.size == 1) first else second },
            scope = backgroundScope,
            modelsDir = dir,
            idleTimeout = flowOf(idle),
        ).also { runCurrent() }
        manager.llm.generate("hi")
        assertTrue(first.isLoaded)
        manager.switchTo(ModelCatalog.GEMMA3_1B)
        assertFalse("previous model must be unloaded", first.isLoaded)
        assertEquals(ModelCatalog.GEMMA3_1B, manager.active)
        assertEquals("second", manager.llm.generate("hi"))
        assertEquals(File(dir, ModelCatalog.GEMMA3_1B.fileName), created.last())
    }

    // (e, guard) switching mid-generation is rejected instead of unloading a busy engine.
    @Test
    fun switch_to_while_busy_throws() = runTest {
        val gate = CompletableDeferred<Unit>()
        val manager = manager(GatedFake(gate))
        backgroundScope.launch { runCatching { manager.llm.generate("hi") } }
        runCurrent()
        try {
            manager.switchTo(ModelCatalog.GEMMA3_1B)
            fail("expected IllegalStateException")
        } catch (expected: IllegalStateException) {
            // ok
        }
        gate.complete(Unit)
        runCurrent()
    }

    // (f) verify() fails on a missing file.
    @Test
    fun verify_fails_on_missing_file() = runTest {
        val manager = manager(FakeLlmEngine(listOf("ok")))
        assertFalse(manager.verify(ModelCatalog.E2B))
        assertFalse(manager.isInstalled(ModelCatalog.E2B))
    }

    @Test
    fun staged_private_model_is_used_on_the_next_generation() = runTest {
        val privateDir = File(dir, "internal").apply { mkdirs() }
        val info = ModelCatalog.DEFAULT
        val external = File(dir, info.fileName).apply { writeText("external") }
        val opened = mutableListOf<File>()
        val manager = ModelManager(
            engineFactory = { file ->
                opened += file
                FakeLlmEngine(listOf(file.readText()))
            },
            scope = backgroundScope,
            modelsDir = dir,
            internalModelsDir = privateDir,
        )
        assertEquals("external", manager.llm.generate("test"))

        val staged = File(privateDir, info.fileName).apply { writeText("private") }
        assertEquals("private", manager.llm.generate("test"))
        assertEquals(listOf(external, staged), opened)
    }

    // (f) an empty file is not a valid model either.
    @Test
    fun verify_fails_on_empty_file() = runTest {
        val manager = manager(FakeLlmEngine(listOf("ok")))
        File(dir, ModelCatalog.E2B.fileName).writeBytes(ByteArray(0))
        assertFalse(manager.verify(ModelCatalog.E2B))
        assertFalse(manager.isInstalled(ModelCatalog.E2B))
    }

    // No published checksum: exists && size > 0 passes.
    @Test
    fun verify_passes_without_checksum_when_nonempty() = runTest {
        val manager = manager(FakeLlmEngine(listOf("ok")))
        val unknown = ModelCatalog.GEMMA3_1B
        File(dir, unknown.fileName).writeBytes(ByteArray(16) { 1 })
        assertTrue(manager.verify(unknown))
        assertTrue(manager.isInstalled(unknown))
        assertEquals(ModelManager.Integrity.NO_REFERENCE, manager.integrity(unknown))
    }

    @Test fun installed_is_distinct_from_verified_and_does_not_load_engine() = runTest {
        val engine = FakeLlmEngine(listOf("ok"))
        val manager = manager(engine)
        assertEquals(ModelManager.Integrity.MISSING, manager.integrity(ModelCatalog.E2B))
        File(dir, ModelCatalog.E2B.fileName).writeText("incomplete")
        assertTrue(manager.isInstalled(ModelCatalog.E2B))
        assertFalse(manager.verify(ModelCatalog.E2B))
        assertEquals(ModelManager.Integrity.DIFFERENT, manager.integrity(ModelCatalog.E2B))
        assertFalse(engine.isLoaded)
    }

    // With a checksum: matching SHA-256 passes, a wrong one fails.
    @Test
    fun verify_checks_sha256_when_published() = runTest {
        val manager = manager(FakeLlmEngine(listOf("ok")))
        val bytes = "pretend model weights".toByteArray()
        File(dir, "m.bin").writeBytes(bytes)
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val good = ModelInfo("m", "m.bin", sha256 = sha)
        val bad = ModelInfo("m", "m.bin", sha256 = "0".repeat(64))
        assertTrue(manager.verify(good))
        assertFalse(manager.verify(bad))
    }

    // preload() loads without a generation; a preloaded-but-unused model still idle-unloads.
    @Test
    fun preload_loads_then_idle_unloads() = runTest {
        val fake = FakeLlmEngine(listOf("ok"))
        val manager = manager(fake)
        manager.preload()
        runCurrent()
        assertTrue(fake.isLoaded)
        assertEquals(1, fake.loadCount)
        advanceTimeBy(idle + 50)
        runCurrent()
        assertFalse(fake.isLoaded)
    }

    // preload() must not crash when the engine cannot load (e.g. PendingLlmEngine before T-052).
    @Test
    fun preload_swallows_load_failure() = runTest {
        val broken = object : LlmEngine {
            override val isLoaded: Boolean = false
            override suspend fun load() { throw LlmException("runtime not wired") }
            override fun generateStream(prompt: String, maxTokens: Int): Flow<String> =
                flow { throw LlmException("runtime not wired") }
            override fun unload() {}
        }
        val manager = manager(broken)
        manager.preload()
        runCurrent()
        assertFalse(manager.llm.isLoaded)
    }

    // The timeout comes from the injected settings flow (D11: global, default 10 min).
    @Test
    fun idle_timeout_comes_from_settings_flow() = runTest {
        val fake = FakeLlmEngine(listOf("ok"))
        val manager = manager(fake, timeout = flowOf(123L))
        assertEquals(123L, manager.idleTimeoutMs)
        val defaulted = ModelManager({ fake }, backgroundScope, dir).also { runCurrent() }
        assertEquals(10L * 60 * 1000, defaulted.idleTimeoutMs)
    }

    @Test
    fun unlock_ram_keeps_model_loaded_across_trim_and_idle() = runTest {
        val fake = FakeLlmEngine(listOf("ok"))
        val manager = ModelManager(
            engineFactory = { fake },
            scope = backgroundScope,
            modelsDir = dir,
            idleTimeout = flowOf(idle),
            unlockRamRestriction = flowOf(true),
        ).also { runCurrent() }
        manager.llm.generate("hi")
        assertTrue(fake.isLoaded)
        manager.onTrimMemory(40)
        assertTrue("unlocked RAM ignores background trim", fake.isLoaded)
        advanceTimeBy(idle * 3)
        runCurrent()
        assertTrue("unlocked RAM ignores idle unload", fake.isLoaded)
        manager.onTrimMemory(15)
        assertFalse("critical OS memory pressure must still unload when idle", fake.isLoaded)
    }
}
