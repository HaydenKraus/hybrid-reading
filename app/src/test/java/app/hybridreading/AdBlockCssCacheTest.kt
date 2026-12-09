package app.hybridreading

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockCssCacheTest {
    @Test
    fun evictsByByteBudgetAndKeepsRecentEntry() {
        val cache = AdBlockCssCache(maxEntries = 16, maxBytes = 16)
        cache.getOrPut("a") { "aaaa" }
        cache.getOrPut("b") { "bbbb" }
        cache.getOrPut("a") { error("Cached CSS should be reused") }
        cache.getOrPut("c") { "cccc" }
        assertEquals(2, cache.size)
        assertEquals(16L, cache.retainedBytes)
        assertEquals("aaaa", cache.getOrPut("a") { error("Recent CSS should be retained") })
        assertEquals("new", cache.getOrPut("b") { "new" })
        assertTrue(cache.retainedBytes <= 16)
    }

    @Test
    fun oversizedCssIsReturnedButNeverRetainedAndEntryLimitStillApplies() {
        val cache = AdBlockCssCache(maxEntries = 1, maxBytes = 8)
        assertEquals("oversized", cache.getOrPut("big") { "oversized" })
        assertEquals(0, cache.size)
        cache.getOrPut("a") { "a" }
        cache.getOrPut("b") { "b" }
        assertEquals(1, cache.size)
        assertEquals("new", cache.getOrPut("a") { "new" })
    }
}
