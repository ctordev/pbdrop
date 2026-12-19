package org.pbdrop.android.data

/** Storage for the user's selection of shared roots. */
interface BookRepository {

    fun roots(): List<SharedRoot>

    fun add(root: SharedRoot)

    fun removeAt(index: Int)
}