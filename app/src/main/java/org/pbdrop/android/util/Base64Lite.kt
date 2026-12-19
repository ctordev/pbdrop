package org.pbdrop.android.util

import java.io.ByteArrayOutputStream

/**
 * Minimal Base64 decoder for the standard alphabet (A-Z, a-z, 0-9, '+', '/').
 *
 * Used to decode image payloads embedded in FB2 documents. Whitespace
 * (space, tab, CR, LF) is ignored anywhere in the input and trailing '='
 * padding is optional. Malformed input (illegal characters, malformed length,
 * data following padding) yields null instead of throwing, so callers can
 * treat the payload as "no usable cover".
 */
object Base64Lite {

    private const val INVALID = -1

    // Reverse lookup table for the standard alphabet; entries outside the
    // alphabet (and any code point >= 128) stay marked invalid.
    private val VALUES = IntArray(128) { INVALID }.also { table ->
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
            .forEachIndexed { i, c -> table[c.code] = i }
    }

    /** Decodes [input]; returns null when the input is not well-formed Base64. */
    fun decode(input: String): ByteArray? {
        // Reject absurd inputs before allocating: the decoded size can never
        // exceed three quarters of the input length.
        if (input.length > MAX_INPUT_LENGTH) return null
        val out = ByteArrayOutputStream(input.length / 4 * 3 + 3)
        var accumulator = 0
        var bits = 0
        var afterPadding = false
        for (ch in input) {
            when {
                ch == '=' -> afterPadding = true
                ch == '\n' || ch == '\r' || ch == ' ' || ch == '\t' -> Unit
                else -> {
                    if (afterPadding) return null
                    val value = if (ch.code < 128) VALUES[ch.code] else INVALID
                    if (value == INVALID) return null
                    accumulator = (accumulator shl 6) or value
                    bits += 6
                    if (bits >= 8) {
                        bits -= 8
                        out.write((accumulator shr bits) and 0xFF)
                    }
                }
            }
        }
        // Leftover bits must form a valid partial group: at most one digit's
        // worth (a lone digit is a malformed length) and any surplus must be
        // zero bits, as a canonical encoder would have produced.
        if (bits > 4) return null
        if (bits != 0 && (accumulator and ((1 shl bits) - 1)) != 0) return null
        return out.toByteArray()
    }

    /** Inputs longer than this are refused up front; 24 MB of Base64 decodes to 18 MB. */
    private const val MAX_INPUT_LENGTH = 24 * 1024 * 1024
}
