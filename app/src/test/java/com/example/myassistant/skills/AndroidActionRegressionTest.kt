package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.nlu.NavigationParser
import com.example.myassistant.service.DailyDigestScheduler
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Synthetic data and intercepted action boundaries only; never call a device service. */
class AndroidActionRegressionTest {
    private val day = LocalDate.of(2026, 12, 15)
    private fun time(hour: Int, minute: Int = 0) =
        day.atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun alarm_uses_the_entire_clock_expression_or_stops() = runTest {
        val sent = mutableListOf<Pair<Int, Int>>()
        var now = time(16)
        val skill = AlarmSkill({ now }) { _, h, m -> sent += h to m }
        val router = SkillRouter(listOf(skill))
        for (phrase in listOf("six forty five pm", "six forty-five PM", "6 45 pm", "18:45", "6")) {
            router.handle(stubContext, Utterance("wake me at $phrase"))
        }
        assertEquals(List(4) { 18 to 45 } + (18 to 0), sent)
        now = time(4)
        for (phrase in listOf("six", "six forty eleven pm", "6 am on Mon", "7 pm on Tue.", "6 am Friday", "7pm or 8pm")) {
            val response = router.handle(stubContext, Utterance("set an alarm for $phrase"))
            assertTrue(phrase, response.spoken.contains("didn't set"))
        }
        assertEquals(5, sent.size)
    }

    @Test fun calendar_only_consumes_terminal_duration() = runTest {
        val events = mutableListOf<Triple<String, Long, Int>>()
        val calendar = CalendarSkill(interceptEvent = { title, start, minutes ->
            events += Triple(title, start, minutes)
            AssistantResponse("intercepted")
        }, now = { time(16) })
        for (suffix in listOf("30 minutes", "1 hour and 30 minutes", "25 hours", "90 seconds")) {
            val u = Utterance("Add to my calendar meeting for Alex at 6 pm for $suffix")
            calendar.run(stubContext, u, calendar.match(u)!!)
        }
        assertEquals(listOf(30, 90).map { Triple("meeting for Alex", time(18), it) }, events)
    }

    @Test fun next_real_leap_day_with_explicit_date_controls() = runTest {
        var today = day
        val router = SkillRouter(listOf(QuickUtilitySkill(currentDate = { today })))
        suspend fun ask(text: String) = router.handle(stubContext, Utterance(text)).spoken
        assertEquals("441 days until 2028-02-29.", ask("How many days until February 29th?"))
        assertTrue(ask("days until February 29 2027").contains("valid date"))
        assertTrue(ask("days until February 29 2024").contains("ago"))
        assertTrue(ask("days until April 31").contains("valid date"))
        today = LocalDate.of(2028, 2, 29)
        assertEquals("That's today.", ask("Days until Feb 29"))
        today = today.plusDays(1)
        assertTrue(ask("How many days are left until February 29?").contains("2032-02-29"))
    }

    @Test fun timer_rejects_shortening_and_only_claims_handoff() = runTest {
        val requests = mutableListOf<Int>()
        val timer = TimerSkill { _, seconds -> requests += seconds }
        val router = SkillRouter(listOf(timer))
        for (duration in listOf("forty five minutes", "half an hour and 10 minutes", "1.5 hours", "1.9 seconds")) {
            val result = router.handle(stubContext, Utterance("timer for $duration"))
            assertFalse(result.spoken.contains("timer set", ignoreCase = true))
            if (duration != "1.9 seconds") assertTrue(result.spoken.contains("request to Clock"))
        }
        assertEquals(listOf(2700, 2400, 5400), requests)
    }

    @Test fun digest_retains_wall_time_across_dst_and_near_activation() {
        val zone = ZoneId.of("America/New_York")
        val early = ZonedDateTime.of(2026, 3, 7, 7, 59, 30, 0, zone)
        assertEquals(early.withHour(8).withMinute(0).withSecond(0), DailyDigestScheduler.nextLocal(early))
        val after = early.withHour(9)
        val next = DailyDigestScheduler.nextLocal(after)
        assertEquals(after.toLocalDate().plusDays(1), next.toLocalDate())
        assertEquals(8, next.hour)
        assertFalse(next.offset == after.offset)
        val moved = after.withZoneSameInstant(ZoneId.of("Asia/Kolkata"))
        assertEquals(moved.zone, DailyDigestScheduler.nextLocal(moved).zone)
    }

