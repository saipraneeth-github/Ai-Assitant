package com.example.myassistant.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StreamingSpeechTest {
    @Test fun speaks_first_sentence_before_stream_ends() = runTest {
        val gate = CompletableDeferred<Unit>()
        val tts = FakeTts()
        val tokens = flow {
            emit("SUMMARY: The first sentence is here. ")
            gate.await()
            emit("The second one follows now.\nKEY POINTS:\n- a\n")
        }
        val job = async { speakStream(tokens, tts) }
        runCurrent()
        assertEquals(listOf("The first sentence is here."), tts.spoken)   // spoken while the model is still "generating"
        gate.complete(Unit)
        val result = job.await()
        assertEquals(listOf("The first sentence is here.", "The second one follows now."), tts.spoken)
        assertEquals(listOf("a"), result.keyPoints)
    }

    @Test fun generate_default_concatenates() = runTest {
        assertEquals("ab", FakeLlmEngine(listOf("a", "b")).generate("x"))
    }

    @Test fun fake_engine_loads_once() = runTest {
        val e = FakeLlmEngine(listOf("a"))
        e.generate("x"); e.generate("y")
        assertEquals(1, e.loadCount)
    }
}
