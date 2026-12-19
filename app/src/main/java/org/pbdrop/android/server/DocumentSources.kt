package org.pbdrop.android.server

import android.content.Context
import android.net.Uri
import org.pbdrop.android.data.DocumentAccess
import org.pbdrop.android.data.DocumentEntry
import org.pbdrop.android.data.RootKind
import org.pbdrop.android.data.SharedRoot
import org.pbdrop.android.preview.CoverSource
import java.io.InputStream

/** Opens a [CoverSource] for a shared document, tree-based or single-file. */
object DocumentSources {

    fun of(context: Context, root: SharedRoot, entry: DocumentEntry): CoverSource =
        object : CoverSource {
            override val sizeBytes: Long = entry.size

            override fun open(): InputStream? = when (root.kind) {
                RootKind.TREE -> DocumentAccess.openDocument(
                    context.contentResolver,
                    Uri.parse(root.uri),
                    entry.docId
                )

                RootKind.FILE -> context.contentResolver.openInputStream(Uri.parse(root.uri))
            }
        }
}