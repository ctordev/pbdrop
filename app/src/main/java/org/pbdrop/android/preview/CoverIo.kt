package org.pbdrop.android.preview

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Shared byte-reading helpers for cover extractors. */
object CoverIo {

    /** Reads at most [limit] bytes from [stream]; null when the limit is hit. */
    fun readCapped(stream: InputStream, limit: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            if (out.size() + read > limit) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    /**
     * Reads a [length]-byte window at [offset]. Near EOF the window is
     * truncated and the caller's size check catches it; null only for invalid
     * arguments or an unopenable stream.
     */
    fun readAt(source: CoverSource, offset: Long, length: Long): ByteArray? {
        if (offset < 0 || length <= 0) return null
        val stream = source.open() ?: return null
        stream.use { input ->
            var skipped = 0L
            while (skipped < offset) {
                val step = input.skip(offset - skipped)
                if (step <= 0) {
                    // skip() may refuse progress on some streams; fall back to reading.
                    val buf = ByteArray(8192)
                    val want = minOf(buf.size.toLong(), offset - skipped)
                    val read = readFully(input, buf, want)
                    if (read <= 0) return null
                    skipped += read
                } else {
                    skipped += step
                }
            }
            return readWindow(input, length)
        }
    }

    /**
     * Reads up to [length] bytes, stopping early at EOF. Unlike
     * [readCapped] this never fails on short reads: it is for fixed windows
     * inside a larger document (headers, record slices), where the stream
     * simply continues past the window.
     */
    private fun readWindow(stream: InputStream, length: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var remaining = length
        while (remaining > 0) {
            val want = minOf(buffer.size.toLong(), remaining).toInt()
            val read = stream.read(buffer, 0, want)
            if (read <= 0) break
            out.write(buffer, 0, read)
            remaining -= read
        }
        return out.toByteArray()
    }

    /** Reads up to [count] bytes, blocking until [count] or EOF. */
    private fun readFully(stream: InputStream, buffer: ByteArray, count: Long): Long {
        var total = 0L
        while (total < count) {
            val read = stream.read(buffer, total.toInt(), (count - total).toInt())
            if (read <= 0) break
            total += read
        }
        return total
    }
}