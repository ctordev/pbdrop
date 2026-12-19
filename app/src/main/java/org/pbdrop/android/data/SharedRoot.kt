package org.pbdrop.android.data

/** A user-selected document exposed by the server. */
enum class RootKind {
    /** A single file picked with ACTION_OPEN_DOCUMENT. */
    FILE,

    /** A folder tree picked with ACTION_OPEN_DOCUMENT_TREE. */
    TREE,
}

data class SharedRoot(
    val uri: String,
    val kind: RootKind,
    val name: String,
)