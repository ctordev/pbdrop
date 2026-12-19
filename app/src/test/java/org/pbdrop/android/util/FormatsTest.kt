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

    @Test
    fun formatsDate() {
        // 2026-12-19T12:00:00Z — midday UTC keeps the result stable across
        // any reasonable test-machine timezone.
        assertEquals("19.12.2026", Formats.date(1_797_681_600_000L))
    }

    @Test
    fun unknownDate() {
        assertEquals("", Formats.date(-1))
    }
}