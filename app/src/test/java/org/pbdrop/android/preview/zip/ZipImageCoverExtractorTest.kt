package org.pbdrop.android.preview.zip

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.pbdrop.android.preview.CoverSource

class ZipImageCoverExtractorTest {

    private val extractor = ZipImageCoverExtractor()

    private fun sourceOf(bytes: ByteArray): CoverSource = object : CoverSource {
        override val sizeBytes: Long = bytes.size.toLong()

        override fun open(): InputStream = ByteArrayInputStream(bytes)
    }

    private fun buildZip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun takesFirstImageEntryInZipOrder() {
        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)
        val zip = buildZip(
            "content.txt" to "not an image".toByteArray(),
            "images/page1.png" to pngBytes,
            "images/page2.png" to byteArrayOf(9, 9, 9),
        )

        val cover = extractor.extract(sourceOf(zip))

        assertEquals("image/png", cover?.mimeType)
        assertArrayEquals(pngBytes, cover?.bytes)
    }

    @Test
    fun returnsNullWhenNoImageEntries() {
        val zip = buildZip(
            "content.txt" to "plain text".toByteArray(),
            "styles.css" to "body {}".toByteArray(),
        )

        assertNull(extractor.extract(sourceOf(zip)))
    }

    @Test
    fun returnsNullForGarbageInput() {
        assertNull(extractor.extract(sourceOf("this is not a zip archive".toByteArray())))
    }

    @Test
    fun returnsNullForTruncatedArchive() {
        // Cut the archive in the middle of the first entry's compressed data:
        // draining it to reach the next entry hits EOF, which raises an
        // IOException that extract() must contain and report as "no cover".
        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)
        val zip = buildZip(
            "content.txt" to "hello".toByteArray(),
            "images/page.png" to pngBytes,
        )
        // Local file header is 30 bytes + 11 bytes of name; keep a few bytes
        // of the first entry's deflate data and drop the rest.
        val truncated = zip.copyOfRange(0, 45)

        assertNull(extractor.extract(sourceOf(truncated)))
    }

    @Test
    fun claimsContainerExtensionsOnly() {
        assertEquals(setOf("zip", "cbz", "docx", "odt"), extractor.extensions)
        assertEquals(false, extractor.fallback)
    }
}
