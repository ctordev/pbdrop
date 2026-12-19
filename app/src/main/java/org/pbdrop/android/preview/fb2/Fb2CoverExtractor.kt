package org.pbdrop.android.preview.fb2

import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.pbdrop.android.preview.Cover
import org.pbdrop.android.preview.CoverExtractor
import org.pbdrop.android.preview.CoverIo
import org.pbdrop.android.preview.CoverSource
import org.pbdrop.android.util.Base64Lite
import org.w3c.dom.Document
import org.w3c.dom.Element

/**
 * Cover extraction for FB2 fiction books.
 *
 * FB2 2.0 embeds images as `<binary id="..." content-type="image/...">`
 * elements whose text content is Base64-encoded data. The visible cover is
 * the binary referenced by an `<image href="#id">` element - conventionally
 * inside a `<coverpage>` element under `<title-info>`; when no reference
 * exists, the first image binary in document order is used.
 *
 * Stability: at most [MAX_DOCUMENT_BYTES] of XML is handed to the DOM parser
 * (a larger file yields null rather than an unbounded DOM), DTDs are
 * rejected outright (they enable entity-expansion bombs and XXE, and no
 * legitimate FB2 needs them), and any parse or stream failure is contained
 * here so corrupt input yields null instead of an exception.
 */
class Fb2CoverExtractor : CoverExtractor {

    override val extensions: Set<String> = setOf("fb2")

    override val fallback: Boolean = false

    override fun extract(source: CoverSource): Cover? = try {
        extractCover(source)
    } catch (e: Exception) {
        // Corrupt XML, hostile entity declarations or a failing stream:
        // report no cover instead of leaking the failure to the caller.
        null
    }

    private fun extractCover(source: CoverSource): Cover? {
        val stream = source.open() ?: return null
        val xml = stream.use { CoverIo.readCapped(it, MAX_DOCUMENT_BYTES) } ?: return null
        if (containsEntityOrDoctype(xml)) return null
        val doc = parseXml(xml)

        val binaries = collectImageBinaries(doc)
        if (binaries.isEmpty()) return null

        // Prefer the binary referenced by <image href="#..."> (the coverpage
        // convention); fall back to the first image binary in document order.
        val referencedId = findReferencedBinaryId(doc)
        val referenced = referencedId?.let { binaries[it] }
        val chosen = referenced ?: binaries.values.firstOrNull() ?: return null

        val bytes = Base64Lite.decode(chosen.text) ?: return null
        if (bytes.size > MAX_COVER_BYTES) return null
        return Cover(bytes, normalizeMimeType(chosen.mimeType))
    }

    /** Collects image binaries in document order, keyed by their id attribute. */
    private fun collectImageBinaries(doc: Document): LinkedHashMap<String, Binary> {
        val result = LinkedHashMap<String, Binary>()
        val nodes = doc.getElementsByTagName("binary")
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            val contentType = element.getAttribute("content-type")
            if (!contentType.startsWith("image/")) continue
            result[element.getAttribute("id")] = Binary(contentType, element.textContent)
        }
        return result
    }

    /** Returns the id referenced by the first <image> element with href="#...". */
    private fun findReferencedBinaryId(doc: Document): String? {
        val nodes = doc.getElementsByTagName("image")
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            val href = element.getAttribute("href")
            if (href.startsWith("#")) {
                return href.removePrefix("#").takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    /** Keeps the declared content type; falls back to octet-stream without a subtype. */
    private fun normalizeMimeType(contentType: String): String {
        val subtype = contentType.substringAfter('/', "").trim()
        return if (subtype.isEmpty()) "application/octet-stream" else contentType.trim()
    }

    private class Binary(val mimeType: String, val text: String)

    /**
     * Parses [xml]; throws on malformed input, which [extract] contains.
     * The doctype rejection feature is applied where the parser supports it;
     * Android's harmony DOM throws ParserConfigurationException on it, so
     * [containsEntityOrDoctype] guards every parser instead.
     */
    private fun parseXml(xml: ByteArray): Document {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        runCatching {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(xml))
    }

    /**
     * Case-insensitive scan for the only two constructs an XML entity bomb
     * needs: a doctype declaration and an entity declaration. Allocation-free
     * and parser-independent; cheap enough on the capped buffer.
     */
    internal fun containsEntityOrDoctype(xml: ByteArray): Boolean =
        containsAscii(xml, "<!doctype") || containsAscii(xml, "<!entity")

    private fun containsAscii(haystack: ByteArray, needle: String): Boolean {
        if (needle.isEmpty() || haystack.size < needle.length) return false
        for (start in 0..haystack.size - needle.length) {
            var matched = true
            for (i in needle.indices) {
                val actual = haystack[start + i].toInt() and 0xFF
                val expected = needle[i].code
                // ASCII letters differ by bit 0x20 between cases.
                if (actual != expected && actual != (expected xor 0x20)) {
                    matched = false
                    break
                }
            }
            if (matched) return true
        }
        return false
    }

    companion object {
        /**
         * Hard cap on the XML handed to the DOM parser; a larger fb2 yields
         * null rather than a multi-hundred-MB document object model.
         */
        const val MAX_DOCUMENT_BYTES = 12L * 1024 * 1024

        /** Cap on the decoded cover size; mirrors the other extractors. */
        const val MAX_COVER_BYTES = 15L * 1024 * 1024
    }
}
