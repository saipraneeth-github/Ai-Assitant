package com.example.myassistant.skills

import android.content.Context
import com.example.myassistant.core.FakeLlmEngine
import com.example.myassistant.core.FakeTts
import com.example.myassistant.core.InputOrigin
import com.example.myassistant.core.Match
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.web.Article
import com.example.myassistant.web.PrivatePipeline
import com.example.myassistant.web.SearchCache
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardSummarizeSkillTest {
    @Test fun matches_only_the_two_clipboard_phrases() {
        val skill = skill()
        assertNotNull(skill.match(Utterance("summarize clipboard")))
        assertNotNull(skill.match(Utterance("Summarize the clipboard!")))
        assertNotNull(skill.match(Utterance("summarize what I copied")))
        assertNotNull(skill.match(Utterance("summarise clipboard")))
        assertNull(skill.match(Utterance("summarize this article")))
        assertNull(skill.match(Utterance("read my clipboard")))
    }

    @Test fun refuses_when_window_not_focused_and_never_reads_clipboard() = runTest {
        var reads = 0
        val skill = skill(focused = false, readClipboard = { reads++; "secret text" })
        val response = skill.run(ctx, Utterance("summarize clipboard"), Match(1f))
        assertEquals(0, reads)
        assertTrue(response.spoken.contains("keep it on screen"))
    }

    @Test fun refuses_indirect_utterances() = runTest {
        var reads = 0
        val skill = skill(readClipboard = { reads++; "text" })
        val response = skill.run(ctx, Utterance("summarize clipboard", InputOrigin.EXTERNAL_CONTENT), Match(1f))
        assertEquals(0, reads)
        assertTrue(response.spoken.contains("ask directly"))
    }

    @Test fun empty_clipboard_is_handled() = runTest {
        val skill = skill(readClipboard = { "   " })
        val response = skill.run(ctx, Utterance("summarize clipboard"), Match(1f))
        assertEquals("Your clipboard is empty.", response.spoken)
    }

    @Test fun blocked_clipboard_is_not_reported_as_empty() = runTest {
        val skill = skill(readClipboard = { throw SecurityException() })
        val response = skill.run(ctx, Utterance("summarize clipboard"), Match(1f))
        assertTrue(response.spoken.contains("blocked clipboard access"))
    }

    @Test fun url_clipboard_requires_approval_before_summarizeUrl() = runTest {
        val fetched = mutableListOf<String>()
        val skill = skill(
            readClipboard = { "https://example.org/story" },
            fetch = { fetched += it; Article(it, "Story", "A new railway station opened on Monday. It connects two suburbs.") },
        )
        val offer = skill.run(ctx, Utterance("summarize clipboard"), Match(1f))
        assertTrue(offer.display.endsWith("https://example.org/story"))
        assertTrue(fetched.isEmpty())
        val response = checkNotNull(offer.pending).onReply(Utterance("yes"))
        assertEquals(listOf("https://example.org/story"), fetched)
        assertEquals("https://example.org/story", response.sources.single().url)
    }

    @Test fun plain_text_clipboard_is_summarized_locally() = runTest {
        val skill = skill(readClipboard = { "The council approved the budget on Tuesday. Spending rises by two percent." })
        val response = skill.run(ctx, Utterance("summarize what I copied"), Match(1f))
        assertTrue(response.display.contains("budget"))
        assertTrue(response.sources.isEmpty())
    }

    private fun skill(
        focused: Boolean = true,
        readClipboard: (Context) -> String? = { null },
        fetch: suspend (String) -> Article? = { null },
    ): ClipboardSummarizeSkill {
        val pipeline = PrivatePipeline(
            llm = FakeLlmEngine(listOf("SUMMARY: A new railway station opened and the council approved the budget.\nKEY POINTS:\n- point")),
            preload = {},
            tts = FakeTts(),
            isModelInstalled = { true },
            fetchArticle = fetch,
            search = { emptyList() },
            parseUrl = { it.takeIf { url -> url.startsWith("https://") } },
        )
        val web = WebSkill({ true }, { true }, { emptyList() }, SearchCache(), requireConfirmation = { false })
        return ClipboardSummarizeSkill(
            pipeline = pipeline,
            isFocused = { focused },
            offerUrlSummary = { url -> web.offerSharedPage(url) { pipeline.summarizeUrl(it.toString()) } },
            readClipboard = readClipboard,
        )
    }

    private val ctx = object : SkillContext {
        override val appContext: Context = android.content.ContextWrapper(null)
    }
}
