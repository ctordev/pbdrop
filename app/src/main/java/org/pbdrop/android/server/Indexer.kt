package org.pbdrop.android.server

import android.content.Context
import android.net.Uri
import org.pbdrop.android.data.BookRepository
import org.pbdrop.android.data.DocumentAccess
import org.pbdrop.android.data.DocumentEntry
import org.pbdrop.android.data.RootKind
import org.pbdrop.android.data.SharedRoot
import org.pbdrop.android.data.TreeWalk
import org.pbdrop.android.preview.Cover
import org.pbdrop.android.preview.CoverArt

/**
 * Background pre-indexing of the shared library.
 *
 * Walking a large tree and extracting cover art on demand makes the first
 * page view in the reader's browser slow and the tiles pop in one by one.
 * The indexer walks every tree breadth-first (warming the listing cache),
 * then pre-extracts cover art for previewable files (warming the cover
 * cache), reporting progress so the app UI can show it.
 *
 * Bounds: at most [MAX_FOLDERS] folders and [MAX_FILES] files per run, so a
 * huge library cannot tie up the worker thread forever. Runs on a single
 * background thread chosen by the caller; [cancel] aborts between items.
 */
class Indexer(
    private val context: Context,
    private val repository: BookRepository,
) {

    enum class Phase { SCANNING, COVERS }

    data class Progress(
        val phase: Phase,
        val done: Int,
        val total: Int,
        val current: String,
    )

    @Volatile
    private var cancelled = false

    fun cancel() {
        cancelled = true
    }

    /** Blocks until the run finishes or is cancelled. */
    fun run(onProgress: (Progress) -> Unit) {
        cancelled = false
        android.util.Log.i("PBDrop", "index run start, roots=${repository.roots().size}")
        onProgress(Progress(Phase.SCANNING, 0, 0, ""))

        val queue = ArrayList<Item>()
        for (root in repository.roots()) {
            if (cancelled) return
            when (root.kind) {
                RootKind.TREE -> walkRoot(root, queue)
                RootKind.FILE -> warmFileMeta(root)
            }
        }

        val total = queue.size
        android.util.Log.i("PBDrop", "index scan done, files=$total")
        var done = 0
        for (item in queue) {
            if (cancelled) return
            val key = ServerCache.coverKey(
                item.root,
                item.entry.docId,
                item.entry.lastModified,
                item.entry.name,
                item.entry.size,
            )
            // Cached covers are not re-extracted; re-runs stay cheap.
            val cover = ServerCache.covers.get(key) ?: runCatching {
                CoverArt.extract(
                    item.entry.name,
                    DocumentSources.of(context, item.root, item.entry),
                )
            }.getOrNull()
            ServerCache.covers.put(key, cover ?: Cover.NO_COVER)
            done++
            onProgress(Progress(Phase.COVERS, done, total, item.entry.name))
        }
    }

    private class Item(val root: SharedRoot, val entry: DocumentEntry)

    /** Breadth-first walk of one tree; collects previewable files. */
    private fun walkRoot(root: SharedRoot, queue: ArrayList<Item>) {
        val treeUri = Uri.parse(root.uri)
        val rootDocId = DocumentAccess.treeRootDocId(treeUri)
        val folders = ArrayDeque<Pair<List<String>, String>>()
        folders.addLast(emptyList<String>() to rootDocId)
        var visited = 0
        while (folders.isNotEmpty() && queue.size < MAX_FILES && visited < MAX_FOLDERS) {
            if (cancelled) return
            val (chain, _) = folders.removeFirst()
            visited++
            val walked: TreeWalk? = runCatching {
                DocumentAccess.walkTree(context.contentResolver, treeUri, rootDocId, chain)
            }.getOrNull()
            val walk = walked as? TreeWalk.Folder ?: continue
            ServerCache.listings.put(ServerCache.listingKey(root.uri, chain), walk)
            for (entry in walk.entries) {
                if (queue.size >= MAX_FILES) break
                if (entry.isDirectory) {
                    folders.addLast(chain + entry.docId to entry.docId)
                } else if (CoverArt.supportsPreview(entry.name)) {
                    queue.add(Item(root, entry))
                }
            }
        }
    }

    private fun warmFileMeta(root: SharedRoot) {
        val uri = Uri.parse(root.uri)
        val meta = runCatching { DocumentAccess.fileMeta(context.contentResolver, uri) }
            .getOrNull() ?: return
        ServerCache.metas.put(uri.toString(), meta)
    }

    companion object {
        private const val MAX_FOLDERS = 200
        private const val MAX_FILES = 400
    }
}