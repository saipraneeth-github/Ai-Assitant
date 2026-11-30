package com.example.myassistant.web

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** T-057: the chain tries providers in order; first non-empty wins; all-fail degrades to empty. */
class PrivateSearchChainTest {

    private class FakeProvider(override val id: String, private val hits: List<WebHit>) : PrivateSearchProvider {
        var calls = 0
            private set
        override suspend fun search(query: String): List<WebHit> {
            calls++
            return hits
        }
    }

    private val hitA = WebHit("A", "https://a.example.com", "snippet a")
    private val hitB = WebHit("B", "https://b.example.com", "snippet b")

    @Test
    fun first_non_empty_wins_and_second_is_not_called() = runTest {
        val first = FakeProvider("first", listOf(hitA))
        val second = FakeProvider("second", listOf(hitB))
        val chain = PrivateSearchChain(listOf(first, second))
        assertEquals(listOf(hitA), chain.search("q"))
        assertEquals(1, first.calls)
        assertEquals(0, second.calls)
    }

    @Test
    fun falls_through_to_second_when_first_is_empty() = runTest {
        val first = FakeProvider("first", emptyList())
        val second = FakeProvider("second", listOf(hitB))
        val chain = PrivateSearchChain(listOf(first, second))
        assertEquals(listOf(hitB), chain.search("q"))
        assertEquals(1, first.calls)
        assertEquals(1, second.calls)
    }

    @Test
    fun all_empty_returns_empty() = runTest {
        val chain = PrivateSearchChain(listOf(FakeProvider("a", emptyList()), FakeProvider("b", emptyList())))
        assertTrue(chain.search("q").isEmpty())
    }

    @Test
    fun no_providers_returns_empty() = runTest {
        assertTrue(PrivateSearchChain(emptyList()).search("q").isEmpty())
    }

    @Test
    fun hit_order_is_preserved() = runTest {
        val provider = FakeProvider("p", listOf(hitA, hitB))
        assertEquals(listOf(hitA, hitB), PrivateSearchChain(listOf(provider)).search("q"))
    }
}
