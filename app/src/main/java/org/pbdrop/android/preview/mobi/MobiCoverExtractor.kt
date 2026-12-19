package org.pbdrop.android.preview.mobi

import org.pbdrop.android.preview.Cover
import org.pbdrop.android.preview.CoverExtractor
import org.pbdrop.android.preview.CoverIo
import org.pbdrop.android.preview.CoverSource
import org.pbdrop.android.preview.ImageSniffer

/**
 * Cover extraction for the MOBI family: MOBI, PRC, AZW and AZW3 (KF8).
 * All four are Palm Database (PDB) containers whose record 0 carries a
 * PalmDOC header, a MOBI header and, usually, an EXTH metadata block.
 *
 * Layout (all integers big-endian):
 *
 *  - Bytes 0..77: the fixed PDB header. The u16 record count sits at
 *    offset 76, directly before the record table (offset 60 holds the
 *    four-byte database type, e.g. "BOOK", not the count).
 *  - Offset 78: the record offset table, eight bytes per record (u32
 *    offset followed by u32 attributes/unique id). Record i spans
 *    [offset_i, offset_i+1); the last record runs to end of file.
 *  - Record 0: 16 PalmDOC bytes, then the MOBI header: "MOBI" magic at
 *    record0+16, u32 header length at +20 (capped at 64 KB), u32
 *    first-image record index at +108, u32 EXTH flags at +128 (bit 0x40
 *    = EXTH block present).
 *  - With the flag set, the EXTH block starts at record0 + 16 + header
 *    length: "EXTH" magic, u32 total length, u32 record count, then
 *    records of (u32 type, u32 length including those 8 bytes, payload).
 *
 * The cover lives in an image record counted from the MOBI header's
 * first-image index: EXTH type 201 (CoverOffset) gives the delta to the
 * cover record, type 202 (ThumbOffset) the thumbnail, and the u32 value
 * 0xFFFFFFFF means absent. This mirrors how calibre (format_docs/pdb/
 * mobi.txt) and Apache Tika's MobiParser locate MOBI covers: the cover
 * record is firstImageIndex + coverOffset, preferring 201 over 202 and
 * falling back to the record at firstImageIndex when the EXTH block
 * parses cleanly but carries neither offset.
 *
 * Stability: every length, offset and count in the file is attacker-
 * controlled, so each derived value is bounded before use (record count
 * <= 100_000, EXTH block <= 1 MB, single EXTH record payload <= 15 MB,
 * cover record <= 15 MB, and EXTH records are walked only within the
 * bytes actually read). Corrupt or truncated files yield null, never an
 * exception; an EXTH block flagged present but unusable also yields null.
 */
class MobiCoverExtractor : CoverExtractor {

    override val extensions: Set<String> = setOf("mobi", "prc", "azw", "azw3")

    override val fallback: Boolean = false

    override fun extract(source: CoverSource): Cover? {
        val fileSize = source.sizeBytes
        val offsets = readRecordOffsets(source, fileSize) ?: return null

        val record0Start = offsets[0]
        // Fixed MOBI header fields in record 0: magic at +16, header length
        // at +20, first-image index at +108, EXTH flags at +128.
        val fixed = CoverIo.readAt(source, record0Start, FIXED_HEADER_WINDOW.toLong()) ?: return null
        if (fixed.size < FIXED_HEADER_REQUIRED) return null
        if (!startsWith(fixed, MOBI_MAGIC, MOBI_MAGIC_OFFSET)) return null

        val firstImageIndex = readU32(fixed, FIRST_IMAGE_INDEX_OFFSET)
        // Without a base image record there is no cover to find.
        if (firstImageIndex == ABSENT_U32 || firstImageIndex >= offsets.size) return null

        // EXTH types 201/202 give the delta from firstImageIndex to the
        // cover (or thumbnail) record. A block that parses cleanly but
        // carries neither offset falls back to the first image record;
        // an unusable block means the file is inconsistent, so yield null.
        var exthCoverDelta: Long? = null
        if ((readU32(fixed, EXTH_FLAGS_OFFSET) and EXTH_FLAG_PRESENT) != 0L) {
            val mobiHeaderLength = readU32(fixed, MOBI_HEADER_LENGTH_OFFSET)
            if (mobiHeaderLength > MAX_MOBI_HEADER_LENGTH) return null
            val exthStart = record0Start + MOBI_MAGIC_OFFSET + mobiHeaderLength
            val record0End = when {
                offsets.size >= 2 -> offsets[1]
                fileSize >= 0 -> fileSize
                else -> Long.MAX_VALUE
            }
            when (val exth = parseExthBlock(source, exthStart, record0End, fileSize)) {
                is ExthResult.Offset -> exthCoverDelta = exth.delta
                ExthResult.Corrupt -> return null
                ExthResult.None -> Unit
            }
        }

        val coverIndex = firstImageIndex + (exthCoverDelta ?: 0L)
        if (coverIndex >= offsets.size) return null
        return readImageRecord(source, offsets, coverIndex.toInt(), fileSize)
    }

