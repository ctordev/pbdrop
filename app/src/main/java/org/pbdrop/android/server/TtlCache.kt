package org.pbdrop.android.server

/**
 * Bounded time-to-live cache for expensive, rarely-changing server lookups
 * (SAF folder listings, file metadata).
 *
 * Entries expire after [ttlMillis] and the map evicts least-recently-used
 * entries beyond [maxEntries], so a misbehaving provider or a huge shared
 * tree cannot grow memory without bound. The clock is injectable for tests.
 */
class TtlCache<K : Any, V : Any>(
    private val maxEntries: Int,
    private val ttlMillis: Long,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    private class Entry<V>(val value: V, val storedAt: Long)

    private val map = object : LinkedHashMap<K, Entry<V>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, Entry<V>>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun get(key: K): V? {
        val entry = map[key] ?: return null
        if (clock() - entry.storedAt > ttlMillis) {
            map.remove(key)
            return null
        }
        return entry.value
    }

    @Synchronized
    fun put(key: K, value: V) {
        map[key] = Entry(value, clock())
    }

    @Synchronized
    fun invalidate(key: K) {
        map.remove(key)
    }

    @Synchronized
    fun clear() {
        map.clear()
    }

    /** Current entry count; exposed for tests and diagnostics. */
    @Synchronized
    fun size(): Int = map.size
}