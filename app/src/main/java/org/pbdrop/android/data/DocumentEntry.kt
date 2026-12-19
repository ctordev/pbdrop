package org.pbdrop.android.data

/** A child document inside a shared folder tree. */
data class DocumentEntry(
    val docId: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
) {
    companion object {
        /** Returned when the provider does not report a size. */
        const val UNKNOWN_SIZE = -1L
    }
}