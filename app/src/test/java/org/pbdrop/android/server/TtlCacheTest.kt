package org.pbdrop.android.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TtlCacheTest {

    private var now = 0L
    private fun cache(entries: Int = 4, ttl: Long = 100) =
        TtlCache<String, String>(entries, ttl) { now }

    @Test
    fun storesAndReturns() {
        val cache = cache()
        cache.put("a", "1")
        assertEquals("1", cache.get("a"))
    }

    @Test
    fun expiresAfterTtl() {
        val cache = cache(ttl = 100)
        cache.put("a", "1")
        now = 99
        assertEquals("1", cache.get("a"))
        now = 101
        assertNull(cache.get("a"))
    }

    @Test
    fun evictsLeastRecentlyUsedBeyondCapacity() {
        val cache = cache(entries = 2)
        cache.put("a", "1")
        cache.put("b", "2")
        cache.get("a")          // refresh a
        cache.put("c", "3")     // evicts b (oldest untouched)
        assertEquals("1", cache.get("a"))
        assertNull(cache.get("b"))
        assertEquals("3", cache.get("c"))
    }

    @Test
    fun invalidateAndClear() {
        val cache = cache()
        cache.put("a", "1")
        cache.put("b", "2")
        cache.invalidate("a")
        assertNull(cache.get("a"))
        assertEquals("2", cache.get("b"))
        cache.clear()
        assertEquals(0, cache.size())
    }

    @Test
    fun expiredEntryDoesNotCountTowardsCapacity() {
        val cache = cache(entries = 1, ttl = 10)
        cache.put("a", "1")
        now = 50
        cache.put("b", "2")   // a is expired but still occupying the slot
        // a expired -> get misses; capacity keeps at most 1 live entry.
        assertNull(cache.get("a"))
        assertEquals("2", cache.get("b"))
    }
}