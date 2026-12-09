package com.example.myassistant.skills

import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.nlu.DeviceAction
import com.example.myassistant.nlu.DeviceParser
import com.example.myassistant.nlu.ListCommand
import com.example.myassistant.nlu.ListParser
import com.example.myassistant.nlu.NavigationParser
import com.example.myassistant.nlu.NoteCommand
import com.example.myassistant.nlu.NoteParser
import com.example.myassistant.nlu.WhatsAppParser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickUtilitySkillTest {
    @Test
    fun zero_llm_utilities_handle_bill_split_gst_discount_world_clock_and_random() = runTest {
        val skill = QuickUtilitySkill()
        val router = SkillRouter(listOf(skill))

        val split = router.handle(stubContext, Utterance("Hey Jarvis, split 2400 by 6"))
        assertEquals("2,400 split by 6 is 400 each.", split.spoken)

        val gst = router.handle(stubContext, Utterance("18% GST on 1500"))
        assertEquals("18% GST on 1,500 is 270, making the total 1,770.", gst.spoken)

        val discount = router.handle(stubContext, Utterance("20% off 500"))
        assertEquals("20% off 500 saves 100. Final price is 400.", discount.spoken)

        val coin = router.handle(stubContext, Utterance("flip a coin"))
        assertTrue(coin.spoken == "Heads." || coin.spoken == "Tails.")

        val london = router.handle(stubContext, Utterance("what time is it in London?"))
        assertTrue(london.spoken.contains("in London."))
    }

    @Test
    fun expanded_device_and_nlu_parsers_match_natural_phrases() {
        assertEquals(DeviceAction.BATTERY_STATUS, DeviceParser.parse("how much battery is left?")?.action)
        assertEquals(DeviceAction.STORAGE_STATUS, DeviceParser.parse("how much storage is free?")?.action)
        assertEquals(DeviceAction.RINGER_SILENT, DeviceParser.parse("put my phone on silent")?.action)
        assertEquals(DeviceAction.DND_ON, DeviceParser.parse("turn on do not disturb")?.action)
        assertEquals(DeviceAction.BRIGHTNESS_LOW, DeviceParser.parse("dim the screen")?.action)
        assertEquals(DeviceAction.VOLUME_UP, DeviceParser.parse("louder")?.action)
        assertEquals(DeviceAction.OPEN_CAMERA, DeviceParser.parse("take a selfie")?.action)

        assertEquals("petrol bunk", NavigationParser.parse("nearest petrol bunk"))
        assertEquals(ListCommand.Op.ADD, ListParser.parse("put milk on my groceries")?.op)
        assertEquals(ListCommand.Op.CHECK, ListParser.parse("bought milk")?.op)
        assertEquals(NoteCommand.Op.ADD, NoteParser.parse("jot down buy tape")?.op)
        assertNotNull(WhatsAppParser.parse("ping Mom on WhatsApp saying reached safely"))
    }
}
