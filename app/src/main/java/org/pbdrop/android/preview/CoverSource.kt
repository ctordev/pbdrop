package org.pbdrop.android.preview

import java.io.InputStream

/**
 * A re-openable byte source for one shared document.
 *
 * Extractors may need several passes over the file (metadata first, image
 * later) or random access to embedded records, so the source is a factory,
 * not a single stream.
 */
interface CoverSource {

    /** Opens a fresh stream over the document; null when it cannot be read. */
    fun open(): InputStream?

    /** Total size in bytes, or -1 when the provider does not report it. */
    val sizeBytes: Long
}