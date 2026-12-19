package org.pbdrop.android.server

import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * Extracts the cover image out of an EPUB, the way an e-reader library does
 * before showing book art.
 *
 * An EPUB is a zip; the cover is located through the package metadata:
 *  - EPUB 3: an <item> whose properties contain "cover-image";
 *  - EPUB 2: a <meta name="cover" content="..."> pointing at an item id.
 *
 * Because zip entries are read sequentially and the image usually lives
 * after the metadata, [openStream] is called twice: once for the metadata,
 * once to stream the image entry itself.
 */
object EpubCover {

    /** Refuse absurdly large "covers" so a malicious file cannot OOM the app. */
    const val MAX_COVER_BYTES = 15L * 1024 * 1024

    private const val MAX_METADATA_BYTES = 1024 * 1024L

    class Cover(val bytes: ByteArray, val mimeType: String) {
        companion object {
            /** Sentinel cached for files whose extraction found no cover. */
            val NO_COVER = Cover(ByteArray(0), "")
        }
    }

    fun extract(openStream: () -> InputStream?): Cover? {
        val ref = readCoverReference(openStream) ?: return null
        val stream = openStream() ?: return null
        stream.use { input ->
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: return null
                    if (entry.name == ref.path && !entry.isDirectory) {
                        val bytes = readCapped(zip, MAX_COVER_BYTES) ?: return null
                        return Cover(bytes, ref.mimeType)
                    }
                }
            }
        }
    }

    /** Reads container.xml and the package document; returns the cover entry. */
    private fun readCoverReference(openStream: () -> InputStream?): CoverRef? {
        val stream = openStream() ?: return null
        stream.use { input ->
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                var opfPath: String? = null
                while (true) {
                    val entry = zip.nextEntry ?: return null
                    val name = entry.name
                    when {
                        opfPath == null && name == "META-INF/container.xml" -> {
                            val xml = readCapped(zip, MAX_METADATA_BYTES) ?: continue
                            opfPath = parseRootfilePath(xml)
                        }

                        opfPath != null && name == opfPath -> {
                            val xml = readCapped(zip, MAX_METADATA_BYTES) ?: return null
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
                ?: mimeFromName(path)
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

    internal fun mimeFromName(name: String): String =
        when (name.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            "bmp" -> "image/bmp"
            else -> "application/octet-stream"
        }

    private fun readCapped(stream: InputStream, limit: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            if (out.size() + read > limit) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}