    @Test fun grouped_amounts_are_validated_before_calculation() = runTest {
        val calculator = CalculatorSkill()
        val converter = UnitConvertSkill()
        for ((input, expected) in listOf("1,00,000" to "100000", "1,000" to "1000", "12,34,567.5" to "1234567.5")) {
            assertEquals("$expected + 2", calculator.match(Utterance("$input + 2"))?.slots?.get("expression"))
            assertEquals(expected.toDouble(), converter.match(Utterance("convert $input meters to km"))?.slots?.get("value")?.toDouble())
        }
        for (input in listOf("1,00,00", "12,3", "123,45,678", "1,234.5,678")) {
            assertNull(calculator.match(Utterance("$input + 2"))?.slots?.get("expression"))
            assertNull(converter.match(Utterance("convert $input meters to km"))?.slots?.get("value"))
        }
        val u = Utterance("convert 1,000 meters to kg")
        assertTrue(converter.run(stubContext, u, converter.match(u)!!).spoken.contains("can't convert"))
    }

    @Test fun notification_labels_do_not_cross_package_boundaries() = runTest {
        var locked = false
        var access = true
        val skill = NotificationSkill({ locked }, { access }) {
            listOf(NotificationAppMetadata("foo.a", "Atlas"), NotificationAppMetadata("foo.b", "Atlas Work"))
        }
        suspend fun read(name: String): AssistantResponse {
            val u = Utterance("read notifications from $name")
            return skill.run(stubContext, u, skill.match(u)!!)
        }
        assertEquals(listOf("1 from Atlas"), read("Atlas").keyPoints)
        assertTrue(read("Atl").spoken.contains("More than one"))
        locked = true
        assertTrue(read("Atlas").keyPoints.isEmpty())
        locked = false
        access = false
        assertNotNull(read("Atlas").pending)
    }

    @Test fun navigation_handles_polite_forms_and_rejects_playback() {
        assertEquals("library park", NavigationParser.parse("could you please navigate to Library Park?"))
        assertEquals("hospital", NavigationParser.parse("please find the nearest hospital"))
        assertNull(NavigationParser.parse("please go to next song"))
    }

    @Test fun call_chooser_keeps_distinct_exact_contacts_before_extra_numbers() {
        fun number(s: String) = ContactNumber(s, "mobile", s)
        val a = Contact("Avery", listOf(number("10001111"), number("10002222"), number("10003333")))
        val b = Contact("Avery", listOf(number("20004444")))
        val choices = ContactMatcher.callChoices(ContactMatcher.rank("Avery", listOf(a, b, b)))
        assertEquals(b, ContactMatcher.chooseCallContact("ending in 4444", choices)?.contact)
        assertEquals(3, choices.size)
        assertNull(ContactMatcher.chooseCallContact("Avery", choices))
    }

    @Test fun media_search_title_resume_and_cancel() = runTest {
        val searches = mutableListOf<String>()
        val title = askSongTitle { searches += it; AssistantResponse("results") }
        title.pending!!.onReply(Utterance("cancel"))
        assertTrue(searches.isEmpty())
        title.pending!!.onReply(Utterance("Cloud Road"))
        assertEquals(listOf("Cloud Road"), searches)
        val media = MediaSkill()
        val request = Utterance("find a song")
        val result = media.run(stubContext, request, media.match(request)!!)
        assertNotNull(result.pending)
    }

    @Test fun whatsapp_bad_suffix_then_option_two_reuses_only_original_candidates() = runTest {
        val opened = mutableListOf<String>()
        val person = Contact("Avery", listOf(ContactNumber("10001111", "mobile"), ContactNumber("10002222", "work")))
        val skill = WhatsAppSkill(
            resolve = { listOf(ScoredContact(person, 1f)) },
            internationalNumber = { _, number -> number },
            open = { _, number, _ -> opened += number; true },
        )
        suspend fun ask() = skill.run(stubContext, Utterance("open WhatsApp for Avery"),
            Match(1f, mapOf("recipient" to "Avery", "draft" to "false", "body" to "")))
        val retry = ask().pending!!.onReply(Utterance("ending in 9999"))
        assertTrue(opened.isEmpty())
        retry.pending!!.onReply(Utterance("option 2"))
        assertEquals(listOf("10002222"), opened)
        ask().pending!!.onReply(Utterance("cancel"))
        assertEquals(1, opened.size)
    }

    @Test fun eta_never_overclaims_on_permission_or_ambiguity() = runTest {
        for (outcome in listOf(AssistantResponse("Allow contacts", needsPermission = "synthetic"),
            AssistantResponse("Which contact?"), AssistantResponse("Opening a draft"))) {
            val fake = object : Skill {
                override val id = "sms"
                override fun match(utterance: Utterance) = Match(1f)
                override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match) = outcome
            }
            val routine = RoutineSkill(RecordingSkill("timer"), RecordingSkill("device"), TestReminderDao(),
                smsSkill = fake, lookupPlace = { "Work" })
            val u = Utterance("start my commute")
            val result = routine.run(stubContext, u, routine.match(u)!!).pending!!.onReply(Utterance("Avery"))
            assertEquals(outcome.spoken, result.spoken)
            assertEquals(outcome.needsPermission, result.needsPermission)
            assertFalse(result.keyPoints.any { "prepared" in it })
        }
    }
}
