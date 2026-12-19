package org.pbdrop.android.preview.scan

import java.io.ByteArrayOutputStream
import java.io.InputStream
import org.pbdrop.android.preview.Cover
import org.pbdrop.android.preview.CoverExtractor
import org.pbdrop.android.preview.CoverIo
import org.pbdrop.android.preview.CoverSource
import org.pbdrop.android.preview.ImageSniffer

/**
 * Last-resort cover extraction by signature scanning.
 *
 * For formats without a usable container structure (PDF, DJVU, stray
 * binaries) this extractor scans the document for embedded raster images
 * (JPEG and PNG) and keeps the largest plausible candidate.
 *
 * The result is best-effort by design:
 *  - a PDF cover page is often vector-only and will yield nothing;
 *  - only the first [SCAN_LIMIT] bytes are scanned, so images embedded deep
 *    inside very large documents are missed. The cap exists to keep scanning
 *    bounded in time and memory no matter how large the file is; files
 *    above the cap are still scanned from the head, chunk by chunk.
 *
 * Candidates are collected non-overlapping: after one is accepted, scanning
 * resumes immediately after it. Every walk is bounded and always makes
 * progress:
 *  - the JPEG EOI search stops [MAX_JPEG_SCAN_BYTES] past the start-of-image
 *    marker, so a stray FF D8 FF cannot trigger an unbounded search;
 *  - a malformed PNG chunk walk (truncated header, negative or oversized
 *    length, non-printable chunk type, or EOF before IEND) discards only
 *    that candidate; the scan continues from the next byte, so other images
 *    elsewhere in the document are still found.
 */
class ImageScanCoverExtractor : CoverExtractor {

    override val extensions: Set<String> = emptySet()

    override val fallback: Boolean = true

    override fun extract(source: CoverSource): Cover? {
        val data = readScanWindow(source) ?: return null
        val candidate = largestCandidate(data) ?: return null
        val mimeType = ImageSniffer.mimeFromMagic(candidate) ?: return null
        return Cover(candidate, mimeType)
    }

    /**
     * Returns the bytes to scan: the whole document when it fits within
     * [SCAN_LIMIT], otherwise the first [SCAN_LIMIT] bytes read in chunks.
     */
    private fun readScanWindow(source: CoverSource): ByteArray? {
        val stream = source.open() ?: return null
        stream.use { input ->
            val whole = CoverIo.readCapped(input, SCAN_LIMIT)
            if (whole != null) return whole
        }
        // The file is larger than the cap: scan its head anyway.
        val retry = source.open() ?: return null
        retry.use { input -> return readChunkedHead(input, SCAN_LIMIT) }
    }

    /** Reads at most [limit] bytes from the head of [stream], stopping at EOF. */
    private fun readChunkedHead(stream: InputStream, limit: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(CHUNK_SIZE)
        var total = 0L
        while (total < limit) {
            val want = minOf(buffer.size.toLong(), limit - total).toInt()
            val read = stream.read(buffer, 0, want)
            if (read <= 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    /** Returns the largest JPEG/PNG candidate in [data], or null. */
    private fun largestCandidate(data: ByteArray): ByteArray? {
        var bestStart = -1
        var bestEnd = -1
        var pos = 0
        while (pos < data.size) {
            val end = when {
                matchesAt(data, pos, JPEG_SIGNATURE) -> jpegCandidateEnd(data, pos)
                matchesAt(data, pos, PNG_SIGNATURE) -> pngCandidateEnd(data, pos)
                else -> null
            }
            if (end != null) {
                if (bestStart < 0 || end - pos > bestEnd - bestStart) {
                    bestStart = pos
                    bestEnd = end
                }
                pos = end
            } else {
                pos++
            }
        }
        if (bestStart < 0) return null
        return data.copyOfRange(bestStart, bestEnd)
    }

    /**
     * Returns the index just past the first EOI marker (FF D9) at or after
     * [start], or null when the JPEG is implausibly short (under
     * [MIN_JPEG_BYTES]), has no EOI marker before the bounded search window
     * ends, or has no EOI marker before EOF.
     */
    private fun jpegCandidateEnd(data: ByteArray, start: Int): Int? {
        // Bound the search per start-of-image marker so a stray FF D8 FF in
        // garbage cannot make the scan run over the whole window.
        val windowEnd = minOf(data.size.toLong(), start.toLong() + MAX_JPEG_SCAN_BYTES).toInt()
        var i = start + JPEG_SIGNATURE.size
        while (i + 1 < windowEnd) {
            if (data[i] == 0xFF.toByte() && data[i + 1] == 0xD9.toByte()) {
                val end = i + 2
                return if (end - start >= MIN_JPEG_BYTES) end else null
            }
            i++
        }
        return null
    }

    /**
     * Walks the PNG chunks starting at the signature at [start] and returns
     * the index just past the IEND chunk's CRC, or null when the structure is
     * malformed: a chunk header truncated at EOF, a negative or oversized
     * length (over [MAX_CHUNK_BYTES] or not fitting in the remaining buffer),
     * a chunk type outside printable ASCII, or EOF before IEND. The lengths
     * are read as unsigned 32-bit values, so they can never be negative; the
     * explicit guard documents the intent.
     */
    private fun pngCandidateEnd(data: ByteArray, start: Int): Int? {
        var pos = start + PNG_SIGNATURE.size
        while (pos + 8 <= data.size) {
            if (!isPrintableAscii(data, pos + 4)) return null
            val length = readUnsignedInt(data, pos)
            val type = chunkType(data, pos + 4)
            // Chunk layout: 4-byte length + 4-byte type + data + 4-byte CRC.
            if (length < 0 || length > MAX_CHUNK_BYTES || pos + 8 + length + 4 > data.size) return null
            pos += 8 + length.toInt() + 4
            if (type == "IEND") return pos
        }
        return null
    }

    private fun matchesAt(data: ByteArray, offset: Int, signature: ByteArray): Boolean {
        if (offset + signature.size > data.size) return false
        for (i in signature.indices) {
            if (data[offset + i] != signature[i]) return false
        }
        return true
    }

    private fun readUnsignedInt(data: ByteArray, offset: Int): Long {
        var value = 0L
        for (i in 0 until 4) {
            value = (value shl 8) or (data[offset + i].toLong() and 0xFF)
        }
        return value
    }

    /** Chunk types are four printable ASCII bytes by specification. */
    private fun isPrintableAscii(data: ByteArray, offset: Int): Boolean {
        for (i in 0 until 4) {
            val b = data[offset + i].toInt() and 0xFF
            if (b < 0x20 || b > 0x7E) return false
        }
        return true
    }

    /** Chunk types are ASCII by specification; ISO-8859-1 maps bytes 1:1. */
    private fun chunkType(data: ByteArray, offset: Int): String =
        String(data, offset, 4, Charsets.ISO_8859_1)

    companion object {
        /** Scan only the head of the document; keeps huge files bounded. */
        const val SCAN_LIMIT = 16L * 1024 * 1024

        private const val CHUNK_SIZE = 64 * 1024

        /** JPEG candidates shorter than this are noise, not cover art. */
        private const val MIN_JPEG_BYTES = 1024

        /** Bound the EOI search per start-of-image marker. */
        private const val MAX_JPEG_SCAN_BYTES = 15L * 1024 * 1024

        /** Refuse absurd PNG chunk lengths so corrupt data cannot skew the walk. */
        private const val MAX_CHUNK_BYTES = 10L * 1024 * 1024

        private val JPEG_SIGNATURE = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
        private val PNG_SIGNATURE = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        )
    }
}
