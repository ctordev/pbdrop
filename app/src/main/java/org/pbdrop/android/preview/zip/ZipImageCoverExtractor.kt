package org.pbdrop.android.preview.zip

import java.io.BufferedInputStream
import java.io.IOException
import java.util.zip.ZipInputStream
import org.pbdrop.android.preview.Cover
import org.pbdrop.android.preview.CoverExtractor
import org.pbdrop.android.preview.CoverIo
import org.pbdrop.android.preview.CoverSource
import org.pbdrop.android.preview.ImageSniffer

/**
 * Cover extraction for plain zip containers: CBZ comics, DOCX and ODT.
 *
 * These formats store pages and art as ordinary zip entries, so the cover is
 * found by convention rather than by metadata:
 *  - CBZ: pages are zip entries in reading order; the first page is the cover;
 *  - DOCX: media lives under `word/media/`, in document order;
 *  - ODT: images live under `Pictures/`.
 *
 * The practical rule is the same for all of them: walk the entries in zip
 * order and take the first non-directory entry whose name has an image
 * extension. Entries that fail to read (corrupt stream, entry larger than the
 * per-entry cap) are skipped and the walk continues with the next candidate.
 *
 * Stability: every entry read goes through [CoverIo.readCapped] with
 * [MAX_ENTRY_BYTES], and any ZipException/IOException raised by a corrupt or
 * hostile archive (bad CRC, encrypted entry, truncated data) is contained
 * here so the walk yields null instead of leaking the exception.
 */
class ZipImageCoverExtractor : CoverExtractor {

    override val extensions: Set<String> = setOf("zip", "cbz", "docx", "odt")

    override val fallback: Boolean = false

    override fun extract(source: CoverSource): Cover? = try {
        extractCover(source)
    } catch (e: IOException) {
        // Corrupt or hostile archive: report no cover instead of leaking.
        null
    }

    private fun extractCover(source: CoverSource): Cover? {
        val stream = source.open() ?: return null
        stream.use { input ->
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: return null
                    if (entry.isDirectory) continue
                    val name = entry.name ?: continue
                    val mimeType = ImageSniffer.isImageExtension(name) ?: continue
                    val bytes = CoverIo.readCapped(zip, MAX_ENTRY_BYTES) ?: continue
                    return Cover(bytes, mimeType)
                }
            }
        }
    }

    companion object {
        /** Refuse absurdly large entries so a malicious file cannot OOM the app. */
        const val MAX_ENTRY_BYTES = 15L * 1024 * 1024
    }
}
