package org.pbdrop.android.server

/**
 * Content types for served files, keyed by extension.
 *
 * E-reader download handlers (e.g. PocketBook's browser) rely on the MIME
 * type to decide whether a downloaded file is a book they can open or
 * index, so common ebook formats get their proper types instead of a
 * generic octet-stream. Downloads stay forced via Content-Disposition.
 */
object MimeTypes {

    const val FALLBACK = "application/octet-stream"

    private val byExtension = mapOf(
        "epub" to "application/epub+zip",
        "fb2" to "text/fb2",
        "pdf" to "application/pdf",
        "txt" to "text/plain; charset=utf-8",
        "mobi" to "application/x-mobipocket-ebook",
        "prc" to "application/x-mobipocket-ebook",
        "azw" to "vnd.amazon.mobi8-ebook",
        "azw3" to "vnd.amazon.mobi8-ebook",
        "djvu" to "image/vnd.djvu",
        "djv" to "image/vnd.djvu",
        "htm" to "text/html; charset=utf-8",
        "html" to "text/html; charset=utf-8",
        "cbz" to "application/vnd.comicbook+zip",
        "cbr" to "application/vnd.comicbook-rar",
        "cbt" to "application/vnd.comicbook-tar",
        "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "rtf" to "application/rtf",
        "zip" to "application/zip",
    )

    fun forFileName(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return byExtension[ext] ?: FALLBACK
    }
}