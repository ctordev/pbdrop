package org.pbdrop.android.preview.mobi

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.pbdrop.android.preview.CoverSource

/**
 * Unit tests for [MobiCoverExtractor], building synthetic PDB/MOBI files in
 * memory. All offsets follow the real format: the PDB record count is the
 * u16 at offset 76, the record offset table starts at 78 (8 bytes per
 * record), and record 0 holds the MOBI header ("MOBI" magic at +16, header
 * length at +20, first-image index at +108, EXTH flags at +128) with the
 * EXTH block starting at +16+headerLength.
 */
class MobiCoverExtractorTest {

    private val extractor = MobiCoverExtractor()

    private fun sourceOf(bytes: ByteArray): CoverSource = object : CoverSource {
        override val sizeBytes: Long = bytes.size.toLong()

        override fun open(): InputStream = ByteArrayInputStream(bytes)
    }

    // --- Synthetic PDB layout constants (byte offsets from the file start) ---

    /** Fixed PDB header size; the u16 record count sits at its end. */
    private val pdbHeaderSize = 78

    /** Offset of the u16 record count within the PDB header. */
    private val recordCountOffset = 76

    /** Offset where the record offset table starts, right after the header. */
    private val recordTableOffset = 78

    /** Bytes per record table entry: u32 offset + u32 attributes/unique id. */
    private val recordEntrySize = 8

    // --- Record 0 / MOBI header constants (offsets from the start of record 0) ---

    /** Offset of the "MOBI" magic within record 0. */
    private val mobiMagicOffset = 16

    /** Offset of the u32 MOBI header length within record 0. */
    private val mobiHeaderLengthOffset = 20

    /** Value written at record0+20; the EXTH block starts at +16+this. */
    private val mobiHeaderLength = 232

    /** Offset of the u32 first-image record index within record 0. */
    private val firstImageIndexOffset = 108

    /** Offset of the u32 EXTH flags within record 0. */
    private val exthFlagsOffset = 128

    /** EXTH flag bit meaning "an EXTH block follows the MOBI header". */
    private val exthFlagPresent = 0x40

    /** EXTH record type 201: cover image offset (delta from first image). */
    private val exthTypeCoverOffset = 201

    /** EXTH record type 202: thumbnail image offset (delta from first image). */
    private val exthTypeThumbOffset = 202

    /** The u32 sentinel (0xFFFFFFFF) meaning "no such record". */
    private val absentU32 = 0xFFFFFFFFL

    // --- Byte-writing helpers ---

    private fun putU16Be(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = ((value shr 8) and 0xFF).toByte()
        bytes[offset + 1] = (value and 0xFF).toByte()
    }

    private fun putU32Be(bytes: ByteArray, offset: Int, value: Long) {
        bytes[offset] = ((value shr 24) and 0xFF).toByte()
        bytes[offset + 1] = ((value shr 16) and 0xFF).toByte()
        bytes[offset + 2] = ((value shr 8) and 0xFF).toByte()
        bytes[offset + 3] = (value and 0xFF).toByte()
    }

    private fun writeU32Be(out: ByteArrayOutputStream, value: Long) {
        out.write(((value shr 24) and 0xFF).toInt())
        out.write(((value shr 16) and 0xFF).toInt())
        out.write(((value shr 8) and 0xFF).toInt())
        out.write((value and 0xFF).toInt())
    }

    private fun putAscii(bytes: ByteArray, offset: Int, text: String) {
        text.toByteArray().copyInto(bytes, offset)
    }

    /**
     * Assembles a synthetic PDB file: [78-byte header with the u16 record
     * count at offset 76][record offset table at 78, 8 bytes per record]
     * [the records concatenated, the last one running to end of file].
     */
    private fun buildPdb(records: List<ByteArray>): ByteArray {
        val tableLength = records.size * recordEntrySize
        val header = ByteArray(pdbHeaderSize)
        putU16Be(header, recordCountOffset, records.size)

        val out = ByteArrayOutputStream()
        out.write(header)
        var cursor = pdbHeaderSize + tableLength
        records.forEach { record ->
            // Table entry: u32 offset of the record, then 4 filler bytes.
            writeU32Be(out, cursor.toLong())
            writeU32Be(out, 0)
            cursor += record.size
        }
        records.forEach { out.write(it) }
        return out.toByteArray()
    }

