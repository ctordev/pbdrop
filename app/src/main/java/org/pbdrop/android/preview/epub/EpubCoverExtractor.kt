package org.pbdrop.android.preview.epub

import org.pbdrop.android.preview.Cover
import org.pbdrop.android.preview.CoverExtractor
import org.pbdrop.android.preview.CoverIo
import org.pbdrop.android.preview.CoverSource
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * Cover extraction for EPUB 2 and 3, the way an e-reader library does before
 * showing book art.
 *
 * An EPUB is a zip; the cover is located through the package metadata:
 *  - EPUB 3: an <item> whose properties contain "cover-image";
 *  - EPUB 2: a <meta name="cover" content="..."> pointing at an item id.
 *
 * Because zip entries are read sequentially and the image usually lives
 * after the metadata, the source is opened twice: once for the metadata,
 * once to stream the image entry itself.
 */
class EpubCoverExtractor : CoverExtractor {

    override val extensions: Set<String> = setOf("epub")

    override val fallback: Boolean = false

    override fun extract(source: CoverSource): Cover? {
        val ref = readCoverReference(source) ?: return null
        val stream = source.open() ?: return null
        stream.use { input ->
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: return null
                    if (entry.name == ref.path && !entry.isDirectory) {
                        val bytes = CoverIo.readCapped(zip, MAX_COVER_BYTES) ?: return null
                        return Cover(bytes, ref.mimeType)
                    }
                }
            }
        }
    }

    /** Reads container.xml and the package document; returns the cover entry. */
    private fun readCoverReference(source: CoverSource): CoverRef? {
        val stream = source.open() ?: return null
        stream.use { input ->
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                var opfPath: String? = null
                while (true) {
                    val entry = zip.nextEntry ?: return null
                    val name = entry.name
                    when {
                        opfPath == null && name == "META-INF/container.xml" -> {
                            val xml = CoverIo.readCapped(zip, MAX_METADATA_BYTES) ?: continue
                            opfPath = parseRootfilePath(xml)
                        }

                        opfPath != null && name == opfPath -> {
                            val xml = CoverIo.readCapped(zip, MAX_METADATA_BYTES) ?: return null
                            val baseDir = opfPath.substringBeforeLast('/', "")
                            return parseCover(xml, baseDir)
                        }
                    }
                }
            }
        }
    }

    private class CoverRef(val path: String, val mimeType: String)

    private fun parseRootfilePath(xml: ByteArray): String? = parseXml(xml)?.let { doc ->
        val rootfile = doc.getElementsByTagName("rootfile").item(0) as? Element
        rootfile?.getAttribute("full-path")?.takeIf { it.isNotEmpty() }
    }

    private fun parseCover(xml: ByteArray, baseDir: String): CoverRef? {
        val doc = parseXml(xml) ?: return null
        val metaItems = doc.getElementsByTagName("meta")
        var coverItemId: String? = null
        for (i in 0 until metaItems.length) {
            val meta = metaItems.item(i) as? Element ?: continue
            if (meta.getAttribute("name") == "cover") {
                coverItemId = meta.getAttribute("content").takeIf { it.isNotEmpty() }
            }
        }
        val items = doc.getElementsByTagName("item")
        for (i in 0 until items.length) {
            val item = items.item(i) as? Element ?: continue
            val properties = item.getAttribute("properties").split(' ')
            val isCover = properties.contains("cover-image") ||
                (coverItemId != null && item.getAttribute("id") == coverItemId)
            if (!isCover) continue
            val href = item.getAttribute("href").takeIf { it.isNotEmpty() } ?: continue
            val path = resolveHref(baseDir, href)
            val mimeType = item.getAttribute("media-type").takeIf { it.isNotEmpty() }
                ?: org.pbdrop.android.preview.ImageSniffer.mimeFromExtension(path)
            return CoverRef(path, mimeType)
        }
        return null
    }

    private fun parseXml(xml: ByteArray): org.w3c.dom.Document? = runCatching {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        factory.newDocumentBuilder().parse(ByteArrayInputStream(xml))
    }.getOrNull()

    /** Joins the package document's directory with a possibly relative href. */
    internal fun resolveHref(baseDir: String, href: String): String {
        val parts = ArrayList<String>()
        if (baseDir.isNotEmpty()) parts.addAll(baseDir.split('/'))
        href.split('/').forEach { segment ->
            when (segment) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts.add(segment)
            }
        }
        return parts.joinToString("/")
    }

    companion object {
        /** Refuse absurdly large "covers" so a malicious file cannot OOM the app. */
        const val MAX_COVER_BYTES = 15L * 1024 * 1024

        private const val MAX_METADATA_BYTES = 1024 * 1024L
    }
}