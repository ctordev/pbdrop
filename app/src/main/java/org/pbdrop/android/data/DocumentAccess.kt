package org.pbdrop.android.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import java.io.InputStream

/** Thin helpers over the Storage Access Framework. */
object DocumentAccess {

    /** Display name and size of a single document, with safe defaults. */
    fun fileMeta(cr: ContentResolver, uri: Uri): Pair<String, Long> {
        var name = "book"
        var size = DocumentEntry.UNKNOWN_SIZE
        runCatching {
            cr.query(uri, null, null, null, null)?.use { c ->
                val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                if (c.moveToFirst()) {
                    if (nameIdx >= 0) c.getString(nameIdx)?.let { name = it }
                    if (sizeIdx >= 0) size = c.getLong(sizeIdx)
                }
            }
        }
        return name to size
    }

    /** Display name of a folder tree, e.g. "Documents". */
    fun treeName(cr: ContentResolver, treeUri: Uri): String = runCatching {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        val (name, _) = fileMeta(cr, docUri)
        if (name == "book") docId.substringAfter(':', docId) else name
    }.getOrDefault("Folder")

    fun treeRootDocId(treeUri: Uri): String = DocumentsContract.getTreeDocumentId(treeUri)

    /** Direct children of [parentDocId], folders first, then by name. */
    fun listChildren(
        cr: ContentResolver,
        treeUri: Uri,
        parentDocId: String,
    ): List<DocumentEntry> {
        // Always build child URIs via the *UsingTree* variants: they keep the
        // tree URI's path as a prefix, which is what URI-grant coverage
        // (takePersistableUriPermission on the tree) matches against. The
        // authority-only builders drop that prefix and get Permission Denial.
        val childrenUri =
            DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        Log.d("PBDrop", "listChildren query=$childrenUri")
        val entries = ArrayList<DocumentEntry>()
        runCatching {
            cr.query(childrenUri, null, null, null, null)?.use { c ->
                val idCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                if (idCol < 0 || nameCol < 0) return@use
                while (c.moveToNext()) {
                    val docId = c.getString(idCol) ?: continue
                    val name = c.getString(nameCol) ?: docId
                    val mime =
                        if (mimeCol >= 0 && !c.isNull(mimeCol)) c.getString(mimeCol) else null
                    val size =
                        if (sizeCol >= 0 && !c.isNull(sizeCol)) c.getLong(sizeCol)
                        else DocumentEntry.UNKNOWN_SIZE
                    val modified =
                        if (modCol >= 0 && !c.isNull(modCol)) c.getLong(modCol)
                        else DocumentEntry.UNKNOWN_TIME
                    entries.add(
                        DocumentEntry(
                            docId = docId,
                            name = name,
                            isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                            size = size,
                            lastModified = modified,
                        )
                    )
                }
            }
        }.onFailure { e ->
            Log.e("PBDrop", "listChildren failed for parentDocId=$parentDocId", e)
        }
        entries.sortWith(
            // Folders first, then newest files on top (like an e-reader library),
            // then alphabetically. Unknown timestamps sink to the bottom.
            compareByDescending<DocumentEntry> { it.isDirectory }
                .thenByDescending { it.lastModified }
                .thenBy { it.name.lowercase() }
        )
        return entries
    }

    fun openDocument(cr: ContentResolver, treeUri: Uri, docId: String): InputStream? =
        try {
            cr.openInputStream(DocumentsContract.buildDocumentUriUsingTree(treeUri, docId))
        } catch (e: Exception) {
            Log.e("PBDrop", "openDocument failed for docId=$docId", e)
            null
        }

    /**
     * Walks [docIds] (resolved document ids) from the tree root and reports
     * whether the target is a folder (with its children) or a file.
     */
    fun walkTree(
        cr: ContentResolver,
        treeUri: Uri,
        rootDocId: String,
        docIds: List<String>,
    ): TreeWalk {
        val crumbs = ArrayList<DocumentEntry>()
        var currentDocId = rootDocId
        for ((index, docId) in docIds.withIndex()) {
            val match = listChildren(cr, treeUri, currentDocId)
                .firstOrNull { it.docId == docId }
                ?: return TreeWalk.NotFound
            crumbs.add(match)
            if (index == docIds.size - 1) {
                return if (match.isDirectory) {
                    TreeWalk.Folder(crumbs, listChildren(cr, treeUri, docId))
                } else {
                    TreeWalk.File(crumbs, match)
                }
            }
            if (!match.isDirectory) return TreeWalk.NotFound
            currentDocId = docId
        }
        return TreeWalk.Folder(crumbs, listChildren(cr, treeUri, rootDocId))
    }
}