    /**
     * Builds record 0: 16 dummy PalmDOC bytes, "MOBI" magic at +16, u32
     * mobiHeaderLength at +20, u32 firstImageIndex at +108, u32 exthFlags
     * at +128 and, when [exth] is non-null, the EXTH block at
     * +16+mobiHeaderLength.
     */
    private fun buildRecord0(firstImageIndex: Int, exth: ByteArray?): ByteArray {
        val exthOffset = mobiMagicOffset + mobiHeaderLength
        val record0 = ByteArray(exthOffset + (exth?.size ?: 0))
        putAscii(record0, mobiMagicOffset, "MOBI")
        putU32Be(record0, mobiHeaderLengthOffset, mobiHeaderLength.toLong())
        putU32Be(record0, firstImageIndexOffset, firstImageIndex.toLong())
        putU32Be(record0, exthFlagsOffset, if (exth != null) exthFlagPresent.toLong() else 0L)
        exth?.copyInto(record0, exthOffset)
        return record0
    }

    /**
     * Builds an EXTH block with one record per (type, value) pair: "EXTH"
     * magic, u32 total length (including the 12-byte header), u32 record
     * count, then per record (u32 type, u32 length = 12, u32 value).
     */
    private fun exthBlock(vararg records: Pair<Int, Long>): ByteArray {
        val body = ByteArrayOutputStream()
        records.forEach { (type, value) ->
            writeU32Be(body, type.toLong())
            writeU32Be(body, 12) // record length: 8 header bytes + 4 payload bytes
            writeU32Be(body, value)
        }
        val bodyBytes = body.toByteArray()
        val out = ByteArrayOutputStream()
        out.write("EXTH".toByteArray())
        writeU32Be(out, (12 + bodyBytes.size).toLong())
        writeU32Be(out, records.size.toLong())
        out.write(bodyBytes)
        return out.toByteArray()
    }

