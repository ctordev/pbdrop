package org.pbdrop.android.preview

/** Magic-byte image detection shared by the extractors. */
object ImageSniffer {

    private val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    private val PNG = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )
    private val GIF87 = "GIF87a".toByteArray()
    private val GIF89 = "GIF89a".toByteArray()
    private val RIFF = "RIFF".toByteArray()
    private val WEBP = "WEBP".toByteArray()
    private val BMP = "BM".toByteArray()

    fun mimeFromMagic(bytes: ByteArray): String? = when {
        startsWith(bytes, JPEG) -> "image/jpeg"
        startsWith(bytes, PNG) -> "image/png"
        startsWith(bytes, GIF87) || startsWith(bytes, GIF89) -> "image/gif"
        startsWith(bytes, RIFF) && startsWithAt(bytes, WEBP, 8) -> "image/webp"
        startsWith(bytes, BMP) -> "image/bmp"
        else -> null
    }

    fun mimeFromExtension(name: String): String =
        when (name.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "svg" -> "image/svg+xml"
            else -> "application/octet-stream"
        }

    fun isImageExtension(name: String): String? =
        when (name.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg", "png", "gif", "webp", "bmp" -> mimeFromExtension(name)
            else -> null
        }

    private fun startsWith(bytes: ByteArray, prefix: ByteArray): Boolean {
        if (bytes.size < prefix.size) return false
        for (i in prefix.indices) {
            if (bytes[i] != prefix[i]) return false
        }
        return true
    }

    private fun startsWithAt(bytes: ByteArray, prefix: ByteArray, offset: Int): Boolean =
        bytes.size >= offset + prefix.size && startsWith(bytes.copyOfRange(offset, offset + prefix.size), prefix)
}