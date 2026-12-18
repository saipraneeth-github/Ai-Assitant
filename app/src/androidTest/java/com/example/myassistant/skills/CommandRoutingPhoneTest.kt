package com.example.myassistant.skills

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.*
import com.example.myassistant.ir.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CommandRoutingPhoneTest {
    @Test fun spoken_match_winner_then_award_keeps_fixture() = runBlocking<Unit> {
        org.junit.Assume.assumeTrue(
            androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("testMatchSearch") == "true",
        )
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val ctx = object : SkillContext { override val appContext = app }
        suspend fun ask(raw: String) = app.container.router.handle(ctx, Utterance(Orchestrator.voiceCommand(raw)))
        val winner = ask("Who on the second audio in India vs Sri Lanka series?")
        assertNotEquals(AnswerOrigin.GEMMA, winner.origin)
        assertFalse(Regex("""(?i)\b(NZ|New Zealand|player of the series)\b""").containsMatchIn(winner.spoken))
        assertEquals(AnswerOrigin.WEB, winner.origin)
        val award = ask("Who on the Man of the Match in Second ODA?")
        assertTrue("Missing fixture", "India vs Sri Lanka" in award.display)
        assertTrue("Missing match number", "second odi" in award.display.lowercase())
        assertTrue("Missing approval", award.pending is Confirm)
        android.util.Log.i("MatchReadoutTest", "winnerSources=${winner.sources.size} awardApproval=true")
    }

    @Test fun match_query_routes_from_chat_to_spoken_web() = runBlocking<Unit> {
        org.junit.Assume.assumeTrue(
            androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("testMatchSearch") == "true",
        )
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val ctx = object : SkillContext { override val appContext = app }
        val query = Orchestrator.voiceCommand("India vs srilanka ODA match updates")
        assertEquals("India vs srilanka ODI match updates", query)
        val response = app.container.router.handle(ctx, Utterance(query))
        assertEquals(AnswerOrigin.WEB, response.origin)
        assertTrue("No sources", response.sources.isNotEmpty())
        assertTrue("No readable result", response.spoken.isNotBlank())
        assertFalse(com.example.myassistant.web.SearchReadout.isSourceCount(response.spoken))
        assertFalse(Regex("""(?i)\b(first|second|third|fourth)( point)?[:,]""").containsMatchIn(response.spoken))
        assertFalse(CricketQuery.otherFormat.containsMatchIn(response.spoken))
        val sentences = com.example.myassistant.web.SentenceSplitter.split(response.spoken)
        assertEquals(sentences.distinct().size, sentences.size)
        android.util.Log.i("MatchReadoutTest", "sourceCount=${response.sources.size} sentences=${sentences.size}")
    }

    @Test fun production_commands_choose_the_expected_handler_without_dispatch() {
        val skills = ApplicationProvider.getApplicationContext<MyAssistantApp>().container.skills
        val expected = mapOf(
            "Hey Jarvis" to "greeting", "what can you do" to "greeting",
            "what time is it" to "time_date", "flip a coin" to "quick_utility",
            "set a timer for five minutes" to "timer", "set an alarm for 7 am" to "alarm",
            "remind me tomorrow at nine to call Sam" to "reminder", "note buy milk" to "note",
            "add milk and rice to shopping list" to "list", "read my shopping list" to "list",
            "remove milk from shopping list" to "list", "summarize clipboard" to "clipboard_summarize",
            "read clipboard" to "quick_utility", "open settings" to "device",
            "play music" to "media", "what is 2 plus 2" to "calculator",
            "mute TV" to "ir_remote", "volume down on Missing TV" to "ir_remote",
            "navigate to Paris" to "navigate", "call Sam" to "call",
            "read my notifications" to "notifications", "undo" to "undo",
        )
        val mismatches = expected.mapNotNull { (text, id) ->
            val input = Utterance(text)
            val actual = skills.mapNotNull { s -> s.match(input)?.let { s.id to it.score } }
                .maxByOrNull { it.second }?.first
            if (actual == id) null else "$id -> $actual"
        }
        assertEquals(emptyList<String>(), mismatches)
    }

    @Test fun clipboard_focus_and_empty_state_are_distinct_without_touching_device_clipboard() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val ctx = object : SkillContext { override val appContext = app }
        var focused = false
        var reads = 0
        val skill = ClipboardSummarizeSkill(app.container.privatePipeline, { focused },
            { error("Unexpected network request") }, { reads++; null })
        val router = SkillRouter(listOf(skill))
        val input = Utterance("summarize clipboard")
        assertTrue(router.handle(ctx, input).spoken.contains("screen"))
        assertEquals(0, reads)
        focused = true
        assertEquals("Your clipboard is empty.", router.handle(ctx, input).spoken)
        assertEquals(1, reads)
    }

    @Test fun ir_targets_and_macro_storage_use_disposable_files_and_a_recording_emitter() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val ctx = object : SkillContext { override val appContext = context }
        val sent = mutableListOf<IrSignal>()
        val hw = object : IrHardware {
            override val isSupported = true
            override val carrierRanges = listOf(36_000..40_000)
            override suspend fun transmit(signal: IrSignal): Result<IrWaveform> {
                sent += signal
                return Result.success(IrEncoders.encode(signal))
            }
        }
        val dir = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "ir-test").toFile()
        try {
            val store = IrRemoteStore(dir)
            val macros = IrMacroStore(dir)
            val router = SkillRouter(listOf(IrSkill(hw, store, macros)))
            suspend fun ask(text: String) = router.handle(ctx, Utterance(text))
            val mute = IrSignal("Mute", IrProtocol.NEC, 1, 2)
            val down = IrSignal("Vol-", IrProtocol.NEC, 1, 3)
            assertTrue(ask("Mute TV").display.contains("one IR remote"))
            store.save(IrRemoteProfile("desk", "Desk TV", "TV", "Test", listOf(mute, down)))
            assertTrue(ask("Volume down on Missing TV").display.contains("one IR remote"))
            store.save(IrRemoteProfile("hall", "Hall TV", "TV", "Test", listOf(mute)))
            assertTrue(ask("Mute TV").display.contains("one IR remote"))
            assertTrue(sent.isEmpty())
            ask("Volume down on Desk TV")
            assertEquals(listOf(down), sent)
            fun scene(i: Int) = IrMacro("", "Scene $i", listOf(IrMacroStep("Desk TV", "Mute")))
            repeat(32) { macros.save(scene(it)) }
            assertTrue(runCatching { macros.save(scene(32)) }.exceptionOrNull() is IrMacroStore.Full)
            assertEquals((0..31).map { "Scene $it" }.toSet(), IrMacroStore(dir).list().map { it.name }.toSet())
            val file = dir.resolve("macros.json")
            file.writeText("[{")
            assertTrue(runCatching { macros.save(scene(33)) }.exceptionOrNull() is java.io.IOException)
            assertTrue(ask("run ir macro scene").display.contains("couldn't read"))
            assertEquals("[{", file.readText())
            assertEquals(1, sent.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun offline_help_and_individual_shopping_items() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val ctx = object : SkillContext { override val appContext = context }
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context, com.example.myassistant.data.AppDatabase::class.java
        ).build()
        try {
            val dao = db.listItemDao()
            var timerEnabled = true
            val greeting = GreetingSkill(enabled = { it != "timer" || timerEnabled })
            val router = SkillRouter(listOf(greeting, ListsSkill(dao)))
            suspend fun ask(text: String) = router.handle(ctx, Utterance(text))
            assertTrue(ask("what can you do").display.contains("timer", ignoreCase = true))
            timerEnabled = false
            assertFalse(ask("what can you do").display.contains("timer", ignoreCase = true))
            assertNull(greeting.match(Utterance("what can you do about rain?")))
            ask("Add milk and rice to shopping list")
            assertEquals(setOf("milk", "rice"), dao.items("shopping").map { it.text }.toSet())
            ask("Remove milk from shopping list")
            assertEquals("rice", dao.items("shopping").single().text)
            suspend fun clear(answer: String) {
                val action = checkNotNull(ask("clear shopping list").pending)
                router.handle(ctx, Utterance(answer), action)
            }
            clear("no")
            assertEquals("rice", dao.items("shopping").single().text)
            clear("yes")
            assertTrue(dao.items("shopping").isEmpty())
            ask("Add 1,000 g rice and \"mac and cheese\" to shopping list")
            assertEquals(listOf("1,000 g rice", "mac and cheese"), ask("read shopping list").keyPoints.sorted())
            clear("yes")
            ask("Add \"mac and cheese\" to shopping list")
            assertEquals(listOf("mac and cheese"), ask("read shopping list").keyPoints)
            ask("remove mac and cheese from shopping list")
            assertTrue(dao.items("shopping").isEmpty())
        } finally {
            db.close()
        }
    }
    @Test fun production_skill_list_routes_all_six_reported_requests() {
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val cases = mapOf(
            "Send a WhatsApp message in badminton room, saying that, how ordered new settings?" to "whatsapp",
            "Send a message in badminton group." to "whatsapp",
            "Send a WhatsApp message in Batman and group, saying that I have ordered new shuttles." to "whatsapp",
            "Can you read my notifications?" to "notifications",
            "Open WhatsApp. Search for Alex." to "whatsapp",
            "Open WhatsApp search for Amma. And send message." to "whatsapp",
        )
        for ((phrase, expected) in cases) {
            val matches = app.container.skills.mapNotNull { s -> s.match(Utterance(phrase))?.let { s.id to it.score } }
            assertEquals(listOf(expected), matches.filter { it.second == matches.maxOf { pair -> pair.second } }.map { it.first })
        }
    }

    @Test fun group_approval_creates_package_scoped_share_intent() = runBlocking {
        val intents = mutableListOf<Intent>()
        val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun startActivity(intent: Intent) { intents.add(intent) }
        }
        val ctx = object : SkillContext { override val appContext: Context = context }
        val router = SkillRouter(listOf(WhatsAppSkill(resolve = { error("Unexpected contacts lookup") })))
        val review = router.handle(ctx, Utterance("Send a WhatsApp message in practice group saying Meet at 7."))
        assertTrue(intents.isEmpty())
        router.handle(ctx, Utterance("yes"), checkNotNull(review.pending))
        val intent = intents.single()
        assertEquals("com.whatsapp", intent.`package`)
        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("Meet at 7.", intent.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test fun corrections_persist_replace_and_forget_in_datastore() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val key = "command test fixture ${java.util.UUID.randomUUID()}"
        val settings = com.example.myassistant.data.SettingsStore(context)
        try {
            assertTrue(settings.updateCorrection(key, "first command"))
            val reopened = com.example.myassistant.data.SettingsStore(context)
            assertEquals("first command", reopened.commandCorrections()[key])
            assertTrue(reopened.updateCorrection(key, "second command"))
            assertEquals("second command", settings.commandCorrections()[key])
            assertTrue(settings.updateCorrection(key, null))
            assertFalse(key in reopened.commandCorrections())
        } finally {
            settings.updateCorrection(key, null)
        }
    }
}
