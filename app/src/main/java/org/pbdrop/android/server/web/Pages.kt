package org.pbdrop.android.server.web

import android.content.ContentResolver
import android.net.Uri
import org.pbdrop.android.data.DocumentAccess
import org.pbdrop.android.data.RootKind
import org.pbdrop.android.data.SharedRoot
import org.pbdrop.android.data.TreeWalk
import org.pbdrop.android.util.Formats

/**
 * Renders the server's HTML. Deliberately plain: no JavaScript, minimal
 * CSS, large tap targets — compatible with old e-reader browsers.
 */
object Pages {

    fun index(cr: ContentResolver, roots: List<SharedRoot>): String {
        val items = StringBuilder()
        if (roots.isEmpty()) {
            items.append(
                "<li class=\"meta\">Nothing shared yet. " +
                    "Add files or a folder in the PB Drop app.</li>"
            )
        }
        roots.forEachIndexed { i, root ->
            when (root.kind) {
                RootKind.TREE ->
                    items.append("<li><a href=\"/b/$i\">")
                        .append(escape(root.name)).append("/</a></li>")

                RootKind.FILE -> {
                    val (_, size) = DocumentAccess.fileMeta(cr, Uri.parse(root.uri))
                    val meta = if (size >= 0) {
                        " <span class=\"meta\">(" + Formats.size(size) + ")</span>"
                    } else {
                        ""
                    }
                    items.append("<li><a href=\"/d/$i\">")
                        .append(escape(root.name)).append("</a>").append(meta).append("</li>")
                }
            }
        }
        return document("PB Drop", "<h1>PB Drop</h1><ul>$items</ul>")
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
        val nav = StringBuilder("<a href=\"/\">Home</a>")
        nav.append(" / <a href=\"/b/$rootIndex\">").append(escape(root.name)).append("</a>")
        var chain = ""
        walk.crumbs.forEach { entry ->
            chain += "/" + encode(entry.docId)
            nav.append(" / <a href=\"/b/$rootIndex$chain\">")
                .append(escape(entry.name)).append("</a>")
        }

        // ".." entry navigates to the parent folder (or the index at the root).
        val parentChain = walk.crumbs.dropLast(1).joinToString("") { "/" + encode(it.docId) }
        val upHref = if (walk.crumbs.isEmpty()) "/" else "/b/$rootIndex$parentChain"

        val items = StringBuilder()
        items.append("<li><a href=\"$upHref\">..</a> <span class=\"meta\">up</span></li>")
        if (walk.entries.isEmpty()) {
            items.append("<li class=\"meta\">Empty folder</li>")
        }
        walk.entries.forEach { entry ->
            val seg = encode(entry.docId)
            if (entry.isDirectory) {
                items.append("<li><a href=\"/b/$rootIndex$chain/$seg\">")
                    .append(escape(entry.name)).append("/</a></li>")
            } else {
                val meta = if (entry.size >= 0) {
                    " <span class=\"meta\">(" + Formats.size(entry.size) + ")</span>"
                } else {
                    ""
                }
                items.append("<li><a href=\"/d/$rootIndex$chain/$seg\">")
                    .append(escape(entry.name)).append("</a>").append(meta).append("</li>")
            }
        }

        val body = "<div class=\"crumbs\">$nav</div><ul>$items</ul>"
        return document("PB Drop — ${escape(root.name)}", body)
    }

    fun message(title: String, text: String): String =
        document(title, "<p>$text</p><p><a href=\"/\">Home</a></p>")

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
        ul { list-style: none; padding: 0; margin: 8px 0; }
        li { margin: 12px 0; }
        a { display: inline-block; padding: 4px 2px; color: #0d47a1; text-decoration: none; word-break: break-all; }
        .meta { color: #666666; font-size: 14px; }
        .crumbs { font-size: 14px; color: #666666; margin-bottom: 8px; }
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