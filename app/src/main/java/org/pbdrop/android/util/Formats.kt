package org.pbdrop.android.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Human-readable file sizes and dates. */
object Formats {

    private val dateFormatter = SimpleDateFormat("dd.MM.yyyy", Locale.US)

    fun size(bytes: Long): String = when {
        bytes < 0 -> "?"
        bytes < 1024 -> "$bytes B"
        bytes < 1024L * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 ->
            String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        else ->
            String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    }

    /** Short calendar date for listing rows; empty when unknown. */
    fun date(epochMillis: Long): String =
        if (epochMillis < 0) "" else dateFormatter.format(Date(epochMillis))
}