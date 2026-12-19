package org.pbdrop.android.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Base64LiteTest {

    /** Reference encoder used only to build test inputs. */
    private fun encode(bytes: ByteArray): String =
        java.util.Base64.getEncoder().encodeToString(bytes)

    @Test
    fun decodesRfc4648Vectors() {
        assertArrayEquals(ByteArray(0), Base64Lite.decode("")!!)
        assertArrayEquals(byteArrayOf('f'.code.toByte()), Base64Lite.decode("Zg==")!!)
        assertArrayEquals(
            byteArrayOf('f'.code.toByte(), 'o'.code.toByte()),
            Base64Lite.decode("Zm8=")!!,
        )
        assertArrayEquals(
            byteArrayOf('f'.code.toByte(), 'o'.code.toByte(), 'o'.code.toByte()),
            Base64Lite.decode("Zm9v")!!,
        )
        assertArrayEquals(byteArrayOf(0, 0, 0), Base64Lite.decode("AAAA")!!)
        assertArrayEquals(byteArrayOf(-1, -1, -1), Base64Lite.decode("////")!!)
    }

    @Test
    fun roundTripsVariousLengths() {
        for (size in 0..32) {
            val bytes = ByteArray(size) { (it * 37 + 11).toByte() }
            assertArrayEquals(bytes, Base64Lite.decode(encode(bytes))!!)
        }
    }

    @Test
    fun roundTripsAllByteValues() {
        val bytes = ByteArray(256) { it.toByte() }
        assertArrayEquals(bytes, Base64Lite.decode(encode(bytes))!!)
    }

    @Test
    fun rejectsIllegalCharacters() {
        assertNull(Base64Lite.decode("!!!"))
        assertNull(Base64Lite.decode("Zm9v@"))
        assertNull(Base64Lite.decode("hello world!"))
    }

    @Test
    fun rejectsDataAfterPadding() {
        assertNull(Base64Lite.decode("Zg=x"))
        assertNull(Base64Lite.decode("Zg==Zg==Q"))
    }

    @Test
    fun rejectsMalformedLength() {
        assertNull(Base64Lite.decode("Q"))
        assertNull(Base64Lite.decode("Zm9vQ"))
    }

    @Test
    fun ignoresEmbeddedWhitespace() {
        val expected = byteArrayOf('f'.code.toByte(), 'o'.code.toByte(), 'o'.code.toByte(), 'b'.code.toByte(), 'a'.code.toByte(), 'r'.code.toByte())
        assertArrayEquals(expected, Base64Lite.decode("Zm9v\nYm\tFy\r\n")!!)
        assertArrayEquals(expected, Base64Lite.decode(" Zm9v YmFy \n")!!)
    }

    @Test
    fun acceptsInputWithoutPadding() {
        // Unpadded forms of the same payloads: one leftover byte and two.
        assertArrayEquals(byteArrayOf('f'.code.toByte()), Base64Lite.decode("Zg")!!)
        assertArrayEquals(byteArrayOf('f'.code.toByte(), 'o'.code.toByte()), Base64Lite.decode("Zm8")!!)
        assertArrayEquals(byteArrayOf(0x41, 0x04), Base64Lite.decode("QQQ")!!)
    }
}
