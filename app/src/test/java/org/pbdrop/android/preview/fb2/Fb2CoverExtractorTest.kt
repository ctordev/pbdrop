package org.pbdrop.android.preview.fb2

import java.io.ByteArrayInputStream
import java.io.InputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.pbdrop.android.preview.CoverSource

class Fb2CoverExtractorTest {

    private val extractor = Fb2CoverExtractor()

    private fun sourceOf(bytes: ByteArray): CoverSource = object : CoverSource {
        override val sizeBytes: Long = bytes.size.toLong()

        override fun open(): InputStream = ByteArrayInputStream(bytes)
    }

    /** Reference encoder used only to build test inputs. */
    private fun b64(bytes: ByteArray): String =
        java.util.Base64.getEncoder().encodeToString(bytes)

    private val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)
    private val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 9, 8, 7)

    @Test
    fun prefersBinaryReferencedByCoverpage() {
        // The coverpage reference points at the second binary; document order
        // alone would pick the first one.
        val xml = """
            <?xml version="1.0"?>
            <Fiction xmlns="http://www.gribuser.ru/xml/fictionbook/2.0">
              <description>
                <title-info>
                  <book-title>Test</book-title>
                  <coverpage>
                    <image href="#cover"/>
                  </coverpage>
                </title-info>
              </description>
              <body/>
              <binary id="other" content-type="image/png">${b64(pngBytes)}</binary>
              <binary id="cover" content-type="image/jpeg">${b64(jpegBytes)}</binary>
            </Fiction>
        """.trimIndent().toByteArray()

        val cover = extractor.extract(sourceOf(xml))

        assertEquals("image/jpeg", cover?.mimeType)
        assertArrayEquals(jpegBytes, cover?.bytes)
    }

    @Test
    fun fallsBackToFirstImageBinaryWithoutReference() {
        val xml = """
            <?xml version="1.0"?>
            <Fiction xmlns="http://www.gribuser.ru/xml/fictionbook/2.0">
              <description>
                <title-info>
                  <book-title>Test</book-title>
                </title-info>
              </description>
              <body/>
              <binary id="first" content-type="image/png">${b64(pngBytes)}</binary>
              <binary id="second" content-type="image/jpeg">${b64(jpegBytes)}</binary>
            </Fiction>
        """.trimIndent().toByteArray()

        val cover = extractor.extract(sourceOf(xml))

        assertEquals("image/png", cover?.mimeType)
        assertArrayEquals(pngBytes, cover?.bytes)
    }

    @Test
    fun returnsNullWhenOnlyTextBinaries() {
        val xml = """
            <?xml version="1.0"?>
            <Fiction xmlns="http://www.gribuser.ru/xml/fictionbook/2.0">
              <description>
                <title-info>
                  <book-title>Test</book-title>
                </title-info>
              </description>
              <body/>
              <binary id="notes" content-type="text/plain">just notes</binary>
            </Fiction>
        """.trimIndent().toByteArray()

        assertNull(extractor.extract(sourceOf(xml)))
    }

    @Test
    fun returnsNullForMalformedXml() {
        assertNull(extractor.extract(sourceOf("this is not XML at all".toByteArray())))
    }

    @Test
    fun returnsNullWhenBinaryPayloadIsNotBase64() {
        val xml = """
            <?xml version="1.0"?>
            <Fiction xmlns="http://www.gribuser.ru/xml/fictionbook/2.0">
              <body/>
              <binary id="cover" content-type="image/png">not base64!!</binary>
            </Fiction>
        """.trimIndent().toByteArray()

        assertNull(extractor.extract(sourceOf(xml)))
    }

    @Test
    fun returnsNullForOversizedDocument() {
        // The DOM parse is capped at 12 MB of XML; a larger fb2 must yield
        // null rather than a multi-hundred-MB document. The payload below is
        // valid Base64 that would decode under the cover cap if it were read.
        val filler = "A".repeat(13 * 1024 * 1024)
        val xml = """
            <?xml version="1.0"?>
            <Fiction xmlns="http://www.gribuser.ru/xml/fictionbook/2.0">
              <body/>
              <binary id="cover" content-type="image/png">$filler</binary>
            </Fiction>
        """.trimIndent().toByteArray()

        assertNull(extractor.extract(sourceOf(xml)))
    }

    @Test
    fun returnsNullWhenDocumentTypeIsDeclared() {
        // DTDs are rejected outright (entity-expansion bombs, XXE).
        val xml = """
            <?xml version="1.0"?>
            <!DOCTYPE Fiction [<!ENTITY cover "ignored">]>
            <Fiction xmlns="http://www.gribuser.ru/xml/fictionbook/2.0">
              <body/>
            </Fiction>
        """.trimIndent().toByteArray()

        assertNull(extractor.extract(sourceOf(xml)))
    }

    @Test
    fun claimsFb2ExtensionOnly() {
        assertEquals(setOf("fb2"), extractor.extensions)
        assertEquals(false, extractor.fallback)
    }
}
