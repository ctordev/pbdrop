package org.pbdrop.android.server.web

import android.content.ContentResolver
import android.net.Uri
import org.pbdrop.android.data.DocumentAccess
import org.pbdrop.android.data.DocumentEntry
import org.pbdrop.android.data.RootKind
import org.pbdrop.android.data.SharedRoot
import org.pbdrop.android.data.TreeWalk
import org.pbdrop.android.util.Formats

/**
 * Renders the server's HTML. Deliberately plain: no JavaScript, minimal
 * CSS, large tap targets — compatible with old e-reader browsers.
 *
 * Layout is a tile grid like an e-reader library: covers and artwork fill
 * each tile, the name sits below. CSS grid (Chromium 57+) with auto-fill
 * columns keeps the grid responsive without any scripting.
 */
object Pages {

    private const val TILE_FOLDER = "/art/tile_folder.png"
    private const val TILE_FILE = "/art/tile_file.png"
    private const val TILE_UP = "/art/tile_up.png"

    fun index(cr: ContentResolver, roots: List<SharedRoot>): String {
        val tiles = StringBuilder()
        if (roots.isEmpty()) {
            return document(
                "PB Drop",
                "<h1>PB Drop</h1><p class=\"meta\">Nothing shared yet. " +
                    "Add files or a folder in the PB Drop app.</p>"
            )
        }
        roots.forEachIndexed { i, root ->
            when (root.kind) {
                RootKind.TREE ->
                    tiles.append(tile("/b/$i", TILE_FOLDER, root.name + "/", ""))

                RootKind.FILE -> {
                    val (name, size) = DocumentAccess.fileMeta(cr, Uri.parse(root.uri))
                    val art =
                        if (name.endsWith(".epub", ignoreCase = true)) "/c/$i" else TILE_FILE
                    tiles.append(tile("/d/$i", art, name, sizeMeta(size)))
                }
            }
        }
        return document("PB Drop", "<h1>PB Drop</h1><div class=\"grid\">$tiles</div>")
    }

    fun browse(
        rootIndex: Int,
        root: SharedRoot,
        walk: TreeWalk,
        encode: (String) -> String,
    ): String {
        if (walk !is TreeWalk.Folder) {
            val text = if (walk is TreeWalk.File) {
                "This is a file, not a folder."
            } else {
                "Folder not found."
            }
            return message("PB Drop", text)
        }

        // Navigation: Home link plus breadcrumb down to the current folder.
        // Ancestors are links; the current folder is plain text.
        val nav = StringBuilder("<a href=\"/\">Home</a>")
        var chain = ""
        if (walk.crumbs.isEmpty()) {
            nav.append(" / ").append(escape(root.name))
        } else {
            nav.append(" / <a href=\"/b/$rootIndex\">").append(escape(root.name)).append("</a>")
            walk.crumbs.forEachIndexed { index, entry ->
                chain += "/" + encode(entry.docId)
                if (index == walk.crumbs.lastIndex) {
                    nav.append(" / ").append(escape(entry.name))
                } else {
                    nav.append(" / <a href=\"/b/$rootIndex$chain\">")
                        .append(escape(entry.name)).append("</a>")
                }
            }
        }

        val tiles = StringBuilder()
        // ".." goes one level up inside the tree. At the tree root there is
        // no parent, so the Home crumb is the only way out.
        if (walk.crumbs.isNotEmpty()) {
            val parentChain =
                walk.crumbs.dropLast(1).joinToString("") { "/" + encode(it.docId) }
            tiles.append(tile("/b/$rootIndex$parentChain", TILE_UP, "..", "up"))
        }
        walk.entries.forEach { entry ->
            val seg = encode(entry.docId)
            if (entry.isDirectory) {
                tiles.append(
                    tile("/b/$rootIndex$chain/$seg", TILE_FOLDER, entry.name + "/", entryMeta(entry))
                )
            } else {
                // EPUB files show their cover art; other files get the
                // document tile so folders and files stay visually distinct.
                val art =
                    if (entry.name.endsWith(".epub", ignoreCase = true)) {
                        "/c/$rootIndex$chain/$seg"
                    } else {
                        TILE_FILE
                    }
                tiles.append(tile("/d/$rootIndex$chain/$seg", art, entry.name, entryMeta(entry)))
            }
        }

        val empty = if (walk.entries.isEmpty()) {
            "<p class=\"meta\">Empty folder</p>"
        } else {
            ""
        }
        val body = "<div class=\"crumbs\">$nav</div><div class=\"grid\">$tiles</div>$empty"
        return document("PB Drop — ${escape(root.name)}", body)
    }

    fun message(title: String, text: String): String =
        document(title, "<p>$text</p><p><a href=\"/\">Home</a></p>")

    private fun tile(href: String, art: String, label: String, meta: String): String =
        "<a class=\"tile\" href=\"$href\">" +
            "<img class=\"art\" src=\"$art\" alt=\"\">" +
            "<span class=\"label\">" + escape(label) + "</span>" +
            (if (meta.isEmpty()) "" else "<span class=\"tilemeta\">$meta</span>") +
            "</a>"

    /** Size and modification date of a listing row, when known. */
    private fun entryMeta(entry: DocumentEntry): String {
        val parts = ArrayList<String>()
        if (entry.size >= 0) parts.add(Formats.size(entry.size))
        val date = Formats.date(entry.lastModified)
        if (date.isNotEmpty()) parts.add(date)
        return parts.joinToString(" \u00b7 ")
    }

    private fun sizeMeta(size: Long): String =
        if (size >= 0) Formats.size(size) else ""

    fun document(title: String, body: String): String = """
        <!DOCTYPE html>
        <html>
        <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <title>$title</title>
        <style>
        body { font-family: sans-serif; font-size: 18px; margin: 16px; color: #111111; }
        h1 { font-size: 22px; }
        a { color: #0d47a1; text-decoration: none; }
        .meta { color: #666666; font-size: 14px; }
        .crumbs { font-size: 14px; color: #666666; margin-bottom: 12px; }
        .crumbs a { color: #0d47a1; }
        .grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(104px, 1fr)); gap: 14px 12px; }
        a.tile { display: block; color: #111111; }
        a.tile:active .label { color: #0d47a1; }
        img.art { display: block; width: 100%; height: 156px; object-fit: cover; border-radius: 6px; background: #ECEFF1; }
        .label { display: block; margin-top: 5px; font-size: 13px; line-height: 1.25; word-break: break-word; }
        .tilemeta { display: block; font-size: 11px; color: #777777; }
        .footer { margin-top: 24px; font-size: 12px; color: #999999; }
        </style>
        </head>
        <body>
        $body
        <div class="footer">Served locally by PB Drop.</div>
        </body>
        </html>
    """.trimIndent()

    private fun escape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}