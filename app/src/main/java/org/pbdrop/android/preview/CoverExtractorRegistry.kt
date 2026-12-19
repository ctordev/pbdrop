package org.pbdrop.android.preview

/**
 * Tries extractors in registration order and keeps the first result.
 *
 * Extension-claiming extractors run before catch-all fallbacks, so adding a
 * new format never changes the behaviour of the existing ones.
 */
class CoverExtractorRegistry(private val extractors: List<CoverExtractor>) {

    fun extract(fileName: String, source: CoverSource): Cover? {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        for (extractor in extractors) {
            if (!extractor.fallback && extension !in extractor.extensions) continue
            val cover = runCatching { extractor.extract(source) }.getOrNull()
            if (cover != null && cover.bytes.isNotEmpty()) return cover
        }
        return null
    }
}