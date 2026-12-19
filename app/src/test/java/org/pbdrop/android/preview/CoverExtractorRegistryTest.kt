package org.pbdrop.android.preview

import java.io.ByteArrayInputStream
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoverExtractorRegistryTest {

    private fun source(bytes: ByteArray = byteArrayOf(1)): CoverSource =
        object : CoverSource {
            override val sizeBytes: Long = bytes.size.toLong()
            override fun open(): InputStream = ByteArrayInputStream(bytes)
        }

    private class FakeExtractor(
        override val extensions: Set<String>,
        override val fallback: Boolean = false,
        private val result: Cover?,
        private val onCall: () -> Unit = {},
    ) : CoverExtractor {
        var calls = 0

        override fun extract(source: CoverSource): Cover? {
            calls++
            onCall()
            return result
        }
    }

    @Test
    fun firstClaimingExtractorWins() {
        val first = FakeExtractor(setOf("epub"), result = Cover(byteArrayOf(9), "image/png"))
        val second = FakeExtractor(setOf("epub"), result = Cover(byteArrayOf(8), "image/jpeg"))
        val registry = CoverExtractorRegistry(listOf(first, second))

        val cover = registry.extract("book.epub", source())

        assertEquals("image/png", cover?.mimeType)
        assertEquals(1, first.calls)
        assertEquals(0, second.calls)
    }

    @Test
    fun fallingThroughToNextExtractorOnNull() {
        val empty = FakeExtractor(setOf("epub"), result = null)
        val worker = FakeExtractor(setOf("epub"), result = Cover(byteArrayOf(7), "image/png"))
        val registry = CoverExtractorRegistry(listOf(empty, worker))

        assertEquals("image/png", registry.extract("book.epub", source())?.mimeType)
    }

    @Test
    fun emptyCoverCountsAsMissing() {
        val emptyBytes = FakeExtractor(setOf("epub"), result = Cover(ByteArray(0), "image/png"))
        val worker = FakeExtractor(setOf("epub"), result = Cover(byteArrayOf(7), "image/png"))
        val registry = CoverExtractorRegistry(listOf(emptyBytes, worker))

        assertEquals("image/png", registry.extract("book.epub", source())?.mimeType)
    }

    @Test
    fun throwingExtractorDoesNotBreakTheChain() {
        val broken = FakeExtractor(setOf("epub"), result = null) { throw IllegalStateException("boom") }
        val worker = FakeExtractor(setOf("epub"), result = Cover(byteArrayOf(7), "image/png"))
        val registry = CoverExtractorRegistry(listOf(broken, worker))

        assertEquals("image/png", registry.extract("book.epub", source())?.mimeType)
    }

    @Test
    fun errorFromExtractorIsContained() {
        val broken = FakeExtractor(setOf("epub"), result = null) { throw OutOfMemoryError("fake") }
        val registry = CoverExtractorRegistry(listOf(broken))

        assertNull(registry.extract("book.epub", source()))
    }

    @Test
    fun fallbackRunsLastAndOnlyWhenOthersMiss() {
        val specific = FakeExtractor(setOf("epub"), result = null)
        val scan = FakeExtractor(emptySet(), fallback = true, result = Cover(byteArrayOf(1), "image/jpeg"))
        val registry = CoverExtractorRegistry(listOf(specific, scan))

        // A claimed-but-empty extension still falls through to the scan.
        assertEquals("image/jpeg", registry.extract("book.epub", source())?.mimeType)
        assertEquals(1, specific.calls)
        assertEquals(1, scan.calls)
    }

    @Test
    fun nonMatchingExtractorIsSkipped() {
        val other = FakeExtractor(setOf("mobi"), result = Cover(byteArrayOf(1), "image/jpeg"))
        val registry = CoverExtractorRegistry(listOf(other))

        assertNull(registry.extract("book.epub", source()))
        assertEquals(0, other.calls)
    }
}