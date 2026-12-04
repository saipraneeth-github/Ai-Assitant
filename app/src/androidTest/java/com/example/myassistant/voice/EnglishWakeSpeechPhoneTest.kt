package com.example.myassistant.voice

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.skills.CalculatorSkill
import com.example.myassistant.skills.DeviceSkill
import com.example.myassistant.skills.MediaSkill
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EnglishWakeSpeechPhoneTest {
    @Test
    fun routes_spoken_open_and_play_commands() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testEnglishCommandRoutes") == "true")
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val recognizer = app.container.englishCommandSpeechRecognition
        val open = recognizer.transcribe(fixture(app, "english-open-test.pcm"))
        val openMatch = checkNotNull(DeviceSkill().match(Utterance(open))) { "Open command was not recognized" }
        assertEquals("OPEN_APP", openMatch.slots["action"])
        assertEquals("settings", openMatch.slots["appName"])

        val play = recognizer.transcribe(fixture(app, "english-play-test.pcm"))
        val playMatch = checkNotNull(MediaSkill().match(Utterance(play))) { "Music command was not recognized" }
        assertEquals("PLAY", playMatch.slots["action"])
    }

    @Test
    fun starts_the_saved_opentune_queue() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testOpenTunePlayback") == "true")
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val context = object : SkillContext { override val appContext = app }
        val media = MediaSkill { "OpenTune" }
        val utterance = Utterance("play music")
        val match = checkNotNull(media.match(utterance))
        val response = withContext(Dispatchers.Main) { media.run(context, utterance, match) }
        assertEquals("Music is playing.", response.display)
    }

    @Test
    fun recognizes_a_calculator_command_offline() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testEnglishWakeSpeech") == "true")
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val recognizer = app.container.englishCommandSpeechRecognition
        assertTrue("Stage the English wake-command pack", recognizer.isInstalled())
        val samples = fixture(app, "english-wake-test.pcm")
        val skill = CalculatorSkill()
        val context = object : SkillContext { override val appContext = app }
        for (gain in listOf(1f, 0.12f)) {
            val command = recognizer.transcribe(FloatArray(samples.size) { samples[it] * gain })
            val utterance = Utterance(command)
            val match = checkNotNull(skill.match(utterance)) { "Speech at gain $gain did not produce a calculator command" }
            assertEquals("Calculator result at gain $gain", "2+2=4", skill.run(context, utterance, match).display.replace(" ", ""))
        }
    }

    private fun fixture(app: MyAssistantApp, name: String): FloatArray {
        val file = app.cacheDir.resolve(name)
        assertTrue("Stage the synthetic 16 kHz mono fixture $name", file.isFile)
        val pcm = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return FloatArray(pcm.remaining()) { pcm.get() / 32768f }
    }
}
