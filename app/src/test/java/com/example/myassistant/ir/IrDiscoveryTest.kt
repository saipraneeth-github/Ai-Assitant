package com.example.myassistant.ir

import com.example.myassistant.ui.IrRemoteController
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class IrDiscoveryTest {
    @get:Rule val files = TemporaryFolder()

    @Test
    fun optical_response_requires_three_consecutive_local_changes() {
        val detection = IrOpticalResponse(IrOpticalSample(target = 32, surroundings = 90))
        assertFalse(detection.observe(IrOpticalSample(target = 63, surroundings = 121)))
        assertFalse(detection.observe(IrOpticalSample(target = 65, surroundings = 90)))
        assertFalse(detection.observe(IrOpticalSample(target = 34, surroundings = 91)))
        repeat(2) { assertFalse(detection.observe(IrOpticalSample(target = 66, surroundings = 92))) }
        assertTrue(detection.observe(IrOpticalSample(target = 68, surroundings = 93)))
    }

    @Test
    fun optical_response_also_detects_a_light_that_turns_off() {
        val detection = IrOpticalResponse(IrOpticalSample(target = 180, surroundings = 60))
        repeat(2) { assertFalse(detection.observe(IrOpticalSample(target = 125, surroundings = 61))) }
        assertTrue(detection.observe(IrOpticalSample(target = 124, surroundings = 60)))
    }

    @Test
    fun volume_sweep_uses_the_imported_profile_and_a_different_button_for_verification() {
        val power = IrSignal("Power", IrProtocol.NEC, 4, 8)
        val volume = IrSignal("Vol_up", IrProtocol.NEC, 4, 2)
        val mute = IrSignal("Mute", IrProtocol.NEC, 4, 9)
        val profile = IrRemoteProfile("imported", "Imported TV", "TV", "Imported", listOf(power, volume, mute))

        val probe = discoveryProbes("TV", IrProbeButton.VOLUME_UP, listOf(profile)).single()
        assertEquals(profile, probe.profile)
        assertEquals(volume, probe.signal)
        assertEquals(mute, probe.verificationButton)
        assertTrue(discoveryProbes("Fan", IrProbeButton.VOLUME_UP, listOf(profile)).isEmpty())
    }

    @Test
    fun alternate_power_codes_save_as_the_exact_transmitted_signal() {
        val probe = discoveryProbes("TV", IrProbeButton.POWER, IrDatabase.builtInProfiles)
            .first { it.profile.brand == "Hisense" }
        assertEquals(listOf(probe.signal), probe.profile.signals)
        assertNull(probe.verificationButton)
    }

    @Test
    fun bundled_profiles_each_have_a_transmittable_power_probe() {
        val catalog = File("src/main/assets/ir_catalog")
        for (category in IrDatabase.categories) {
            val profiles = catalog.resolve(category).listFiles { file -> file.extension == "ir" }.orEmpty()
            assertTrue("No catalog profiles for $category", profiles.isNotEmpty())
            for (file in profiles) {
                val signal = FlipperIrFormat.parse(file.readText()).firstOrNull(IrProbeButton.POWER::matches)
                    ?: error("No supported power button in ${file.name}")
                assertTrue(file.name, IrEncoders.encode(signal).totalDurationUs in 1L until 2_000_000L)
            }
        }
    }

    @Test
    fun camera_response_stops_the_sweep_before_the_next_signal() = runTest {
        val power = IrSignal("Power", IrProtocol.NEC, 4, 8)
        val mute = IrSignal("Mute", IrProtocol.NEC, 4, 9)
        val remote = IrRemoteProfile("fixture", "Fixture TV", "TV", "Fixture", listOf(power, mute))
        val sent = mutableListOf<IrSignal>()
        val spoken = mutableListOf<String>()
        val hardware = object : IrHardware {
            override val isSupported = true
            override val carrierRanges = emptyList<IntRange>()
            override suspend fun transmit(signal: IrSignal): Result<IrWaveform> {
                sent += signal
                return Result.success(IrEncoders.encode(signal))
            }
        }
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val controller = IrRemoteController(
                irHardware = hardware,
                irRemoteStore = IrRemoteStore(files.newFolder()),
                irMacroStore = IrMacroStore(files.newFolder().resolve("macros.json")),
                scope = scope,
                openEvents = MutableSharedFlow(),
                catalogProfiles = { listOf(remote) },
                announceMatch = { spoken += it },
            )
            controller.startIrSweep("TV", IrProbeButton.POWER, 2_000L) {
                IrOpticalSample(target = if (sent.isEmpty()) 32 else 80, surroundings = 96)
            }
            advanceUntilIdle()

            assertEquals(listOf(power), sent)
            assertFalse(controller.irSweepState.value.running)
            assertEquals("Mute", controller.irSweepState.value.verificationButton)
            assertEquals(listOf(controller.irSweepState.value.matchPrompt), spoken)
        } finally {
            scope.cancel()
        }
    }
}
