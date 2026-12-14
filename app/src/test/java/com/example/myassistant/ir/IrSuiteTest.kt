package com.example.myassistant.ir

import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.skills.DeviceSkill
import com.example.myassistant.skills.IrSkill
import com.example.myassistant.skills.LocalToolRegistry
import com.example.myassistant.skills.phoneSkillDelegation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IrSuiteTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun nec_and_samsung32_encoders_produce_valid_waveforms() {
        val nec = IrEncoders.encode(IrSignal("Power", IrProtocol.NEC, address = 0x04, command = 0x08))
        assertEquals(38_000, nec.frequencyHz)
        assertEquals(9_000, nec.patternUs[0])
        assertEquals(4_500, nec.patternUs[1])
        assertEquals(67, nec.patternUs.size) // header(2) + 32*2 + stop(1)

        val samsung = IrEncoders.encode(IrSignal("Power", IrProtocol.Samsung32, address = 0x07, command = 0x02))
        assertEquals(38_000, samsung.frequencyHz)
        assertEquals(4_500, samsung.patternUs[0])
        assertEquals(4_500, samsung.patternUs[1])
        assertEquals(67, samsung.patternUs.size)
    }

    @Test
    fun sirc_rc5_rc6_and_raw_encoders_produce_expected_carrier_and_leaders() {
        val sirc = IrEncoders.encode(IrSignal("Power", IrProtocol.SIRC, address = 0x01, command = 0x15))
        assertEquals(40_000, sirc.frequencyHz)
        assertEquals(2_400, sirc.patternUs[0])
        assertTrue(sirc.patternUs.size > 50) // 3 repeated Sony frames

        val rc5 = IrEncoders.encode(IrSignal("Power", IrProtocol.RC5, address = 0x00, command = 0x0C))
        assertEquals(36_000, rc5.frequencyHz)
        assertTrue(rc5.patternUs.all { it > 0 })

        val rc6 = IrEncoders.encode(IrSignal("Power", IrProtocol.RC6, address = 0x00, command = 0x0C))
        assertEquals(36_000, rc6.frequencyHz)
        assertEquals(2_664, rc6.patternUs[0]) // 6 * 444 us leader

        val raw = IrEncoders.encode(IrSignal("Custom", IrProtocol.RAW, frequency = 38_000, rawData = intArrayOf(9000, 4500, 560)))
        assertEquals(38_000, raw.frequencyHz)
        assertEquals(3, raw.patternUs.size)
    }

    @Test
    fun flipper_ir_parser_and_serializer_round_trip_parsed_and_raw_signals() {
        val flipperText = """
            Filetype: IR signals file
            Version: 1
            #
            name: Power
            type: parsed
            protocol: NEC
            address: 04 00 00 00
            command: 08 00 00 00
            #
            name: Custom_Fan
            type: raw
            frequency: 38000
            duty_cycle: 0.330000
            data: 9000 4500 560 560 560
        """.trimIndent()

        val parsed = FlipperIrFormat.parse(flipperText)
        assertEquals(2, parsed.size)
        assertEquals("Power", parsed[0].name)
        assertEquals(IrProtocol.NEC, parsed[0].protocol)
        assertEquals(0x04L, parsed[0].address)
        assertEquals(0x08L, parsed[0].command)
        assertEquals(IrProtocol.RAW, parsed[1].protocol)
        assertEquals(5, parsed[1].rawData.size)

        val serialized = FlipperIrFormat.serialize("Test TV", parsed)
        val reparsed = FlipperIrFormat.parse(serialized)
        assertEquals(parsed, reparsed)
    }

    @Test
    fun ir_remote_store_imports_persists_matches_and_deletes() = runTest {
        val store = IrRemoteStore(temp.newFolder())
        val flipperText = """
            Filetype: IR signals file
            Version: 1
            #
            name: Power
            type: parsed
            protocol: Samsung32
            address: 07 00 00 00
            command: 02 00 00 00
        """.trimIndent()

        val imported = checkNotNull(store.importFlipperIr("Bedroom TV", "TV", flipperText))
        assertEquals("Bedroom TV", imported.name)
        assertEquals(1, store.list().size)
        assertNotNull(store.findMatching("bedroom tv"))
        assertTrue(store.delete(imported.id))
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun sweep_candidates_and_frequency_clamping_work_cleanly() {
        assertTrue(IrDatabase.sweepCandidates("TV").size >= 8)
        assertTrue(IrDatabase.sweepCandidates("Fan").isNotEmpty())
        assertEquals(38_000, AndroidIrTransmitter.fitFrequency(38_000, listOf(36_000..40_000)))
        assertEquals(38_000, AndroidIrTransmitter.fitFrequency(40_000, listOf(30_000..38_000)))
    }

    @Test
    fun ir_skill_routes_appliance_commands_without_colliding_with_device_skill() = runTest {
        val sent = mutableListOf<IrSignal>()
        var openedCategory: String? = "unset"
        val hardware = object : IrHardware {
            override val isSupported = true
            override val carrierRanges = listOf(36_000..40_000)
            override suspend fun transmit(signal: IrSignal): Result<IrWaveform> {
                sent += signal
                return Result.success(IrEncoders.encode(signal))
            }
        }
        val store = IrRemoteStore(temp.newFolder())
        val irSkill = IrSkill(hardware, store) { cat -> openedCategory = cat }
        val deviceSkill = DeviceSkill()
        val router = SkillRouter(listOf(irSkill, deviceSkill))

        val tvOff = router.handle(stubContext, Utterance("Toggle Samsung TV"))
        assertTrue(tvOff.spoken.contains("Samsung TV"))
        assertEquals(IrProtocol.Samsung32, sent.single().protocol)

        val muteFan = router.handle(stubContext, Utterance("Fan speed up"))
        assertTrue(muteFan.spoken.contains("Speed+"))
        assertEquals(2, sent.size)

        val open = router.handle(stubContext, Utterance("Open IR remote"))
        assertTrue(open.spoken.contains("Opening IR Remote"))
        assertNull(openedCategory)

        val sweep = router.handle(stubContext, Utterance("Sweep TV"))
        assertTrue(sweep.spoken.contains("Auto-Sweep"))
        assertEquals("TV", openedCategory)

        // Generic power without a selected remote must never fan out to several devices.
        sent.clear()
        val unidentified = router.handle(stubContext, Utterance("Turn off the TV"))
        assertTrue(unidentified.spoken.contains("identify one IR remote"))
        assertTrue(sent.isEmpty())

        // HAL preparation pads odd patterns to even count and repeats single-shot frames.
        val necWave = IrEncoders.encode(IrSignal("Power", IrProtocol.NEC, 0x04, 0x08))
        val hal = AndroidIrTransmitter.prepareForHal(necWave, IrProtocol.NEC)
        assertEquals(0, hal.size % 2)
        assertEquals(136, hal.size)

        // DeviceSkill commands must not match IrSkill.
        assertNull(irSkill.match(Utterance("Open Spotify")))
        assertNull(irSkill.match(Utterance("Turn on flashlight")))
        assertNull(irSkill.match(Utterance("Volume up")))
    }

    @Test
    fun ir_power_uses_only_the_named_discrete_code_for_one_remote() = runTest {
        val sent = mutableListOf<IrSignal>()
        val hardware = recordingIr(sent)
        val store = IrRemoteStore(temp.newFolder())
        val on = IrSignal("Power_On", IrProtocol.NEC, 0x04, 0x01)
        val off = IrSignal("Power_Off", IrProtocol.NEC, 0x04, 0x02)
        val toggle = IrSignal("Power", IrProtocol.NEC, 0x04, 0x03)
        store.save(IrRemoteProfile("living", "Living Room TV", "TV", "Test", listOf(on, off, toggle)))
        store.save(IrRemoteProfile("bedroom", "Bedroom TV", "TV", "Other", listOf(toggle)))
        val skill = IrSkill(hardware, store)
        val router = SkillRouter(listOf(skill))

        assertTrue(router.handle(stubContext, Utterance("Turn off the TV")).spoken.contains("identify one IR remote"))
        assertTrue(router.handle(stubContext, Utterance("Turn on Bedroom TV")).spoken.contains("separate power on"))
        assertTrue(sent.isEmpty())

        assertTrue(router.handle(stubContext, Utterance("Could you turn the Living Room TV on?")).spoken.contains("Power_On"))
        assertTrue(router.handle(stubContext, Utterance("Living Room TV power off")).spoken.contains("Power_Off"))
        assertTrue(router.handle(stubContext, Utterance("Send IR power to Living Room TV")).spoken.contains("Power"))
        assertEquals(listOf(on, off, toggle), sent)
    }

    @Test
    fun ir_rejects_negation_questions_unrelated_phrases_and_mislabeled_toggles() = runTest {
        val sent = mutableListOf<IrSignal>()
        val store = IrRemoteStore(temp.newFolder())
        val toggle = IrSignal("Power", IrProtocol.NEC, 0x04, 0x08)
        store.save(IrRemoteProfile("test", "Test TV", "TV", "Test", listOf(toggle, toggle.copy(name = "Power On"), toggle.copy(name = "Power Off"))))
        val skill = IrSkill(recordingIr(sent), store)
        listOf(
            "Don't turn off the TV", "Do not mute the TV", "Never send IR Power to Test TV",
            "How do I turn off the TV?", "What happens when you mute the TV?",
            "Mute the TV tomorrow", "Turn on the TV only if I ask later",
            "Turn on flashlight", "Open Spotify", "Volume up", "I want to know how to toggle the TV",
        ).forEach { assertNull(it, skill.match(Utterance(it))) }
        val router = SkillRouter(listOf(skill))
        assertTrue(router.handle(stubContext, Utterance("Turn off Test TV")).spoken.contains("didn't send a toggle"))
        assertTrue(router.handle(stubContext, Utterance("Turn on Test TV")).spoken.contains("didn't send a toggle"))
        assertTrue(sent.isEmpty())
        router.handle(stubContext, Utterance("Toggle Test TV"))
        assertEquals(listOf(toggle), sent)
    }

    @Test
    fun delegated_ir_cannot_turn_an_unmatched_or_different_request_into_a_transmission() = runTest {
        val sent = mutableListOf<IrSignal>()
        val skill = IrSkill(recordingIr(sent), IrRemoteStore(temp.newFolder()))
        val registry = LocalToolRegistry(phoneSkillDelegation(listOf(skill)))
        val proposal = """{"intent":"phone_skill","skill":"ir_remote","command":"toggle Samsung TV"}"""
        suspend fun respond(text: String) = registry.dispatch(proposal, stubContext, Utterance(text), text)
        assertNull(respond("Don't toggle Samsung TV"))
        assertNull(respond("How do I toggle Samsung TV?"))
        assertNull(respond("Turn off Samsung TV"))
        assertNull(respond("Toggle LG TV"))
        assertTrue(sent.isEmpty())
        assertNotNull(respond("Please toggle Samsung TV"))
        assertEquals(1, sent.size)
    }

    @Test
    fun macro_reports_only_steps_with_successful_transmissions() = runTest {
        val sent = mutableListOf<IrSignal>()
        val store = IrRemoteStore(temp.newFolder())
        val signal = IrSignal("Power", IrProtocol.NEC, 0x04, 0x08)
        store.save(IrRemoteProfile("test", "Test TV", "TV", "Test", listOf(signal)))
        val macros = IrMacroStore(temp.newFolder())
        macros.save(IrMacro("", "cinema", listOf(IrMacroStep("Test TV", "Power"), IrMacroStep("Test TV", "unknown"))))
        val router = SkillRouter(listOf(IrSkill(recordingIr(sent), store, macros)))
        val result = router.handle(stubContext, Utterance("run ir macro cinema"))
        assertEquals(listOf(signal), sent)
        assertTrue(result.spoken.contains("1 of 2"))
    }

    private fun recordingIr(sent: MutableList<IrSignal>) = object : IrHardware {
        override val isSupported = true
        override val carrierRanges = listOf(36_000..40_000)
        override suspend fun transmit(signal: IrSignal): Result<IrWaveform> {
            sent += signal
            return Result.success(IrEncoders.encode(signal))
        }
    }

    @Test
    fun ir_skill_reports_cleanly_when_no_ir_hardware_exists() = runTest {
        val noIr = object : IrHardware {
            override val isSupported = false
            override val carrierRanges = emptyList<IntRange>()
            override suspend fun transmit(signal: IrSignal) = Result.failure<IrWaveform>(IllegalStateException("no ir"))
        }
        val skill = IrSkill(noIr, IrRemoteStore(temp.newFolder()))
        val reply = skill.run(stubContext, Utterance("Turn off the TV"), checkNotNull(skill.match(Utterance("Turn off the TV"))))
        assertFalse(reply.spoken.isBlank())
        assertTrue(reply.spoken.contains("does not have a hardware IR blaster"))
    }
}
