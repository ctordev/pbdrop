package org.pbdrop.android.preview

/**
 * An extracted cover image: raw bytes plus the MIME type the web page should
 * render them with.
 */
data class Cover(val bytes: ByteArray, val mimeType: String) {
    companion object {
        /** Sentinel cached for files whose extraction found no cover. */
        val NO_COVER = Cover(ByteArray(0), "")

        fun isNone(cover: Cover?): Boolean = cover == null || cover === NO_COVER || cover.bytes.isEmpty()
    }
}