    /**
     * Reads the PDB header and the record offset table and returns the
     * per-record offsets, validated: count in a sane range, the table fits
     * in the bytes read and in the file, offsets non-decreasing and within
     * [0, fileSize]. A table pointing backwards or past EOF yields null.
     */
    private fun readRecordOffsets(source: CoverSource, fileSize: Long): LongArray? {
        val header = CoverIo.readAt(source, 0, PDB_HEADER_SIZE.toLong()) ?: return null
        if (header.size < PDB_HEADER_SIZE) return null
        val recordCount = readU16(header, RECORD_COUNT_OFFSET)
        if (recordCount < 1 || recordCount > MAX_RECORD_COUNT) return null
        val count = recordCount.toInt()

        val tableLength = recordCount * RECORD_ENTRY_SIZE
        if (fileSize >= 0 && PDB_HEADER_SIZE + tableLength > fileSize) return null
        val table = CoverIo.readAt(source, PDB_HEADER_SIZE.toLong(), tableLength) ?: return null
        if (table.size < tableLength) return null

        val offsets = LongArray(count)
        var previous = PDB_HEADER_SIZE.toLong()
        for (i in 0 until count) {
            val offset = readU32(table, i * RECORD_ENTRY_SIZE)
            if (offset < previous) return null
            if (fileSize >= 0 && offset > fileSize) return null
            previous = offset
            offsets[i] = offset
        }
        return offsets
    }

    /**
     * Parses the EXTH block at [exthStart] (kept inside record 0, which
     * ends at [record0End]). The declared total length is never trusted:
     * records are walked only within the bytes actually read, and a single
     * record payload is capped at [MAX_COVER_BYTES].
     */
    private fun parseExthBlock(
        source: CoverSource,
        exthStart: Long,
        record0End: Long,
        fileSize: Long,
    ): ExthResult {
        if (exthStart < 0) return ExthResult.Corrupt
        if (fileSize >= 0 && exthStart + EXTH_HEADER_MIN_SIZE > fileSize) return ExthResult.Corrupt
        val available = record0End - exthStart
        if (available < EXTH_HEADER_MIN_SIZE) return ExthResult.Corrupt

        val header = CoverIo.readAt(source, exthStart, EXTH_HEADER_MIN_SIZE.toLong()) ?: return ExthResult.Corrupt
        if (header.size < EXTH_HEADER_MIN_SIZE) return ExthResult.Corrupt
        if (!startsWith(header, EXTH_MAGIC, 0)) return ExthResult.Corrupt

        val totalLength = readU32(header, EXTH_TOTAL_LENGTH_OFFSET)
        val recordCount = readU32(header, EXTH_RECORD_COUNT_OFFSET)
        if (totalLength < EXTH_HEADER_MIN_SIZE || totalLength > MAX_EXTH_HEADER_BYTES) return ExthResult.Corrupt
        if (recordCount > MAX_EXTH_RECORDS) return ExthResult.Corrupt

        val window = CoverIo.readAt(source, exthStart, minOf(totalLength, available)) ?: return ExthResult.Corrupt
        if (window.size < EXTH_HEADER_MIN_SIZE) return ExthResult.Corrupt
        // Walk bound: the bytes we hold, never the declared length alone.
        val end = minOf(window.size.toLong(), totalLength).toInt()

        var position = EXTH_RECORDS_OFFSET
        var seen = 0
        var coverDelta: Long? = null
        var thumbDelta: Long? = null
        while (position + EXTH_RECORD_HEADER_SIZE <= end && seen < MAX_EXTH_RECORDS) {
            val type = readU32(window, position)
            val recordLength = readU32(window, position + 4)
            if (recordLength < EXTH_RECORD_HEADER_SIZE) break
            if (recordLength > MAX_COVER_BYTES) break
            if (position + recordLength > end) break
            if (recordLength >= EXTH_RECORD_HEADER_SIZE + 4) {
                val value = readU32(window, position + EXTH_RECORD_HEADER_SIZE)
                if (value != ABSENT_U32) {
                    when (type) {
                        EXTH_TYPE_COVER_OFFSET -> if (coverDelta == null) coverDelta = value
                        EXTH_TYPE_THUMB_OFFSET -> if (thumbDelta == null) thumbDelta = value
                    }
                }
            }
            position += recordLength.toInt()
            seen++
        }
        return coverDelta?.let { ExthResult.Offset(it) }
            ?: thumbDelta?.let { ExthResult.Offset(it) }
            ?: ExthResult.None
    }

