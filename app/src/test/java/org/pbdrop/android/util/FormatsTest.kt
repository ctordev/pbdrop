package org.pbdrop.android.util

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatsTest {

    @Test
    fun formatsBytes() {
        assertEquals("0 B", Formats.size(0))
        assertEquals("512 B", Formats.size(512))
    }

    @Test
    fun formatsKilobytes() {
        assertEquals("1.5 KB", Formats.size(1536))
    }

    @Test
    fun formatsMegabytes() {
        assertEquals("2.0 MB", Formats.size(2L * 1024 * 1024))
    }

    @Test
    fun unknownSize() {
        assertEquals("?", Formats.size(-1))
    }
}