    /** A minimal JPEG payload tagged so tests can tell records apart. */
    private fun jpeg(tag: String): ByteArray =
        byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()) + tag.toByteArray()

    /** A minimal PNG payload tagged so tests can tell records apart. */
    private fun png(tag: String): ByteArray =
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + tag.toByteArray()

    @Test
    fun extractsCoverFromExthType201PreferringItOver202() {
        val thumbnail = jpeg("THUMB")
        val cover = jpeg("COVER")
        val pdb = buildPdb(
            listOf(
                buildRecord0(
                    firstImageIndex = 1,
                    exth = exthBlock(exthTypeCoverOffset to 1L, exthTypeThumbOffset to 0L),
                ),
                thumbnail, // record 1: the thumbnail (202 points here)
                cover, // record 2: the cover (201 points here)
            )
        )

        val result = extractor.extract(sourceOf(pdb))

        assertEquals("image/jpeg", result?.mimeType)
        assertArrayEquals(cover, result?.bytes)
    }

    @Test
    fun usesThumbOffsetWhenCoverOffsetAbsent() {
        val filler = "a plain non-image record".toByteArray()
        val cover = jpeg("COVER")
        // Only type 202 present; the cover record is firstImageIndex(1) + 1.
        val onlyThumb = buildPdb(
            listOf(
                buildRecord0(1, exth = exthBlock(exthTypeThumbOffset to 1L)),
                filler, // record 1
                cover, // record 2
            )
        )
        // Type 201 present but carrying the 0xFFFFFFFF "absent" sentinel.
        val sentinel = buildPdb(
            listOf(
                buildRecord0(
                    1,
                    exth = exthBlock(exthTypeCoverOffset to absentU32, exthTypeThumbOffset to 1L),
                ),
                filler, // record 1
                cover, // record 2
            )
        )

        assertEquals("image/jpeg", extractor.extract(sourceOf(onlyThumb))?.mimeType)
        assertArrayEquals(cover, extractor.extract(sourceOf(sentinel))?.bytes)
    }

    @Test
    fun fallsBackToFirstImageRecordWithoutExth() {
        val cover = jpeg("COVER")
        val pdb = buildPdb(
            listOf(
                buildRecord0(firstImageIndex = 1, exth = null), // EXTH flag bit clear
                cover, // record 1: the first image record
            )
        )

        val result = extractor.extract(sourceOf(pdb))

        assertEquals("image/jpeg", result?.mimeType)
        assertArrayEquals(cover, result?.bytes)
    }

    @Test
    fun returnsNullWhenExthPointsToNonImageRecord() {
        val notAnImage = "this record holds no image magic".toByteArray()
        val pdb = buildPdb(
            listOf(
                buildRecord0(firstImageIndex = 1, exth = exthBlock(exthTypeCoverOffset to 0L)),
                notAnImage, // record 1
            )
        )

        assertNull(extractor.extract(sourceOf(pdb)))
    }

    @Test
    fun detectsPngCoverMimeType() {
        val cover = png("COVER")
        val pdb = buildPdb(
            listOf(
                buildRecord0(firstImageIndex = 1, exth = exthBlock(exthTypeCoverOffset to 0L)),
                cover, // record 1
            )
        )

        val result = extractor.extract(sourceOf(pdb))

        assertEquals("image/png", result?.mimeType)
        assertArrayEquals(cover, result?.bytes)
    }

    @Test
    fun returnsNullForCorruptOrTruncatedFiles() {
        val cover = jpeg("COVER")

        // No records at all: record count zero.
        assertNull(extractor.extract(sourceOf(buildPdb(emptyList()))))

        val good = buildPdb(listOf(buildRecord0(firstImageIndex = 1, exth = null), cover))

        // Offsets must not decrease: record 1 placed before record 0.
        val decreasing = good.copyOf()
        putU32Be(decreasing, recordTableOffset + recordEntrySize, 0)
        assertNull(extractor.extract(sourceOf(decreasing)))

        // Offsets must stay inside the file: record 1 offset past end of file.
        val pastEndOfFile = good.copyOf()
        putU32Be(pastEndOfFile, recordTableOffset + recordEntrySize, absentU32)
        assertNull(extractor.extract(sourceOf(pastEndOfFile)))

        // Truncated file: the record table does not fit any more.
        val truncatedTable = good.copyOfRange(0, recordTableOffset + 4)
        assertNull(extractor.extract(sourceOf(truncatedTable)))

        // Record count larger than the bytes present: the table cannot fit.
        val inflatedCount = good.copyOf()
        putU16Be(inflatedCount, recordCountOffset, 1000)
        assertNull(extractor.extract(sourceOf(inflatedCount)))

        // Missing "MOBI" magic in record 0.
        val brokenRecord0 = buildRecord0(firstImageIndex = 1, exth = null)
        brokenRecord0[mobiMagicOffset] = 'X'.code.toByte()
        assertNull(extractor.extract(sourceOf(buildPdb(listOf(brokenRecord0, cover)))))
    }

    @Test
    fun returnsNullWhenExthLengthFieldIsBogus() {
        val cover = jpeg("COVER")
        // EXTH header claiming a 2 MB block: beyond the extractor's 1 MB cap,
        // so the length field is rejected even though record 1 is a good image.
        val bogusExth = ByteArray(24)
        putAscii(bogusExth, 0, "EXTH")
        putU32Be(bogusExth, 4, 2L * 1024 * 1024) // claimed total length
        putU32Be(bogusExth, 8, 1) // claimed record count
        putU32Be(bogusExth, 12, exthTypeCoverOffset.toLong())
        putU32Be(bogusExth, 16, 12) // record length: 8 header + 4 payload bytes
        putU32Be(bogusExth, 20, 0) // cover offset delta
        val bogusLength = buildPdb(listOf(buildRecord0(1, bogusExth), cover))
        assertNull(extractor.extract(sourceOf(bogusLength)))

        // A total length below the 12-byte minimum header is also unusable.
        val tinyExth = bogusExth.copyOf()
        putU32Be(tinyExth, 4, 4)
        val tinyLength = buildPdb(listOf(buildRecord0(1, tinyExth), cover))
        assertNull(extractor.extract(sourceOf(tinyLength)))
    }

    @Test
    fun returnsNullWhenExthFlagSetButBlockMissing() {
        val cover = jpeg("COVER")
        val record0 = buildRecord0(firstImageIndex = 1, exth = null)
        // Claim an EXTH block (flag bit set) without one: the bytes at
        // +16+mobiHeaderLength are zeros, not the "EXTH" magic.
        putU32Be(record0, exthFlagsOffset, exthFlagPresent.toLong())
        val pdb = buildPdb(listOf(record0, cover))

        assertNull(extractor.extract(sourceOf(pdb)))
    }

    @Test
    fun returnsNullWhenMobiHeaderLengthIsImplausible() {
        val cover = jpeg("COVER")
        val record0 = buildRecord0(firstImageIndex = 1, exth = exthBlock(exthTypeCoverOffset to 0L))
        // Patch the header length to 100 KB: the EXTH block would start
        // outside any plausible MOBI header window.
        putU32Be(record0, mobiHeaderLengthOffset, 100_000)
        val pdb = buildPdb(listOf(record0, cover))

        assertNull(extractor.extract(sourceOf(pdb)))
    }

    @Test
    fun returnsNullWhenFileHasNoImageRecords() {
        // firstImageIndex = 0xFFFFFFFF: the file carries no image records.
        val pdb = buildPdb(listOf(buildRecord0(firstImageIndex = absentU32.toInt(), exth = null)))

        assertNull(extractor.extract(sourceOf(pdb)))
    }

    @Test
    fun returnsNullForGarbageInput() {
        assertNull(extractor.extract(sourceOf("this is not a PDB file".toByteArray())))
    }

    @Test
    fun claimsMobiFamilyExtensionsOnly() {
        assertEquals(setOf("mobi", "prc", "azw", "azw3"), extractor.extensions)
        assertFalse(extractor.fallback)
    }
}
