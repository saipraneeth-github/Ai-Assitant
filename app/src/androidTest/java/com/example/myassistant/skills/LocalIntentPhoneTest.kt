package com.example.myassistant.skills

import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalIntentPhoneTest {
    @Test
    fun gemma_revises_a_rejected_timer_without_dispatching_it() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val models = app.container.modelManager
        assumeTrue("Stage Gemma before running the phone test", models.isInstalled(models.active))
        val ctx = object : SkillContext { override val appContext = app }
        val timer = RecordingSkill("timer")
        var attempts = 0
        val model = object : LlmEngine by models.llm {
            override suspend fun generate(prompt: String, maxTokens: Int): String {
                attempts++
                if (attempts == 1) return """{"intent":"set_timer","duration":"one hour"}"""
                assertTrue(timer.calls.isEmpty())
                assertTrue(prompt.contains("Validation retry"))
                return models.llm.generate(prompt, maxTokens)
            }
        }
        val fallback = LocalIntentFallback(model, timer, RecordingSkill("reminder"))
        try {
            fallback.handle(ctx, Utterance("Give me five minutes to stretch"))
            assertEquals(2, attempts)
            assertEquals("300", timer.calls.singleOrNull()?.slots?.get("seconds"))
        } finally {
            models.llm.unload()
        }
    }

    @Test
    fun gemma_maps_an_indirect_store_question_to_a_shopping_read() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val models = app.container.modelManager
        assumeTrue("Stage Gemma before running the phone test", models.isInstalled(models.active))
        val ctx = object : SkillContext { override val appContext = app }
        val readShopping = object : Skill {
            override val id = "list"
            override fun match(utterance: Utterance): Match? {
                val command = com.example.myassistant.nlu.ListParser.parse(utterance.text) ?: return null
                if (command.op !in setOf(com.example.myassistant.nlu.ListCommand.Op.READ, com.example.myassistant.nlu.ListCommand.Op.REMAINING) ||
                    command.listName != "shopping") return null
                return Match(1f, mapOf("op" to command.op.name.lowercase()))
            }
            override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match) = AssistantResponse("Synthetic grocery list")
        }
        val skills = app.container.skills.map { if (it.id == "list") readShopping else it }
        // Use real skill matchers but never execute a live Android side effect in this test.
        val syntheticOutputs = mutableListOf<String>()
        val model = object : LlmEngine by models.llm {
            override suspend fun generate(prompt: String, maxTokens: Int): String {
                return try {
                    models.llm.generate(prompt, maxTokens).also { syntheticOutputs += it }
                } catch (failure: com.example.myassistant.core.LlmException) {
                    syntheticOutputs += failure.message.orEmpty()
                    throw failure
                }
            }
        }
        val fallback = LocalIntentFallback(model, RecordingSkill("timer"), RecordingSkill("reminder"),
            additionalTools = listOf(phoneSkillDelegation(skills)))
        try {
            val response = fallback.handle(ctx, Utterance("I'm by the supermarket shelves. What was I supposed to pick up?"))
            assertEquals("Synthetic model proposals: $syntheticOutputs", "Synthetic grocery list", response?.spoken)
        } finally {
            models.llm.unload()
        }
    }
    @Test
    fun gemma_routes_a_timer_and_a_reminder_follow_up() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val models = app.container.modelManager
        assumeTrue("Stage Gemma-4-E2B-it before running the phone smoke test", models.isInstalled(models.active))
        val ctx = object : SkillContext {
            override val appContext = app
        }
        val timer = RecordingSkill("timer")
        val reminder = RecordingSkill("reminder")
        val note = RecordingSkill("note")
        val modelOutput = StringBuilder()
        val model = object : LlmEngine by models.llm {
            override suspend fun generate(prompt: String, maxTokens: Int): String {
                Log.i("LocalIntentSmoke", "Synthetic inference started")
                return models.llm.generate(prompt, maxTokens).also {
                    modelOutput.append(it)
                    Log.i("LocalIntentSmoke", "Synthetic inference returned")
                }
            }
        }
        val fallback = LocalIntentFallback(
            model, timer, reminder,
            additionalTools = additionalAssistantTools(note, RecordingSkill("sms")),
        )
        val router = SkillRouter(listOf(timer, reminder), localFallback = fallback::handle)

        try {
            Log.i("LocalIntentSmoke", "Checking timer")
            router.handle(ctx, Utterance("Give me five minutes to stretch"))
            assertEquals("Synthetic timer proposal: $modelOutput", "300", timer.calls.singleOrNull()?.slots?.get("seconds"))

            modelOutput.clear()
            Log.i("LocalIntentSmoke", "Checking reminder")
            val question = router.handle(ctx, Utterance("Nudge me to bring my charger at seven"))
            assertEquals("Synthetic reminder proposal: $modelOutput", "A.M. or P.M.?", question.spoken)
            assertTrue(reminder.calls.isEmpty())
            router.handle(ctx, Utterance("P.M."), checkNotNull(question.pending))

            val slots = reminder.calls.single().slots
            assertEquals("bring my charger", slots["text"])
            val scheduled = Instant.ofEpochMilli(slots.getValue("triggerAt").toLong())
                .atZone(ZoneId.systemDefault())
            assertEquals(19, scheduled.hour)

            modelOutput.clear()
            Log.i("LocalIntentSmoke", "Checking note")
            router.handle(ctx, Utterance("Jot down Buy batteries"))
            assertEquals("Synthetic note proposal: $modelOutput", "Buy batteries", note.calls.singleOrNull()?.slots?.get("text"))

            Log.i("LocalIntentSmoke", "Checking offline answer")
            val answer = OfflineAnswer(model, lookup = { _, _ -> error("Synthetic explanation should stay offline") })
            val conversational = SkillRouter(listOf(CalculatorSkill()), offlineAnswer = answer::answer)
            assertEquals("1 plus 1 is 2.", conversational.handle(ctx, Utterance("What is 1+1?")).spoken)
            assertEquals(
                "24 times 15 times 16 is 5,760.",
                conversational.handle(ctx, Utterance("multiply 24 into 15 into 16")).spoken,
            )
            val reply = conversational.handle(ctx, Utterance("Why does the sky look blue?"))
            assertTrue("Synthetic offline answer: ${reply.spoken}", reply.spoken.contains("scatter", ignoreCase = true))
        } finally {
            Log.i("LocalIntentSmoke", "Releasing test model")
            models.llm.unload()
        }
    }

    /** Captures the validated slots without creating real alarms or reminders on the phone. */
    private class RecordingSkill(override val id: String) : Skill {
        val calls = mutableListOf<Match>()
        override fun match(utterance: Utterance): Match? = null
        override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
            calls += match
            return AssistantResponse("Handled.")
        }
    }
}
