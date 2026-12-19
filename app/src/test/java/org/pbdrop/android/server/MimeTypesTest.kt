package org.pbdrop.android.server

import org.junit.Assert.assertEquals
import org.junit.Test

class MimeTypesTest {

    @Test
    fun mapsEbookExtensions() {
        assertEquals("application/epub+zip", MimeTypes.forFileName("book.epub"))
        assertEquals("text/fb2", MimeTypes.forFileName("Книга.fb2"))
        assertEquals("application/pdf", MimeTypes.forFileName("doc.PDF"))
        assertEquals("text/plain; charset=utf-8", MimeTypes.forFileName("notes.txt"))
        assertEquals("image/vnd.djvu", MimeTypes.forFileName("scan.djvu"))
    }

    @Test
    fun fallsBackToOctetStream() {
        assertEquals(MimeTypes.FALLBACK, MimeTypes.forFileName("archive.7z"))
        assertEquals(MimeTypes.FALLBACK, MimeTypes.forFileName("noextension"))
    }
}