package com.example.myassistant.web

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-053 acceptance: two saved HTML fixtures yield the article text without navigation
 * boilerplate. Runs the real Readability4J + Jsoup (no network); the OkHttp client is only
 * constructed, never used, because these tests call parse() directly.
 */
class ReadabilityExtractorTest {

    private val extractor = ReadabilityExtractor(OkHttpClient())

    private fun fixture(name: String): String =
        javaClass.getResourceAsStream("/fixtures/$name")!!.readBytes().toString(Charsets.UTF_8)

    @Test
    fun news_fixture_yields_article_without_boilerplate() {
        val article = extractor.parse(fixture("news_article.html"), "https://example.com/news/flood-barrier")
        assertNotNull(article)
        article!!
        assertTrue("title should be the headline", article.title.contains("flood barrier"))
        // First, middle, and last paragraph all survive:
        assertTrue(article.text.contains("900 crore rupee project"))
        assertTrue(article.text.contains("110 millimetres in three hours"))
        assertTrue(article.text.contains("ward committees would receive the reports"))
        // Navigation, sidebar, ads, related links, and footer are gone:
        for (boilerplate in listOf(
            "Most read today", "Subscribe to the morning briefing", "All rights reserved",
            "Back to homepage", "Cricket scores", "Related stories", "Advertisement",
        )) {
            assertTrue("boilerplate leaked: $boilerplate", !article.text.contains(boilerplate))
        }
        assertTrue("article text should be substantial", article.text.length > 1500)
    }

    @Test
    fun blog_fixture_yields_post_without_chrome_or_comments() {
        val article = extractor.parse(fixture("blog_post.html"), "https://example.com/essays/dumbphone")
        assertNotNull(article)
        article!!
        assertTrue("title should be the post title", article.title.contains("dumbphone"))
        assertTrue(article.text.contains("thirty days in October"))
        assertTrue(article.text.contains("twelve minutes of scrolling"))
        assertTrue(article.text.contains("reset has survived the switch back"))
        for (boilerplate in listOf(
            "Leave a Reply", "Totally agree with you", "First! Great post", "Blogroll",
            "Recent posts", "Share this post", "All rights reserved", "Post comment",
        )) {
            assertTrue("boilerplate leaked: $boilerplate", !article.text.contains(boilerplate))
        }
        assertTrue("post text should be substantial", article.text.length > 1500)
    }

    @Test
    fun nav_only_page_falls_back_to_body_text_and_document_title() {
        // No <p> content for Readability4J to score → the Jsoup body().text() fallback must kick in.
        val html = "<html><head><title>Links page</title></head>" +
            "<body><nav><a href=\"/a\">Alpha</a> <a href=\"/b\">Beta</a></nav></body></html>"
        val article = extractor.parse(html, "https://example.com/links")
        assertNotNull("fallback must produce body text", article)
        article!!
        assertTrue(article.text.contains("Alpha"))
        assertTrue(article.text.contains("Beta"))
        assertEquals("Links page", article.title)
    }

    @Test
    fun empty_html_returns_null() {
        assertNull(extractor.parse("", "https://example.com/empty"))
    }

    @Test
    fun whitespace_only_body_returns_null() {
        assertNull(extractor.parse("<html><body>   </body></html>", "https://example.com/blank"))
    }

    @Test
    fun malformed_html_does_not_throw() {
        val article = extractor.parse(
            "<html><body><div><p>Unclosed paragraph with <b>bold",
            "https://example.com/broken",
        )
        // Either a cleaned result or null — never an exception.
        assertTrue(article == null || article.text.contains("Unclosed paragraph"))
    }
}
