package org.pbdrop.android.data

/** Result of walking a shared folder tree by document ids. */
sealed class TreeWalk {

    /** Entries from the tree root down to the target (excludes the root itself). */
    abstract val crumbs: List<DocumentEntry>

    /** The target is a folder; [entries] are its children. */
    data class Folder(
        override val crumbs: List<DocumentEntry>,
        val entries: List<DocumentEntry>,
    ) : TreeWalk()

    /** The target is a file. */
    data class File(
        override val crumbs: List<DocumentEntry>,
        val entry: DocumentEntry,
    ) : TreeWalk()

    object NotFound : TreeWalk() {
        override val crumbs: List<DocumentEntry> = emptyList()
    }
}