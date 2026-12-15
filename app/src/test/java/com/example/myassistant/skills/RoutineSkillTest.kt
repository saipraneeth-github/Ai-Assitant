package com.example.myassistant.skills

import com.example.myassistant.core.Match
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.data.ReminderEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutineSkillTest {
    private val reminders = TestReminderDao()

    private fun skill(
        navigation: StepSkill? = StepSkill("navigate", "Starting navigation to HITEC City."),
        media: StepSkill? = StepSkill("media", "Playback command sent."),
        sms: RecordingSkill? = RecordingSkill("sms", "Opening a message."),
        places: Map<String, String> = mapOf("work" to "HITEC City, Hyderabad"),
        saved: MutableList<Pair<String, String>> = mutableListOf(),
        saveOk: Boolean = true,
        preferredMusic: String = "",
    ) = RoutineSkill(
        timerSkill = StepSkill("timer", "Timer set for 25 minutes."),
        deviceSkill = StepSkill("device", "Done."),
        reminderDao = reminders,
        nowMillis = { 1_000L },
        navigationSkill = navigation,
        mediaSkill = media,
        smsSkill = sms,
        lookupPlace = { places[it] },
        savePlace = { label, address -> saved += label to address; saveOk },
        preferredMusicApp = { preferredMusic },
    )

    @Test fun commute_reports_each_step_and_gates_the_eta_draft() = runTest {
        val navigation = StepSkill("navigate", "Starting navigation to HITEC City.")
        val media = StepSkill("media", "Playback command sent.")
        val sms = RecordingSkill("sms", "Opening a message.")
        val routine = skill(navigation, media, sms)
        val utterance = Utterance("Start my commute")
        val response = routine.run(stubContext, utterance, routine.match(utterance)!!)
        assertTrue(response.keyPoints.any { it.startsWith("Navigation:") && it.contains("Starting navigation") })
        assertTrue(response.keyPoints.any { it.startsWith("Music:") && it.contains("Playback command sent") })
        assertTrue(response.keyPoints.any { it.startsWith("ETA draft:") })
        // Utterance normalization strips the comma; the saved address itself keeps it.
        assertEquals(listOf("navigate to hitec city hyderabad"), navigation.calls)
        assertNotNull(response.pending)
        assertTrue(sms.calls.isEmpty()) // nothing drafted before the user names a contact
        val skipped = response.pending!!.onReply(Utterance("no"))
        assertTrue(skipped.spoken.contains("no ETA draft"))
        assertTrue(sms.calls.isEmpty())
    }

    @Test fun eta_draft_is_prepared_only_after_a_contact_is_named() = runTest {
        val sms = RecordingSkill("sms", "Opening a message.")
        val routine = skill(sms = sms)
        val response = routine.run(stubContext, Utterance("start my commute"), Match(1f, mapOf("kind" to "commute")))
        val drafted = response.pending!!.onReply(Utterance("Priya"))
        val call = sms.calls.single()
        assertEquals("Priya", call.slots["name"])
        assertEquals("I'm on my way, leaving now.", call.slots["body"])
        assertTrue(drafted.keyPoints.any { it.contains("nothing was sent") })
    }

    @Test fun commute_partial_failure_when_work_address_missing() = runTest {
        val navigation = StepSkill("navigate", "unused")
        val media = StepSkill("media", "Playback command sent.")
        val routine = skill(navigation = navigation, media = media, places = emptyMap())
        val response = routine.run(stubContext, Utterance("start my commute"), Match(1f, mapOf("kind" to "commute")))
        assertTrue(response.keyPoints.first().contains("no work address saved"))
        assertTrue(navigation.calls.isEmpty())
        assertEquals(1, media.calls.size) // other steps still run
    }

    @Test fun commute_uses_the_preferred_music_app() = runTest {
        val media = StepSkill("media", "Opened Spotify.")
        val routine = skill(media = media, preferredMusic = "Spotify")
        routine.run(stubContext, Utterance("start my commute"), Match(1f, mapOf("kind" to "commute")))
        assertEquals(listOf("play music in app spotify"), media.calls)
    }

    @Test fun focus_mode_mutes_media_and_starts_the_timer() = runTest {
        val timer = StepSkill("timer", "Timer set for 25 minutes.")
        val device = StepSkill("device", "Media muted.")
        val routine = RoutineSkill(timer, device, reminders)
        val utterance = Utterance("Focus mode for 25 minutes")
        val response = routine.run(stubContext, utterance, routine.match(utterance)!!)
        assertEquals(listOf("set a timer for 25 minutes"), timer.calls)
        assertEquals(listOf("mute"), device.calls)
        assertEquals(2, response.keyPoints.size)
    }

    @Test fun bedtime_mutes_turns_off_torch_and_reads_next_reminder() = runTest {
        reminders.insert(ReminderEntity(text = "Pay the bill", triggerAt = 9_000))
        val device = StepSkill("device", "Done.")
        val routine = RoutineSkill(StepSkill("timer", "unused"), device, reminders, nowMillis = { 1_000L })
        val utterance = Utterance("Good night")
        val response = routine.run(stubContext, utterance, routine.match(utterance)!!)
        assertEquals(listOf("mute", "turn off flashlight"), device.calls)
        assertTrue(response.spoken.contains("Next reminder: Pay the bill"))
    }

    @Test fun save_home_address_preserves_casing() = runTest {
        val saved = mutableListOf<Pair<String, String>>()
        val routine = skill(saved = saved)
        val utterance = Utterance("Save my home address as 12 MG Road, Hyderabad")
        val response = routine.run(stubContext, utterance, routine.match(utterance)!!)
        assertEquals("Saved home.", response.spoken)
        assertEquals(listOf("home" to "12 MG Road, Hyderabad"), saved)
    }

    @Test fun commute_home_navigates_to_saved_home_address() = runTest {
        val navigation = StepSkill("navigate", "Starting navigation to 12 MG Road.")
        val media = StepSkill("media", "Playback command sent.")
        val sms = RecordingSkill("sms", "Opening a message.")
        val routine = skill(navigation, media, sms, places = mapOf("home" to "12 MG Road, Hyderabad"))
        val utterance = Utterance("Commute home")
        val response = routine.run(stubContext, utterance, routine.match(utterance)!!)
        assertEquals(listOf("navigate to 12 mg road hyderabad"), navigation.calls)
        assertTrue(response.display.contains("Commute home"))
        assertNotNull(response.pending)
    }

    @Test fun driving_mode_plays_music_navigates_and_summarizes_next_reminder() = runTest {
        reminders.insert(ReminderEntity(text = "Pick up groceries", triggerAt = 12_000))
        val navigation = StepSkill("navigate", "Starting navigation to HITEC City.")
        val media = StepSkill("media", "Opened Spotify.")
        val routine = skill(navigation = navigation, media = media, preferredMusic = "Spotify")
        val utterance = Utterance("Start driving mode to work")
        val response = routine.run(stubContext, utterance, routine.match(utterance)!!)
        assertEquals(listOf("navigate to hitec city hyderabad"), navigation.calls)
        assertEquals(listOf("play music in app spotify"), media.calls)
        assertTrue(response.spoken.contains("Next reminder: Pick up groceries"))
        assertNull(response.pending)
    }

    @Test fun morning_routine_unmutes_and_reads_pending_reminders() = runTest {
        reminders.insert(ReminderEntity(text = "Team standup", triggerAt = 15_000))
        val device = StepSkill("device", "Unmuted.")
        val routine = RoutineSkill(StepSkill("timer", "unused"), device, reminders, nowMillis = { 1_000L })
        val utterance = Utterance("Start my day")
        val response = routine.run(stubContext, utterance, routine.match(utterance)!!)
        assertEquals(listOf("unmute"), device.calls)
        assertTrue(response.spoken.contains("Team standup"))
    }

    @Test fun save_custom_place_label() = runTest {
        val saved = mutableListOf<Pair<String, String>>()
        val routine = skill(saved = saved)
        val utterance = Utterance("Save place gym as Anytime Fitness Kukatpally")
        routine.run(stubContext, utterance, routine.match(utterance)!!)
        assertEquals(listOf("gym" to "Anytime Fitness Kukatpally"), saved)
    }

    @Test fun invalid_save_is_reported() = runTest {
        val routine = skill(saveOk = false)
        val utterance = Utterance("Save my work address as ")
        // blank address does not match; use a valid phrase but a failing saver
        val response = routine.run(stubContext, Utterance("Save my work address as somewhere"), Match(1f, mapOf("kind" to "save_place", "label" to "work", "address" to "somewhere")))
        assertTrue(response.spoken.contains("couldn't save"))
        assertNull(routine.match(utterance))
    }
}
