package org.pbdrop.android.preview.scan

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.pbdrop.android.preview.CoverSource

class ImageScanCoverExtractorTest {

    private val extractor = ImageScanCoverExtractor()

    private fun sourceOf(bytes: ByteArray): CoverSource = object : CoverSource {
        override val sizeBytes: Long = bytes.size.toLong()

        override fun open(): InputStream = ByteArrayInputStream(bytes)
    }

    private val pngSignature = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )

    /**
     * Fake JPEG: FF D8 FF signature, a payload of non-marker bytes, then the
     * FF D9 EOI marker. The scanner only checks signatures, not real JPEG
     * structure. [payloadSize] keeps the candidate above the 1024-byte floor.
     */
    private fun fakeJpeg(payloadSize: Int): ByteArray {
        val data = ByteArray(3 + payloadSize + 2)
        data[0] = 0xFF.toByte()
        data[1] = 0xD8.toByte()
        data[2] = 0xFF.toByte()
        for (i in 3 until data.size - 2) data[i] = 0x41
        data[data.size - 2] = 0xFF.toByte()
        data[data.size - 1] = 0xD9.toByte()
        return data
    }

    /** One PNG chunk: u32 big-endian length, type, data, CRC placeholder. */
    private fun chunk(type: String, payload: ByteArray): ByteArray {
        val length = payload.size
        val out = ByteArrayOutputStream()
        out.write((length ushr 24) and 0xFF)
        out.write((length ushr 16) and 0xFF)
        out.write((length ushr 8) and 0xFF)
        out.write(length and 0xFF)
        out.write(type.toByteArray(Charsets.ISO_8859_1))
        out.write(payload)
        out.write(ByteArray(4)) // The scanner does not verify CRCs.
        return out.toByteArray()
    }

    /** Fake PNG: signature + IHDR + IDAT + IEND with correct chunk lengths. */
    private fun fakePng(idatSize: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(pngSignature)
        out.write(chunk("IHDR", ByteArray(13)))
        out.write(chunk("IDAT", ByteArray(idatSize)))
        out.write(chunk("IEND", ByteArray(0)))
        return out.toByteArray()
    }

    /** Truncated PNG: valid signature, then a chunk header whose length lies. */
    private fun truncatedPng(claimedLength: Long): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(pngSignature)
        out.write(((claimedLength ushr 24) and 0xFF).toInt())
        out.write(((claimedLength ushr 16) and 0xFF).toInt())
        out.write(((claimedLength ushr 8) and 0xFF).toInt())
        out.write((claimedLength and 0xFF).toInt())
        out.write("IDAT".toByteArray(Charsets.ISO_8859_1))
        out.write(ByteArray(16))
        return out.toByteArray()
    }

    @Test
    fun keepsTheLargestCandidate() {
        val jpeg = fakeJpeg(2000) // 2005 bytes, above the JPEG floor
        val png = fakePng(8000) // clearly larger
        val cover = extractor.extract(sourceOf(jpeg + png))

        assertEquals("image/png", cover?.mimeType)
        assertArrayEquals(png, cover?.bytes)
    }

    @Test
    fun returnsNullWithoutSignatures() {
        assertNull(extractor.extract(sourceOf(ByteArray(4096) { 0x41 })))
    }

    @Test
    fun truncatedPngWithHugeChunkLengthYieldsNull() {
        // Length above the 10 MB per-chunk cap aborts the walk; nothing else
        // in the buffer, so the result is null.
        assertNull(extractor.extract(sourceOf(truncatedPng(0x7FFF_FFFFL))))
    }

    @Test
    fun truncatedPngWithChunkLongerThanBufferYieldsNull() {
        // Length below the cap but larger than what remains aborts the walk.
        assertNull(extractor.extract(sourceOf(truncatedPng(100_000L))))
    }

    @Test
    fun scanContinuesAfterTruncatedPng() {
        // Documented behaviour: a malformed PNG discards only that candidate;
        // a valid JPEG elsewhere in the buffer is still found.
        val jpeg = fakeJpeg(2000)
        val cover = extractor.extract(sourceOf(jpeg + truncatedPng(0x7FFF_FFFFL)))

        assertEquals("image/jpeg", cover?.mimeType)
        assertArrayEquals(jpeg, cover?.bytes)
    }

    @Test
    fun jpegBelowMinimumLengthIsRejected() {
        // Signature + EOI with a tiny payload: too short to be a cover.
        val tinyJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x41, 0x41,
            0xFF.toByte(), 0xD9.toByte(),
        )
        assertNull(extractor.extract(sourceOf(tinyJpeg)))
    }

    @Test
    fun pngWithNonPrintableChunkTypeYieldsNull() {
        // Chunk type bytes outside printable ASCII abort the chunk walk.
        val out = ByteArrayOutputStream()
        out.write(pngSignature)
        out.write(byteArrayOf(0, 0, 0, 0)) // chunk length 0
        out.write(byteArrayOf(0x00, 0x01, 0x02, 0x03)) // non-printable type
        out.write(ByteArray(4)) // CRC
        assertNull(extractor.extract(sourceOf(out.toByteArray())))
    }

    @Test
    fun scansHeadOfOversizedFile() {
        // Files above SCAN_LIMIT fall back to a chunked head read, so an image
        // at the start is still found even though the stream never ends early.
        val png = fakePng(64)
        val total = 17L * 1024 * 1024
        val source = object : CoverSource {
            override val sizeBytes: Long = total

            override fun open(): InputStream = headWithZeroTail(png, total)
        }

        val cover = extractor.extract(source)

        assertEquals("image/png", cover?.mimeType)
        assertArrayEquals(png, cover?.bytes)
    }

    /** Stream yielding [head] followed by zero bytes until [total] bytes produced. */
    private fun headWithZeroTail(head: ByteArray, total: Long): InputStream = object : InputStream() {
        private var produced = 0L

        override fun read(): Int =
            if (produced < total) {
                produced++
                0
            } else {
                -1
            }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            val available = total - produced
            if (available <= 0) return -1
            val count = minOf(len.toLong(), available).toInt()
            for (i in 0 until count) {
                val index = (produced + i).toInt() // produced < 17 MB, safe to narrow
                b[off + i] = if (index < head.size) head[index] else 0
            }
            produced += count
            return count
        }
    }
}
