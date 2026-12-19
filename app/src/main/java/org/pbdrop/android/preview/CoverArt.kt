package org.pbdrop.android.preview

import org.pbdrop.android.preview.epub.EpubCoverExtractor
import org.pbdrop.android.preview.fb2.Fb2CoverExtractor
import org.pbdrop.android.preview.mobi.MobiCoverExtractor
import org.pbdrop.android.preview.scan.ImageScanCoverExtractor
import org.pbdrop.android.preview.zip.ZipImageCoverExtractor

/**
 * Entry point for cover art: one registry, ordered so specific formats win
 * over the catch-all signature scanner.
 *
 * To support a new format, implement [CoverExtractor] and add it to
 * [EXTRACTORS] — nothing else in the app needs to change.
 */
object CoverArt {

    /**
     * Registration order: specific formats first, catch-all fallbacks last.
     * Add new extractors here to support new formats.
     */
    val EXTRACTORS: List<CoverExtractor> = listOf(
        EpubCoverExtractor(),
        MobiCoverExtractor(),
        ZipImageCoverExtractor(),
        Fb2CoverExtractor(),
        ImageScanCoverExtractor(),
    )

    private val registry = CoverExtractorRegistry(EXTRACTORS)

    /** Formats the best-effort scanner attempts even without a container. */
    private val BEST_EFFORT_SCAN = setOf("pdf", "djvu")

    /**
     * Whether the previewers will attempt cover art for [fileName]: any
     * format with a dedicated extractor, plus the best-effort scan formats.
     * Plain text formats (txt, html, ...) keep the document tile, because
     * scanning them can never yield anything.
     */
    fun supportsPreview(fileName: String): Boolean {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        return EXTRACTORS.any { !it.fallback && extension in it.extensions } ||
            extension in BEST_EFFORT_SCAN
    }

    /** Extracts a cover for [fileName], or null when there is none. */
    fun extract(fileName: String, source: CoverSource): Cover? =
        registry.extract(fileName, source)
}