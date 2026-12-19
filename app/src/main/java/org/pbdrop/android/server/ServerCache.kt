package org.pbdrop.android.server

import android.util.LruCache
import org.pbdrop.android.data.RootKind
import org.pbdrop.android.data.SharedRoot
import org.pbdrop.android.data.TreeWalk
import org.pbdrop.android.preview.Cover

/**
 * Process-wide caches shared by the HTTP router and the background indexer:
 * one place to warm, so a tile the indexer already extracted is served from
 * memory without re-parsing the file.
 */
object ServerCache {

    /** SAF walks and metadata are IPC-heavy; short TTL keeps them fresh. */
    const val LISTING_TTL_MS = 30_000L
    private const val CACHE_ENTRIES = 64

    val listings = TtlCache<String, TreeWalk>(CACHE_ENTRIES, LISTING_TTL_MS)
    val metas = TtlCache<String, Pair<String, Long>>(CACHE_ENTRIES, LISTING_TTL_MS)

    /** Cover art, keyed per document plus modification time. */
    val covers = object : LruCache<String, Cover>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Cover): Int = value.bytes.size
    }

    fun listingKey(rootUri: String, docIds: List<String>): String =
        rootUri + "|" + docIds.joinToString("\u0000")

    /** Tree documents carry an id and mtime; single-file roots carry neither. */
    fun coverKey(root: SharedRoot, docId: String, lastModified: Long, name: String, size: Long): String =
        if (root.kind == RootKind.TREE) "$docId:$lastModified" else "$name:$size"
}