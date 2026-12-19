package org.pbdrop.android.preview.epub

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

class EpubCoverExtractorTest {

    private val extractor = EpubCoverExtractor()

    private fun sourceOf(bytes: ByteArray): CoverSource = object : CoverSource {
        override val sizeBytes: Long = bytes.size.toLong()

        override fun open(): InputStream = ByteArrayInputStream(bytes)
    }

    private val containerXml = """
        <?xml version="1.0"?>
        <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
          <rootfiles>
            <rootfile full-path="OEBPS/content.opf"
                      media-type="application/oebps-package+xml"/>
          </rootfiles>
        </container>
    """.trimIndent().toByteArray()

    private fun buildEpub(vararg entries: Pair<String, ByteArray>): ByteArray {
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
    fun extractsEpub3CoverImage() {
        val opf = """
            <?xml version="1.0"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
              <manifest>
                <item id="text" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
                <item id="cover" href="images/cover.jpg"
                      media-type="image/jpeg" properties="cover-image"/>
              </manifest>
            </package>
        """.trimIndent().toByteArray()
        val coverBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02)
        val epub = buildEpub(
            "META-INF/container.xml" to containerXml,
            "OEBPS/content.opf" to opf,
            "OEBPS/images/cover.jpg" to coverBytes,
        )

        val cover = extractor.extract(sourceOf(epub))

        assertEquals("image/jpeg", cover?.mimeType)
        assertArrayEquals(coverBytes, cover?.bytes)
    }

    @Test
    fun extractsEpub2MetaCoverWithRelativeHref() {
        val opf = """
            <?xml version="1.0"?>
            <package version="2.0" xmlns="http://www.idpf.org/2007/opf">
              <manifest>
                <item id="cover-img" href="../Images/cover.png" media-type="image/png"/>
              </manifest>
              <metadata>
                <meta name="cover" content="cover-img"/>
              </metadata>
            </package>
        """.trimIndent().toByteArray()
        val coverBytes = byteArrayOf(1, 2, 3)
        val epub = buildEpub(
            "META-INF/container.xml" to containerXml,
            "OEBPS/content.opf" to opf,
            "Images/cover.png" to coverBytes,
        )

        val cover = extractor.extract(sourceOf(epub))

        assertEquals("image/png", cover?.mimeType)
        assertArrayEquals(coverBytes, cover?.bytes)
    }

    @Test
    fun returnsNullWhenNoCoverDeclared() {
        val opf = """
            <?xml version="1.0"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
              <manifest>
                <item id="text" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
              </manifest>
            </package>
        """.trimIndent().toByteArray()
        val epub = buildEpub(
            "META-INF/container.xml" to containerXml,
            "OEBPS/content.opf" to opf,
        )

        assertNull(extractor.extract(sourceOf(epub)))
    }

    @Test
    fun returnsNullForGarbageInput() {
        assertNull(extractor.extract(sourceOf("not a zip".toByteArray())))
    }

    @Test
    fun resolvesRelativeHrefs() {
        assertEquals("OEBPS/images/cover.jpg", extractor.resolveHref("OEBPS", "images/cover.jpg"))
        assertEquals("Images/cover.png", extractor.resolveHref("OEBPS", "../Images/cover.png"))
        assertEquals("cover.jpg", extractor.resolveHref("", "./cover.jpg"))
    }
}