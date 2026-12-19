package org.pbdrop.android.server.web

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pbdrop.android.data.DocumentEntry
import org.pbdrop.android.data.RootKind
import org.pbdrop.android.data.SharedRoot
import org.pbdrop.android.data.TreeWalk

class PagesTest {

    private val root = SharedRoot("content://test/tree/primary%3ABooks", RootKind.TREE, "Books")

    private fun entry(name: String, dir: Boolean): DocumentEntry = DocumentEntry(
        docId = "primary:Books/$name",
        name = name,
        isDirectory = dir,
        size = 1024,
        lastModified = 0,
    )

    @Test
    fun rendersTilesWithDistinctArt() {
        val walk = TreeWalk.Folder(
            crumbs = emptyList(),
            entries = listOf(
                entry("Novels", dir = true),
                entry("book.epub", dir = false),
                entry("book.mobi", dir = false),
                entry("scan.pdf", dir = false),
                entry("notes.txt", dir = false),
            ),
        )
        val html = Pages.browse(0, root, walk) { "SEG" }

        // Folders get the folder tile and a trailing slash.
        assertTrue(html.contains("tile_folder.png"))
        assertTrue(html.contains(">Novels/<"))
        // Every format the previewers attempt gets the cover route...
        assertTrue(html.contains("/c/0/SEG"))
        // ...while plain text keeps the document tile.
        assertTrue(html.contains("tile_file.png"))
        // The tree root has no parent, so no up tile.
        assertFalse(html.contains("tile_up.png"))
    }

    @Test
    fun upTileOnlyBelowTheRoot() {
        val walk = TreeWalk.Folder(
            crumbs = listOf(entry("Novels", dir = true)),
            entries = listOf(entry("book.epub", dir = false)),
        )
        val html = Pages.browse(0, root, walk) { "SEG" }

        assertTrue(html.contains("tile_up.png"))
        // The up tile points at the tree root folder.
        assertTrue(
            html.contains("<a class=\"tile\" href=\"/b/0\"><img class=\"art\" src=\"/art/tile_up.png\"")
        )
        // The current folder is plain text; ancestors stay links.
        assertTrue(html.contains("/ <a href=\"/b/0\">Books</a> / Novels<"))
    }
}