    /**
     * Reads record [index] and wraps it as a [Cover] when its bytes start
     * with a known image magic; null otherwise (including records that are
     * empty or implausibly large for a cover).
     */
    private fun readImageRecord(
        source: CoverSource,
        offsets: LongArray,
        index: Int,
        fileSize: Long,
    ): Cover? {
        val start = offsets[index]
        val length = when {
            index + 1 < offsets.size -> offsets[index + 1] - start
            fileSize >= 0 -> fileSize - start
            // Unknown file size: read the tail record up to the cover cap.
            else -> MAX_COVER_BYTES
        }
        if (length <= 0 || length > MAX_COVER_BYTES) return null
        val bytes = CoverIo.readAt(source, start, length) ?: return null
        if (bytes.isEmpty()) return null
        val mimeType = ImageSniffer.mimeFromMagic(bytes) ?: return null
        return Cover(bytes, mimeType)
    }

    private fun readU16(bytes: ByteArray, offset: Int): Long {
        val high = bytes[offset].toInt() and 0xFF
        val low = bytes[offset + 1].toInt() and 0xFF
        return ((high shl 8) or low).toLong()
    }

    private fun readU32(bytes: ByteArray, offset: Int): Long {
        var value = 0L
        for (i in 0 until 4) {
            value = (value shl 8) or (bytes[offset + i].toInt() and 0xFF).toLong()
        }
        return value
    }

    private fun startsWith(bytes: ByteArray, magic: ByteArray, at: Int): Boolean {
        if (bytes.size < at + magic.size) return false
        for (i in magic.indices) {
            if (bytes[at + i] != magic[i]) return false
        }
        return true
    }

    /** Outcome of parsing an EXTH block. */
    private sealed interface ExthResult {
        /** Types 201/202 carried a usable record offset. */
        data class Offset(val delta: Long) : ExthResult

        /** The block parsed cleanly but carries neither offset; fall back. */
        object None : ExthResult

        /** The block is missing, truncated or inconsistent; yield null. */
        object Corrupt : ExthResult
    }

    companion object {
        /** Refuse implausibly large "covers" so a corrupt file cannot exhaust memory. */
        const val MAX_COVER_BYTES = 15L * 1024 * 1024

        // Fixed PDB header.
        private const val PDB_HEADER_SIZE = 78
        private const val RECORD_COUNT_OFFSET = 76
        private const val RECORD_ENTRY_SIZE = 8

        /** Sanity cap; the u16 field cannot exceed 65_535 anyway. */
        private const val MAX_RECORD_COUNT = 100_000

        // MOBI header inside record 0 (offsets from the start of record 0).
        private val MOBI_MAGIC = "MOBI".toByteArray()
        private const val MOBI_MAGIC_OFFSET = 16
        private const val MOBI_HEADER_LENGTH_OFFSET = 20
        private const val FIRST_IMAGE_INDEX_OFFSET = 108
        private const val EXTH_FLAGS_OFFSET = 128
        private const val EXTH_FLAG_PRESENT = 0x40L

        /** Real MOBI headers are 228..264 bytes; anything larger is corrupt. */
        private const val MAX_MOBI_HEADER_LENGTH = 64 * 1024L

        // Window over the fixed record-0 fields: the last field read ends at
        // offset 132 (EXTH flags at 128..132); read a little extra for slack.
        private const val FIXED_HEADER_WINDOW = 160
        private const val FIXED_HEADER_REQUIRED = 132

        // EXTH header.
        private val EXTH_MAGIC = "EXTH".toByteArray()
        private const val EXTH_HEADER_MIN_SIZE = 12
        private const val EXTH_TOTAL_LENGTH_OFFSET = 4
        private const val EXTH_RECORD_COUNT_OFFSET = 8
        private const val EXTH_RECORDS_OFFSET = 12
        private const val EXTH_RECORD_HEADER_SIZE = 8
        private const val EXTH_TYPE_COVER_OFFSET = 201L
        private const val EXTH_TYPE_THUMB_OFFSET = 202L

        /** Upper bound for the EXTH window we are willing to read. */
        private const val MAX_EXTH_HEADER_BYTES = 1024 * 1024L
        private const val MAX_EXTH_RECORDS = 10_000

        /** The u32 sentinel (0xFFFFFFFF) meaning "field absent". */
        private const val ABSENT_U32 = 0xFFFFFFFFL
    }
}
