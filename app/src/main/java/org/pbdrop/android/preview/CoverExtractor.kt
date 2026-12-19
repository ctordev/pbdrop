package org.pbdrop.android.preview

/**
 * One cover-extraction strategy, e.g. "read the EPUB package metadata" or
 * "parse the MOBI EXTH header".
 *
 * The registry tries extractors in order and keeps the first non-null result,
 * so new formats are added by dropping in a new implementation.
 */
interface CoverExtractor {

    /** Lowercase file extensions this extractor claims (without the dot). */
    val extensions: Set<String>

    /**
     * Catch-all extractors (e.g. signature scanning) claim every extension
     * and are always tried last by the registry.
     */
    val fallback: Boolean

    /** Returns the cover, or null when this file has none in this format. */
    fun extract(source: CoverSource): Cover?
}