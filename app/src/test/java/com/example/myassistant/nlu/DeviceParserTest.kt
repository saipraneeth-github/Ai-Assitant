package com.example.myassistant.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceParserTest {
    private fun a(s: String) = DeviceParser.parse(s)?.action

    @Test fun flashlight_on() = assertEquals(DeviceAction.FLASHLIGHT_ON, a("turn on the flashlight"))
    @Test fun torch_on() = assertEquals(DeviceAction.FLASHLIGHT_ON, a("turn on the torch"))
    @Test fun flashlight_off() = assertEquals(DeviceAction.FLASHLIGHT_OFF, a("turn off the flashlight"))
    @Test fun switch_on_flashlight() = assertEquals(DeviceAction.FLASHLIGHT_ON, a("switch on flashlight"))

    @Test fun volume_up() = assertEquals(DeviceAction.VOLUME_UP, a("volume up"))
    @Test fun increase_volume() = assertEquals(DeviceAction.VOLUME_UP, a("increase the volume"))
    @Test fun volume_down() = assertEquals(DeviceAction.VOLUME_DOWN, a("volume down"))
    @Test fun lower_volume() = assertEquals(DeviceAction.VOLUME_DOWN, a("lower the volume"))
    @Test fun volume_max() = assertEquals(DeviceAction.VOLUME_MAX, a("volume max"))
    @Test fun full_volume() = assertEquals(DeviceAction.VOLUME_MAX, a("full volume"))
    @Test fun mute() = assertEquals(DeviceAction.VOLUME_MUTE, a("mute"))
    @Test fun mute_the_volume() = assertEquals(DeviceAction.VOLUME_MUTE, a("mute the volume"))
    @Test fun mute_media_volume() = assertEquals(DeviceAction.VOLUME_MUTE, a("mute media volume"))
    @Test fun unmute() = assertEquals(DeviceAction.VOLUME_UNMUTE, a("unmute"))
    @Test fun unmute_media_volume() = assertEquals(DeviceAction.VOLUME_UNMUTE, a("unmute media volume"))

    @Test fun open_app() {
        val c = DeviceParser.parse("open spotify")!!
        assertEquals(DeviceAction.OPEN_APP, c.action)
        assertEquals("spotify", c.appName)
    }

    @Test fun open_multiword_app() {
        val c = DeviceParser.parse("open google maps")!!
        assertEquals("google maps", c.appName)
    }

    // negatives
    @Test fun not_device() = assertNull(a("set a timer"))
    @Test fun weather_not_device() = assertNull(a("weather in london"))
    @Test fun bare_open() = assertNull(a("open"))
}
