package org.pbdrop.android.server

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import android.util.Log
import fi.iki.elonen.NanoHTTPD
import org.pbdrop.android.R
import org.pbdrop.android.data.BookRepository
import org.pbdrop.android.data.DocumentEntry
import org.pbdrop.android.data.DocumentAccess
import org.pbdrop.android.data.RootKind
import org.pbdrop.android.data.SharedRoot
import org.pbdrop.android.data.TreeWalk
import org.pbdrop.android.server.web.Pages
import org.pbdrop.android.util.Translit
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URLEncoder

/**
 * HTTP entry point.
 *
 * Routes:
 *  - GET /                         index of shared roots
 *  - GET /b/<root>/<segments...>   browse a shared folder tree
 *  - GET /d/<root>/<segments...>   download a shared file
 *  - GET /c/<root>/<segments...>   cover art of a shared file (EPUB), or a
 *                                  bundled placeholder when there is none
 *  - GET /art/<name>               bundled tile artwork (folder/file/up)
 *
 * Segments after the root index are base64url-encoded document ids.
 * NanoHTTPD percent-decodes the request URI before serving, and raw
 * document ids may contain '/', '%' or other characters that would
 * corrupt path parsing; base64url survives decoding unchanged.
 */
class BookHttpRouter(
    port: Int,
    private val context: Context,
    private val repository: BookRepository,
) : NanoHTTPD(port) {

    override fun serve(session: IHTTPSession): Response {
        val path = (session.uri ?: "/").substringBefore('?').trimStart('/')
        val segments = path.split('/').filter { it.isNotEmpty() }
        return try {
            when {
                segments.isEmpty() ->
                    html(Pages.index(context.contentResolver, repository.roots()))

                segments[0] == "b" && segments.size >= 2 -> {
                    val rootIndex = segments[1].toIntOrNull()
                    val root = rootIndex?.let { repository.roots().getOrNull(it) }
                    if (root == null) {
                        errorResponse("Not found")
                    } else {
                        html(Pages.browse(rootIndex, root, walk(root, segments.drop(2))) { encodeSegment(it) })
                    }
                }

                segments[0] == "d" && segments.size >= 2 -> {
                    val rootIndex = segments[1].toIntOrNull()
                    val root = rootIndex?.let { repository.roots().getOrNull(it) }
                    if (root == null) errorResponse("Not found") else download(root, segments.drop(2))
                }

                segments[0] == "c" && segments.size >= 2 -> {
                    val rootIndex = segments[1].toIntOrNull()
                    val root = rootIndex?.let { repository.roots().getOrNull(it) }
                    if (root == null) errorResponse("Not found") else cover(root, segments.drop(2))
                }

                segments[0] == "art" && segments.size == 2 -> tileAsset(segments[1])

                else -> errorResponse("Not found")
            }
        } catch (e: Exception) {
            errorResponse("Internal error")
        }
    }

    /** Resolves URL segments to a tree walk; malformed segments yield NotFound. */
    private fun walk(root: SharedRoot, encodedSegments: List<String>): TreeWalk {
        if (root.kind != RootKind.TREE) return TreeWalk.NotFound
        val docIds = encodedSegments.mapNotNull { decodeSegment(it) }
        if (docIds.size != encodedSegments.size) return TreeWalk.NotFound
        return try {
            val treeUri = Uri.parse(root.uri)
            DocumentAccess.walkTree(
                context.contentResolver,
                treeUri,
                DocumentAccess.treeRootDocId(treeUri),
                docIds,
            )
        } catch (e: Exception) {
            TreeWalk.NotFound
        }
    }

    private fun download(root: SharedRoot, encodedSegments: List<String>): Response {
        return when (root.kind) {
            RootKind.FILE -> {
                if (encodedSegments.isNotEmpty()) return errorResponse("Not found")
                val uri = Uri.parse(root.uri)
                val (name, size) = DocumentAccess.fileMeta(context.contentResolver, uri)
                val stream = try {
                    context.contentResolver.openInputStream(uri)
                } catch (e: Exception) {
                    Log.e(TAG, "open failed for $uri", e)
                    null
                } ?: return errorResponse(context.getString(R.string.error_cannot_open))
                fileResponse(stream, name, size)
            }

            RootKind.TREE -> {
                val walk = walk(root, encodedSegments)
                if (walk !is TreeWalk.File) return errorResponse("Not found")
                val treeUri = Uri.parse(root.uri)
                val stream =
                    DocumentAccess.openDocument(
                        context.contentResolver,
                        treeUri,
                        walk.entry.docId
                    )
                        ?: return errorResponse(context.getString(R.string.error_cannot_open))
                fileResponse(stream, walk.entry.name, walk.entry.size)
            }
        }
    }

    /**
     * Cover art for a shared file. EPUB covers are extracted from the package
     * metadata; everything else (and EPUBs without cover art) gets the
     * bundled placeholder, so the library page renders uniformly.
     */
    private fun cover(root: SharedRoot, encodedSegments: List<String>): Response {
        val entry = if (root.kind == RootKind.FILE) {
            if (encodedSegments.isNotEmpty()) return errorResponse("Not found")
            val (name, size) =
                DocumentAccess.fileMeta(context.contentResolver, Uri.parse(root.uri))
            DocumentEntry(docId = root.uri, name = name, isDirectory = false, size = size)
        } else {
            val walk = walk(root, encodedSegments)
            if (walk !is TreeWalk.File) return errorResponse("Not found")
            walk.entry
        }
        val key = if (root.kind == RootKind.TREE) {
            "${entry.docId}:${entry.lastModified}"
        } else {
            // Single-file roots carry no document id; name plus size is a
            // good enough invalidation key.
            "${entry.name}:${entry.size}"
        }
        val cover = coverCache.get(key) ?: extractCover(root, entry).let {
            (it ?: EpubCover.Cover.NO_COVER).also { cached -> coverCache.put(key, cached) }
        }
        return if (cover.bytes.isEmpty()) {
            imageResponse(placeholderBytes, "image/png")
        } else {
            imageResponse(cover.bytes, cover.mimeType)
        }
    }

    private fun extractCover(root: SharedRoot, entry: DocumentEntry): EpubCover.Cover? {
        if (!entry.name.endsWith(".epub", ignoreCase = true)) return null
        return EpubCover.extract { openForCover(root, entry) }
    }

    private fun openForCover(root: SharedRoot, entry: DocumentEntry): InputStream? =
        when (root.kind) {
            RootKind.TREE -> DocumentAccess.openDocument(
                context.contentResolver,
                Uri.parse(root.uri),
                entry.docId
            )

            RootKind.FILE -> context.contentResolver.openInputStream(Uri.parse(root.uri))
        }

    /** Bundled tile artwork, served from a small in-memory cache. */
    private fun tileAsset(name: String): Response {
        if (name !in TILE_ASSETS) return errorResponse("Not found")
        val bytes = assetCache.getOrPut(name) {
            context.assets.open(name).use { it.readBytes() }
        }
        return imageResponse(bytes, "image/png")
    }

    private val placeholderBytes: ByteArray by lazy {
        context.assets.open("no_cover.png").use { it.readBytes() }
    }

    private fun imageResponse(bytes: ByteArray, mimeType: String): Response {
        val response = NanoHTTPD.newFixedLengthResponse(
            Response.Status.OK, mimeType, ByteArrayInputStream(bytes), bytes.size.toLong()
        )
        response.addHeader("Cache-Control", "no-store")
        return response
    }

    private fun fileResponse(stream: InputStream, name: String, size: Long): Response {
        val contentType = MimeTypes.forFileName(name)
        val response = if (size >= 0) {
            NanoHTTPD.newFixedLengthResponse(Response.Status.OK, contentType, stream, size)
        } else {
            NanoHTTPD.newChunkedResponse(Response.Status.OK, contentType, stream)
        }
        response.addHeader(
            "Content-Disposition",
            "attachment; filename=\"${Translit.asciiName(name)}\"; filename*=UTF-8''${percentEncode(name)}"
        )
        response.addHeader("Cache-Control", "no-store")
        return response
    }

    private fun html(body: String): Response {
        val response = NanoHTTPD.newFixedLengthResponse(Response.Status.OK, MIME_HTML_UTF8, body)
        response.addHeader("Cache-Control", "no-store")
        return response
    }

    private fun errorResponse(message: String): Response =
        NanoHTTPD.newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAIN_UTF8, message)

    companion object {
        private const val TAG = "PBDrop"

        private const val MIME_HTML_UTF8 = "text/html; charset=utf-8"
        private const val MIME_PLAIN_UTF8 = "text/plain; charset=utf-8"

        /** Cover cache, keyed by document id plus modification time. */
        private val coverCache = object : LruCache<String, EpubCover.Cover>(8 * 1024 * 1024) {
            override fun sizeOf(key: String, value: EpubCover.Cover): Int = value.bytes.size
        }

        private val TILE_ASSETS = setOf("tile_folder.png", "tile_file.png", "tile_up.png")
        private val assetCache = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

        fun encodeSegment(docId: String): String =
            Base64.encodeToString(docId.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP)

        fun decodeSegment(segment: String): String? = runCatching {
            String(Base64.decode(segment, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8)
        }.getOrNull()

        private fun percentEncode(value: String): String =
            URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
}